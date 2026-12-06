package com.enaclee.enaverse.core;
import com.enaclee.enaverse.ui.DesignSystem;
import org.junit.Test;
import static org.junit.Assert.*;
public class DesignSystemTest {
    private static double channel(int c){double x=c/255d;return x<=.04045?x/12.92:Math.pow((x+.055)/1.055,2.4);}
    private static double luminance(int c){return .2126*channel((c>>16)&255)+.7152*channel((c>>8)&255)+.0722*channel(c&255);}
    private static double contrast(int a,int b){double x=luminance(a),y=luminance(b);return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);}
    @Test public void textAndMarketColorsMeetContrastOnBothSurfaces(){
        for(boolean dark:new boolean[]{true,false})for(int bg:new int[]{DesignSystem.background(dark),DesignSystem.surface(dark)})
            for(int fg:new int[]{DesignSystem.ink(dark),DesignSystem.muted(dark),DesignSystem.buy(dark),DesignSystem.sell(dark)})assertTrue("Contrast "+Integer.toHexString(fg)+" on "+Integer.toHexString(bg),contrast(fg,bg)>=4.5);
    }
    @Test public void spacingAndChartSizeAreBounded(){
        for(int w:new int[]{320,360,600,840}){assertEquals(0,DesignSystem.pageInset(w)%4);assertTrue(DesignSystem.portraitChartHeight(w,640)>=256);assertTrue(DesignSystem.portraitChartHeight(w,1200)<=480);}
        assertEquals(48,DesignSystem.TOUCH);assertEquals(12,DesignSystem.pageInset(320));assertEquals(16,DesignSystem.pageInset(360));assertEquals(24,DesignSystem.pageInset(600));
    }
}
