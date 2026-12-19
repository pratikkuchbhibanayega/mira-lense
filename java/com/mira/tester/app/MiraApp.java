package com.mira.tester.app;

import android.app.Application;

/**
 * Installs the crash note before anything else runs, so a crash on launch still leaves something to share.
 * The handler is the simplest thing that can work: a plain file write, no threads, no libraries, then the
 * previous handler is called so Android still behaves as it always does.
 */
public class MiraApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    CrashLog.write(MiraApp.this, e);
                } catch (Throwable ignored) {
                }
                if (previous != null) previous.uncaughtException(t, e);
            }
        });
    }
}
