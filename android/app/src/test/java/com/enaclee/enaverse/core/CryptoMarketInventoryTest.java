package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class CryptoMarketInventoryTest {
    @Test public void exactSixAssetsAndTwelveUniquePublicMarkets(){
        List<Market> markets=Market.activeDefaults();
        Set<String> expected=new HashSet<>();
        for(String a:Arrays.asList("BTC","ETH","SOL","XRP","DOGE","HYPE")){expected.add("spot:"+a+"USDT");expected.add("linear:"+a+"USDT");}
        Set<String> actual=new HashSet<>();
        assertEquals(12,markets.size());
        for(Market m:markets){assertTrue(actual.add(m.id));assertEquals(m.asset+"USDT",m.symbol);assertEquals(0,m.deliveryAt);if(m.category.equals("linear"))assertEquals("spot:"+m.symbol,m.peer());}
        assertEquals(expected,actual);
    }
}
