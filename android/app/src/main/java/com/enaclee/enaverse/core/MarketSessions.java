package com.enaclee.enaverse.core;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Indicative local business sessions, not an exchange calendar or measured liquidity. */
public final class MarketSessions {
    private MarketSessions(){}
    public enum Centre {
        SYDNEY("Сидней","Australia/Sydney",8,17),
        TOKYO("Токио","Asia/Tokyo",9,18),
        LONDON("Лондон","Europe/London",8,17),
        NEW_YORK("Нью-Йорк","America/New_York",8,17);
        public final String label;public final ZoneId zone;public final int open,close;
        Centre(String label,String zone,int open,int close){this.label=label;this.zone=ZoneId.of(zone);this.open=open;this.close=close;}
        public boolean active(Instant now){ZonedDateTime t=now.atZone(zone);return weekday(t.toLocalDate())&&t.getHour()>=open&&t.getHour()<close;}
    }
    private static boolean weekday(LocalDate d){return d.getDayOfWeek()!=DayOfWeek.SATURDAY&&d.getDayOfWeek()!=DayOfWeek.SUNDAY;}
    public static final class State {
        public final Instant at,next;public final Centre nextCentre;public final boolean nextOpens;
        public final List<Centre> active;
        State(Instant at,List<Centre> active,Instant next,Centre centre,boolean opens){this.at=at;this.active=Collections.unmodifiableList(active);this.next=next;nextCentre=centre;nextOpens=opens;}
        public String title(){if(active.isEmpty())return "Между основными сессиями";List<String> names=new ArrayList<>();for(Centre c:active)names.add(c.label);return String.join(" + ",names);}
        public String nextLabel(ZoneId deviceZone){return nextCentre.label+" · "+(nextOpens?"открытие":"закрытие")+" "+DateTimeFormatter.ofPattern("EEE HH:mm",new Locale("ru")).format(next.atZone(deviceZone))+" · "+deviceZone.getId();}
        public String context(boolean cfd){
            String s=active.contains(Centre.LONDON)&&active.contains(Centre.NEW_YORK)
                ?"Перекрытие Европы и США обычно усиливает активность на FX и золоте. Спред и глубину нужно проверять по текущим данным."
                :active.isEmpty()?"Основные деловые сессии не активны. На FX и золоте активность может быть ниже; возможны широкие спреды."
                :"Сессия задаёт контекст активности. Ликвидность конкретной пары зависит от её спреда, глубины и потока сделок.";
            return s+(cfd?"\nЧасы CFD, перерывы и праздники уточняй в спецификации Bybit. Этот календарь не подтверждает, что CFD сейчас открыт.":"\nКрипторынки работают 24/7. Эти часы не означают их открытие или закрытие.");
        }
    }
    public static State at(long utc){
        Instant now=Instant.ofEpochMilli(utc),next=null;Centre centre=null;boolean opens=false;List<Centre> active=new ArrayList<>();
        for(Centre c:Centre.values()){
            if(c.active(now))active.add(c);
            LocalDate today=now.atZone(c.zone).toLocalDate();
            for(int i=0;i<8;i++){LocalDate day=today.plusDays(i);if(!weekday(day))continue;
                for(int h:new int[]{c.open,c.close}){Instant boundary=day.atTime(h,0).atZone(c.zone).toInstant();
                    if(boundary.isAfter(now)&&(next==null||boundary.isBefore(next))){next=boundary;centre=c;opens=h==c.open;}
                }
            }
        }
        return new State(now,active,next,centre,opens);
    }
}
