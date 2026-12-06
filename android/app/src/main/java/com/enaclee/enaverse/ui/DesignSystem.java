package com.enaclee.enaverse.ui;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.widget.Button;
import android.widget.TextView;
/** R13 native monochrome design tokens. Sizes are dp or sp; no market logic. */
public final class DesignSystem {
    private DesignSystem(){}
    public static final int XS=4,S=8,M=12,L=16,XL=24,TOUCH=48,CONTROL_RADIUS=8,CARD_RADIUS=12;
    public static final int CAPTION=12,BODY=14,TITLE=16,BRAND=24,PRICE=28,CONTROL=13;
    public static int dp(Context c,float n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    public static int background(boolean dark){return dark?0xff080808:0xfff6f6f6;}
    public static int surface(boolean dark){return dark?0xff111111:0xffffffff;}
    public static int ink(boolean dark){return dark?0xfff5f5f5:0xff171717;}
    public static int muted(boolean dark){return dark?0xffb0b0b0:0xff555555;}
    public static int border(boolean dark){return dark?0xff303030:0xffd5d5d5;}
    public static int grid(boolean dark){return dark?0xff292929:0xffe6e6e6;}
    public static int buy(boolean dark){return dark?0xff31b88a:0xff08754f;}
    public static int sell(boolean dark){return dark?0xfff07878:0xffb72e3c;}
    public static int accent(boolean dark){return dark?0xff9bbfee:0xff3261ac;}
    public static int amber(boolean dark){return dark?0xffd5a35b:0xff8a5909;}
    public static int pageInset(int widthDp){return widthDp>=600?XL:widthDp>=360?L:M;}
    public static int portraitChartHeight(int widthDp,int heightDp){
        return Math.max(256,Math.min(480,Math.min((int)(Math.max(280,widthDp)*.94),(int)(Math.max(320,heightDp)*.48))));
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
        Context c=b.getContext();int fg=ink(dark),bg=background(dark);
        b.setSelected(selected);b.setTextColor(selected?bg:fg);
        GradientDrawable fill=shape(c,selected?fg:surface(dark),selected?fg:border(dark),CONTROL_RADIUS);
        RippleDrawable ripple=new RippleDrawable(ColorStateList.valueOf(selected?0x30000000:dark?0x28ffffff:0x20000000),fill,null);
        b.setBackground(new InsetDrawable(ripple,0,dp(c,XS),0,dp(c,XS)));
        b.setBackgroundTintList(null);b.setMinHeight(dp(c,TOUCH));b.setMinimumHeight(dp(c,TOUCH));
        b.setMinWidth(dp(c,TOUCH));b.setMinimumWidth(dp(c,TOUCH));b.setPadding(dp(c,S),0,dp(c,S),0);
    }
}
