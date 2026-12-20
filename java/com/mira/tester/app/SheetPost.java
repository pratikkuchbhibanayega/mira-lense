package com.mira.tester.app;

import com.mira.tester.map.SheetHttp;
import com.mira.tester.map.SheetLog;

/** The one place the sheet log goes out over the network: the hop through the script's redirect is in SheetHttp. */
public final class SheetPost {

    private SheetPost() {
    }

    public static final SheetLog.Poster POSTER = SheetHttp.poster();
}
