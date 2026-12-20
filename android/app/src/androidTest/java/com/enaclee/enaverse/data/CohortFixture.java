package com.enaclee.enaverse.data;

import android.content.Context;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

/** Only instrumentation can advance an isolated cohort's clock. */
public final class CohortFixture {
    private CohortFixture(){}
    public static ActualModelCohort open(Context context,String name,long at){
        if(!name.startsWith("series-test-"))throw new IllegalArgumentException("Expected an isolated fixture");
        return new ActualModelCohort(context,name,Clock.fixed(Instant.ofEpochMilli(at),ZoneOffset.UTC));
    }
}
