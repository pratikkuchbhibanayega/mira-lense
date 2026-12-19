package com.mira.tester.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;

import com.mira.tester.core.Net;

/** Real connectivity check, so a dead network pauses the run instead of burning AI retries. */
public class AndroidNet implements Net {
    private final Context c;

    public AndroidNet(Context c) {
        this.c = c.getApplicationContext();
    }

    public boolean online() {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        } catch (Exception e) {
            return true;                     // never block a run on a permissions quirk
        }
    }
}
