package com.enaclee.enaverse.ui;

import com.enaclee.enaverse.core.ChartSeries;
import com.enaclee.enaverse.core.OrderFlow;
import java.util.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** A display-only projection of actual regular taker fills. Thresholds belong to each
 * fill, never to the group. No cross-side netting, inferred owners or invented prices. */
public final class ExecutionMap {
    private ExecutionMap(){}
    public static String code(boolean exceptional){return exceptional?"К+":"К";}
    public static boolean eligible(OrderFlow.Marker m,int filter,long now){
        return m.time<=now&&m.time>0&&m.price>0&&Double.isFinite(m.price)&&
            CandleFlow.tier(m.notional,m.threshold)>0&&m.notional>=m.threshold*filter;
    }
    private static final class Key {
        final long bar,slot,level;
        final boolean buy,large;
        Key(long bar,long slot,long level,boolean buy,boolean large){
            this.bar=bar;this.slot=slot;this.level=level;this.buy=buy;this.large=large;
        }
        @Override public int hashCode(){
            int hash=31*Long.hashCode(bar)+Long.hashCode(slot);
            return 31*(31*hash+Long.hashCode(level))+(buy?1:0)+(large?2:0);
        }
        @Override public boolean equals(Object other){
            if(!(other instanceof Key))return false;
            Key k=(Key)other;
            return k.bar==bar&&k.slot==slot&&k.level==level&&k.buy==buy&&k.large==large;
        }
    }
    public static final class Group {
        private final Key key;
        public final long bar;
        public final boolean buy,large;
        private long first=Long.MAX_VALUE,last;
        private double notional;
        private int count,twice;
        private Group(Key k){key=k;bar=k.bar;buy=k.buy;large=k.large;}
        private void add(OrderFlow.Marker m){
            notional+=m.notional;
            first=Math.min(first,m.time);last=Math.max(last,m.time);
            count++;
            if(m.notional>=m.threshold*2)twice++;
        }
        public double sum(){return notional;}
        public double price(){return Double.longBitsToDouble(key.level);}
        public double low(){return price();}
        public double high(){return price();}
        public int count(){return count;}
        public int twice(){return twice;}
        /** Overview groups are anchored to their last actual fill on this exact price. */
        public long time(){return last;}
        public long first(){return first;}
        public long last(){return last;}
        public String code(){return ExecutionMap.code(large);}
    }
    public static final class Point {
        public final Group group;
        public final float anchorX,x,y,radius;
        Point(Group group,float anchorX,float x,float y,float radius){
            this.group=group;this.anchorX=anchorX;this.x=x;this.y=y;this.radius=radius;
        }
    }
    public static final class Frame {
        public final List<Point> points;
        public final int trades,groups,dropped;
        public final double sum;
        private final long interval,cutoff,start,end;
        private final int filter;
        public final boolean detailed;
        Frame(List<Point> points,int trades,int groups,int dropped,double sum,ChartViewport.Time tv,
              long cutoff,int filter,boolean detailed){
            this.points=Collections.unmodifiableList(points);this.trades=trades;this.groups=groups;
            this.dropped=dropped;this.sum=sum;this.interval=tv.width;this.start=tv.start;this.end=tv.end;
            this.cutoff=cutoff;this.filter=filter;this.detailed=detailed;
        }
        public Point nearest(float x,float y,float padding){
            Point found=null;double best=Double.POSITIVE_INFINITY;
            for(Point p:points){
                double dx=Math.min(Math.abs(x-p.x),Math.abs(x-p.anchorX)),dy=y-p.y,dist=dx*dx+dy*dy;
                if(dist<=Math.pow(p.radius+padding,2)&&dist<best){best=dist;found=p;}
            }
            return found;
        }
        /** Replay the exact filters from the drawn frame, not the next live snapshot. */
        public List<OrderFlow.Marker> members(List<OrderFlow.Candle> flow,Point point){
            if(!points.contains(point))return Collections.emptyList();
            List<OrderFlow.Marker> rows=new ArrayList<>();
            for(OrderFlow.Candle row:flow){
                if(row.t+MIN<=point.group.bar||row.t>=point.group.bar+interval)continue;
                for(OrderFlow.Marker m:row.markers){
                    if(m.time<start||m.time>=end||!eligible(m,filter,cutoff))continue;
                    if(point.group.key.equals(key(m,interval,detailed)))rows.add(m);
                }
            }
            rows.sort(Comparator.comparingLong(a->a.time));
            return rows;
        }
    }
    private static Key key(OrderFlow.Marker m,long interval,boolean detailed){
        long bar=m.time-m.time%interval;
        return new Key(bar,detailed?m.time:bar,Double.doubleToLongBits(m.price),m.buy,m.notional>=5*m.threshold);
    }
    /** Never merge distinct trade prices. At readable candle widths separate timestamps
     * to the exchange millisecond, even when they fall on the same display pixel. */
    static Frame layout(List<OrderFlow.Candle> flow,List<ChartSeries.Candle> candles,
                        ChartViewport.Time tv,ChartViewport.Price pv,float top,float bottom,
                        float d,long now,int filter,long selection){
        float pitch=(float)((tv.right-tv.left)*(double)tv.width/tv.span);
        boolean detailed=pitch>=28*d;
        Set<Long> bars=new HashSet<>();
        for(ChartSeries.Candle c:candles)bars.add(c.t);
        Map<Key,Group> map=new LinkedHashMap<>();
        int n=0,drops=0;double sum=0;
        for(OrderFlow.Candle row:flow){
            if(row.t+MIN<=tv.start||row.t>=tv.end)continue;
            drops+=row.markerDrops;
            for(OrderFlow.Marker m:row.markers){
                if(m.time<tv.start||m.time>=tv.end||!eligible(m,filter,now))continue;
                Key k=key(m,tv.width,detailed);
                if(!bars.contains(k.bar))continue;
                map.computeIfAbsent(k,Group::new).add(m);sum+=m.notional;n++;
            }
        }
        ArrayList<Group> ranked=new ArrayList<>(map.values());
        // A newly observed trade must get a place even when an older candle is
        // selected or an earlier, larger print filled the current candle.
        Group latest=null;
        if(tv.end>now&&tv.end-tv.width<=now)for(Group g:ranked){
            if(g.bar!=tv.end-tv.width||latest!=null&&latest.time()>=g.time())continue;
            float y=pv.y(g.price(),top,bottom);
            if(y>=top&&y<=bottom)latest=g;
        }
        final Group current=latest;
        ranked.sort((a,b)->{
            if((a==current)!=(b==current))return a==current?-1:1;
            if((a.bar==selection)!=(b.bar==selection))return a.bar==selection?-1:1;
            int bySize=Double.compare(b.sum(),a.sum());
            return bySize!=0?bySize:Long.compare(b.time(),a.time());
        });
        int cap=Math.max(4,Math.min(64,(int)((tv.right-tv.left)/(8*d))));
        ArrayList<Point> drawn=new ArrayList<>(cap);
        Set<Long> represented=new HashSet<>();
        // First pass gives different candles room. Subsequent points compete on size.
        for(int pass=0;pass<2;pass++)for(Group g:ranked){
            if(drawn.size()>=cap)break;
            if(pass==0&&represented.contains(g.bar)&&g.bar!=selection)continue;
            if(pass==1&&!represented.contains(g.bar))continue;
            if(pass==1&&contains(drawn,g))continue;
            float y=pv.y(g.price(),top,bottom);
            if(!(y>=top&&y<=bottom))continue;
            float raw=tv.x(g.time()),left=Math.max(tv.left,tv.x(g.bar)),right=Math.min(tv.right,tv.x(g.bar+tv.width));
            float preferred=(g.large?7f:g.twice()>0||pitch>=28*d?6.1f:4.7f)*d;
            // The canvas clips the glyph at the edge, never the anchor itself.
            float radius=Math.min(preferred,Math.max(1,pitch*.20f));
            float x=place(drawn,raw,y,radius,left,right,d,pitch);
            if(!Float.isFinite(x)&&radius>2*d){
                radius=Math.max(1,2*d);
                x=place(drawn,raw,y,radius,left,right,d,pitch);
            }
            if(!Float.isFinite(x))continue;
            drawn.add(new Point(g,raw,x,y,radius));represented.add(g.bar);
        }
        return new Frame(drawn,n,map.size(),drops,sum,tv,now,filter,detailed);
    }
    static String value(double n){
        return java.math.BigDecimal.valueOf(n).stripTrailingZeros().toPlainString();
    }
    private static String amount(double n){return n>=.01?String.format(Locale.US,"%,.2f",n):value(n);}
    public static final String KEY="К · крупные, выше P99 и ниже 5×P99\nК+ · особо крупные, от 5×P99\nКатегория зависит от суммы одной сделки. Bybit не сообщает, кто торговал (физическое или юридическое лицо) и открывалась или закрывалась позиция.";
    public static String detail(List<OrderFlow.Marker> members,Group group,boolean clipped){
        StringBuilder text=new StringBuilder(group.buy?"Активная покупка":"Активная продажа");
        text.append(" · ").append(group.code()).append("\n").append(amount(group.sum())).append(" USDT");
        text.append("\nИсполнений · ").append(group.count());
        text.append("\nЦена · ").append(value(group.price()));
        text.append("\n\nСнимок на момент касания\nВремя · цена · сумма в USDT");
        java.text.SimpleDateFormat clock=new java.text.SimpleDateFormat("HH:mm:ss.SSS",Locale.US);
        int n=0;
        for(OrderFlow.Marker m:members){
            if(n++==32){text.append("\nПервые 32 из ").append(members.size()).append(". В сумме учтена вся группа.");break;}
            text.append("\n").append(clock.format(new Date(m.time))).append(" · ").append(value(m.price)).append(" · ").append(amount(m.notional));
        }
        if(members.size()==1)text.append("\nP99 перед сделкой · ").append(amount(members.get(0).threshold)).append(" USDT");
        if(clipped)text.append("\nВ видимом окне есть минуты с неполным списком меток.");
        return text.append("\n\n").append(KEY).toString();
    }
    /** Include even the marks suppressed by display density. Never aggregate the archived
     * per-price histogram into imagined individual fills. */
    public static String summary(List<OrderFlow.Candle> flow,long t,long width,long now,int filter,boolean detail){
        ArrayList<OrderFlow.Marker> rows=new ArrayList<>();
        int lost=0;
        double buy=0,sell=0;
        int exceptional=0;
        for(OrderFlow.Candle row:flow){
            if(row.t+MIN<=t||row.t>=t+width)continue;
            lost+=row.markerDrops;
            for(OrderFlow.Marker m:row.markers){
                if(m.time<t||m.time>=t+width||!eligible(m,filter,now))continue;
                rows.add(m);
                if(m.buy)buy+=m.notional;else sell+=m.notional;
                if(m.notional>=5*m.threshold)exceptional++;
            }
        }
        if(rows.isEmpty()&&lost==0)return "Нет сохранённых меток по этому фильтру";
        StringBuilder result=new StringBuilder("Крупные · К ").append(rows.size()-exceptional).append("   К+ ").append(exceptional)
            .append("\nПокупки ").append(amount(buy)).append(" · продажи ").append(amount(sell)).append(" USDT");
        if(lost>0)result.append("\nВ затронутых минутах список ограничен.");
        if(detail){
            rows.sort((a,b)->Double.compare(b.notional,a.notional));
            java.text.SimpleDateFormat clock=new java.text.SimpleDateFormat("HH:mm:ss.SSS",Locale.US);
            int k=0;
            for(OrderFlow.Marker m:rows){
                if(k++==18){result.append("\nПоказаны 18 крупнейших из ").append(rows.size());break;}
                result.append("\n").append(clock.format(new Date(m.time))).append("  ").append(code(m.notional>=5*m.threshold))
                      .append(m.buy?" +":" −").append(amount(m.notional)).append(" @ ").append(value(m.price));
            }
        }
        return result.toString();
    }
    private static boolean contains(List<Point> points,Group g){
        for(Point p:points)if(p.group==g)return true;return false;
    }
    private static boolean free(List<Point> points,float x,float y,float radius,float gap){
        for(Point p:points){
            float dx=x-p.x,dy=y-p.y,min=radius+p.radius+gap;
            if(dx*dx+dy*dy<min*min)return false;
        }
        return true;
    }
    private static float place(List<Point> points,float raw,float y,float radius,
                               float left,float right,float d,float pitch){
        float lo=left+radius,hi=right-radius,gap=Math.min(d,pitch*.04f);
        if(free(points,raw,y,radius,gap))return raw;
        // Try the closest edge of each colliding circle. The earlier point may
        // have a different radius. Stay in this candle and keep the original price.
        float reach=Math.min(pitch,18*d),best=Float.NaN,dist=Float.POSITIVE_INFINITY;
        for(Point p:points){
            float dy=y-p.y,spaceNeeded=radius+p.radius+gap;
            if(Math.abs(dy)>=spaceNeeded)continue;
            float dx=(float)Math.sqrt(spaceNeeded*spaceNeeded-dy*dy)+.05f;
            for(int sign=1;sign>=-1;sign-=2){
                float at=p.x+sign*dx,delta=Math.abs(at-raw);
                if(at<lo||at>hi||delta>reach||delta>=dist||!free(points,at,y,radius,gap))continue;
                best=at;dist=delta;
            }
        }
        return best;
    }
}
