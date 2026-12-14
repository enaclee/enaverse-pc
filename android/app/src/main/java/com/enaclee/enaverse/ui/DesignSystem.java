package com.enaclee.enaverse.ui;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.widget.Button;
import android.widget.TextView;
/** Native design tokens. Night mode uses luminance, symbols and geometry for all states. */
public final class DesignSystem {
    private DesignSystem(){}
    public static final int XS=4,S=8,M=12,L=16,XL=24,TOUCH=48,CONTROL_RADIUS=16,CARD_RADIUS=20;
    public static final int CAPTION=12,BODY=14,TITLE=16,BRAND=24,PRICE=28,CONTROL=13;
    public static int dp(Context c,float n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    public static int background(boolean dark){return dark?0xff000000:0xfff5f7fb;}
    public static int surface(boolean dark){return dark?0xff111111:0xffffffff;}
    public static int ink(boolean dark){return dark?0xfffafafa:0xff1b1c20;}
    public static int muted(boolean dark){return dark?0xffbdbdbd:0xff535965;}
    public static int border(boolean dark){return dark?0xff333333:0xffdce0e8;}
    public static int grid(boolean dark){return dark?0xff2b2b2b:0xffe6e9ef;}
    public static int buy(boolean dark){return dark?0xffffffff:0xff08754f;}
    public static int sell(boolean dark){return dark?0xff999999:0xffb72e3c;}
    public static int accent(boolean dark){return dark?0xffe5e5e5:0xff245cab;}
    public static int amber(boolean dark){return dark?0xffcccccc:0xff8a5909;}
    public static int selectedFill(boolean dark){return dark?accent(true):0xffd3e3fd;}
    public static int selectedInk(boolean dark){return dark?background(true):0xff173b70;}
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
    }
    public static void control(Button b,boolean dark,boolean selected){
        Context c=b.getContext();
        b.setSelected(selected);b.setTextColor(selected?selectedInk(dark):ink(dark));
        GradientDrawable fill=shape(c,selected?selectedFill(dark):surface(dark),selected?accent(dark):border(dark),CONTROL_RADIUS);
        RippleDrawable ripple=new RippleDrawable(ColorStateList.valueOf(selected?0x30000000:dark?0x28ffffff:0x20000000),fill,null);
        b.setBackground(new InsetDrawable(ripple,0,dp(c,XS),0,dp(c,XS)));
        b.setBackgroundTintList(null);b.setMinHeight(dp(c,TOUCH));b.setMinimumHeight(dp(c,TOUCH));
        b.setMinWidth(dp(c,TOUCH));b.setMinimumWidth(dp(c,TOUCH));b.setPadding(dp(c,S),0,dp(c,S),0);
    }
}
