package com.enaclee.enaverse.data;

import com.enaclee.enaverse.core.VenueMatrix;
import java.io.File;

/** Test-only access to the package-private writer, without starting a network session. */
public final class VenueHistoryFixture {
    private VenueHistoryFixture() {}

    public static void append(File root,String session,VenueMatrix.Frame... frames) throws Exception {
        VenueHistory history=new VenueHistory(root);
        for(VenueMatrix.Frame frame:frames)history.append(frame,session);
    }
}
