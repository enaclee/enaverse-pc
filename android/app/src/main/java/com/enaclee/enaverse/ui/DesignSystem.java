package com.enaclee.enaverse.ui;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.widget.Button;
import android.widget.Switch;
import android.widget.TextView;
/** Native design tokens. Neutral shell. Execution colours are distinct from chart directions. */
public final class DesignSystem {
    private DesignSystem(){}
    public static final int XS=4,S=8,M=12,L=16,XL=24,TOUCH=48,CONTROL_RADIUS=5,CARD_RADIUS=8;
    public static final int CAPTION=12,BODY=14,TITLE=16,BRAND=21,PRICE=28,CONTROL=13;
    public static int dp(Context c,float n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    public static int background(boolean dark){return dark?0xff000000:0xfffafafa;}
    public static int surface(boolean dark){return dark?0xff111111:0xffffffff;}
    public static int ink(boolean dark){return dark?0xfffafafa:0xff111111;}
    public static int muted(boolean dark){return dark?0xffcacaca:0xff474747;}
    public static int border(boolean dark){return dark?0xff333333:0xffdddddd;}
    private static int controlEdge(boolean dark){return dark?0xff767676:0xff808080;}
    public static int grid(boolean dark){return dark?0xff2b2b2b:0xffe5e5e5;}
    public static int buy(boolean dark){return execution(dark,true);}
    public static int sell(boolean dark){return execution(dark,false);}
    public static int accent(boolean dark){return dark?0xffe5e5e5:0xff181818;}
    public static int amber(boolean dark){return dark?0xffcccccc:0xff454545;}
    public static int selectedFill(boolean dark){return dark?accent(true):0xff151515;}
    public static int selectedInk(boolean dark){return dark?background(true):0xffffffff;}
    /** Preserve transparency of legacy overlays when converting to the neutral night palette. */
    public static int neutral(int color,boolean dark){
        if(!dark)return color;
        int y=(54*((color>>>16)&255)+183*((color>>>8)&255)+19*(color&255)+128)>>>8;
        return (color&0xff000000)|(y*0x010101);
    }
    static void label(Canvas canvas,Paint paint,String s,float x,float y,float maxX,float size,int color){
        if(s.isEmpty()||maxX<=x||size<=0)return;
        paint.setStyle(Paint.Style.FILL);paint.setPathEffect(null);paint.setColor(color);paint.setTextSize(size);
        float available=maxX-x;
        if(paint.measureText(s)>available){
            float room=available-paint.measureText("…");if(room<=0)return;
            int n=paint.breakText(s,true,room,null);
            s=s.substring(0,n)+"…";
        }
        canvas.drawText(s,x,y,paint);
    }
    /** Reuse the exact candle interval in a detached panel without exporting the price chart's forecast gutter. */
    static ChartViewport.Time panelTime(ChartViewport.Time source,float width,float d,float rightInsetDp){
        float left=8*d,right=width-Math.min(rightInsetDp*d,width*.25f);
        if(source==null||right<=left||d<=0)return source;
        long last=source.end-source.width;
        return new ChartViewport.Time(ChartViewport.LIVE,last,last,source.width,source.span/(double)source.width,left,right);
    }
    public static int pageInset(int widthDp){return widthDp>=600?XL:widthDp>=360?L:M;}
    public static int portraitChartHeight(int widthDp,int heightDp){
        return Math.max(256,Math.min(480,Math.min((int)(Math.max(280,widthDp)*1.14),(int)(Math.max(320,heightDp)*.56))));
    }
    public static int panelHeight(int widthDp,int compact,int expanded){return widthDp>=600?expanded:compact;}
    public static GradientDrawable shape(Context c,int fill,int edge,int radius){
        GradientDrawable g=new GradientDrawable();g.setColor(fill);g.setCornerRadius(dp(c,radius));g.setStroke(dp(c,1),edge);return g;
    }
    public static void typography(TextView v,int sp,boolean secondary,boolean dark){
        v.setTextSize(sp);v.setTextColor(secondary?muted(dark):ink(dark));
        v.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
        v.setFontFeatureSettings("tnum");v.setLineSpacing(dp(v.getContext(),XS),1f);v.setIncludeFontPadding(true);
        if(v instanceof Switch)styleSwitch((Switch)v,dark);
    }
    /** The Activity's Material theme stays dark even when the user chooses the light palette. */
    static void styleSwitch(Switch toggle,boolean dark){
        Context c=toggle.getContext();
        int edge=controlEdge(dark);
        GradientDrawable track=shape(c,surface(dark),edge,8);
        track.setColor(new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},
                new int[]{edge,surface(dark)}));
        track.setSize(dp(c,40),dp(c,16));
        LayerDrawable rail=new LayerDrawable(new Drawable[]{track});
        rail.setLayerGravity(0,android.view.Gravity.CENTER_VERTICAL|android.view.Gravity.FILL_HORIZONTAL);
        toggle.setTrackDrawable(rail);
        GradientDrawable thumb=new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setSize(dp(c,20),dp(c,20));
        thumb.setColor(ink(dark));
        toggle.setThumbDrawable(thumb);
        toggle.setSwitchMinWidth(dp(c,40));
    }
    public static int execution(boolean dark,boolean buy){
        return buy?(dark?0xff33e798:0xff006c41):(dark?0xffff8085:0xffa7122a);
    }
    public static int candleEdge(boolean dark){return dark?0xffffffff:0xff000000;}
    public static int candleBody(boolean dark){return dark?0xff000000:0xffffffff;}
    public enum Role { BUTTON, QUIET, TOOL, SWITCH, NAV, PRIMARY }
    public static void control(Button b,boolean dark,boolean selected){
        Role role=b.getTag() instanceof Role?(Role)b.getTag():Role.BUTTON;
        Context c=b.getContext();
        boolean tab=role==Role.SWITCH||role==Role.NAV;
        boolean solid=role==Role.PRIMARY||selected&&!tab;
        int fill=solid?selectedFill(dark):role==Role.BUTTON?surface(dark):0x00000000;
        int fg=solid?selectedInk(dark):selected||!tab?ink(dark):muted(dark);
        b.setSelected(selected);b.setTextColor(fg);
        b.setStateListAnimator(null);b.setElevation(0);
        GradientDrawable base=new GradientDrawable();
        base.setCornerRadius(dp(c,CONTROL_RADIUS));base.setColor(fill);
        if(!solid&&role==Role.BUTTON)base.setStroke(Math.max(1,dp(c,1)),controlEdge(dark));
        Drawable background=new InsetDrawable(base,dp(c,role==Role.BUTTON?0:XS/2),dp(c,role==Role.PRIMARY?7:6),
                dp(c,role==Role.BUTTON?0:XS/2),dp(c,role==Role.PRIMARY?7:6));
        if(tab){
            GradientDrawable strip=new GradientDrawable();
            strip.setColor(selected?ink(dark):border(dark));
            LayerDrawable layer=new LayerDrawable(new Drawable[]{background,strip});
            layer.setLayerGravity(1,(role==Role.NAV?android.view.Gravity.TOP:android.view.Gravity.BOTTOM)|android.view.Gravity.FILL_HORIZONTAL);
            layer.setLayerHeight(1,selected?dp(c,2):Math.max(1,dp(c,.5f)));
            background=layer;
        }
        GradientDrawable mask=new GradientDrawable();mask.setColor(0xffffffff);mask.setCornerRadius(dp(c,CONTROL_RADIUS));
        int wave=solid?dark?0x30000000:0x35ffffff:dark?0x28ffffff:0x18000000;
        b.setBackgroundTintList(null);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(wave),background,mask));
        b.setMinHeight(dp(c,TOUCH));b.setMinimumHeight(dp(c,TOUCH));
        b.setMinWidth(dp(c,TOUCH));b.setMinimumWidth(dp(c,TOUCH));
        int pad=dp(c,role==Role.BUTTON||role==Role.PRIMARY?S:XS);
        b.setPadding(pad,0,pad,0);
    }
}
