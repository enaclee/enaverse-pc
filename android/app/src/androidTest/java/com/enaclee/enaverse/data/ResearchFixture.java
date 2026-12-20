package com.enaclee.enaverse.data;

import android.content.Context;
import java.io.File;

/** Keep consent and all potential dataset writes in a private instrumentation fixture. */
public final class ResearchFixture {
    private ResearchFixture() {}
    public static BackgroundResearch open(Context context, String name) {
        if (!name.startsWith("series-test-")) throw new IllegalArgumentException("Expected an isolated fixture");
        return new BackgroundResearch(context, name, new File(context.getCacheDir(), name));
    }
}
