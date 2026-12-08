package com.enaclee.enaverse.core;
import java.time.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class MarketSessionsTest {
    private static long t(String s){return Instant.parse(s).toEpochMilli();}
    @Test public void londonAndNewYorkFollowIndependentDstRules(){
        assertFalse(MarketSessions.at(t("2026-03-06T12:30:00Z")).active.contains(MarketSessions.Centre.NEW_YORK));
        assertTrue(MarketSessions.at(t("2026-03-09T12:30:00Z")).active.contains(MarketSessions.Centre.NEW_YORK));
        assertFalse(MarketSessions.at(t("2026-03-09T07:30:00Z")).active.contains(MarketSessions.Centre.LONDON));
        assertTrue(MarketSessions.at(t("2026-03-30T07:30:00Z")).active.contains(MarketSessions.Centre.LONDON));
    }
    @Test public void australianSummerAndLocalWeekdayAreRespected(){
        assertTrue(MarketSessions.at(t("2026-12-06T22:00:00Z")).active.contains(MarketSessions.Centre.SYDNEY));
        assertFalse(MarketSessions.at(t("2026-07-05T21:30:00Z")).active.contains(MarketSessions.Centre.SYDNEY));
        assertTrue(MarketSessions.at(t("2026-07-05T22:00:00Z")).active.contains(MarketSessions.Centre.SYDNEY));
        assertTrue(MarketSessions.at(t("2026-12-05T12:00:00Z")).active.isEmpty());
    }
    @Test public void exactCloseIsExcludedAndNextEventIsFuture(){
        MarketSessions.State before=MarketSessions.at(t("2026-12-08T16:59:59Z"));
        assertEquals(Instant.parse("2026-12-08T17:00:00Z"),before.next);
        assertEquals(MarketSessions.Centre.LONDON,before.nextCentre);assertFalse(before.nextOpens);
        MarketSessions.State close=MarketSessions.at(t("2026-12-08T17:00:00Z"));
        assertFalse(close.active.contains(MarketSessions.Centre.LONDON));assertTrue(close.next.isAfter(close.at));
        assertTrue(close.nextLabel(ZoneId.of("Europe/Minsk")).contains("Europe/Minsk"));
        assertTrue(close.context(false).contains("24/7"));assertTrue(close.context(true).contains("не подтверждает"));
    }
}
