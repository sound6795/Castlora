package com.castlora.app;

import android.app.Application;

/** Installs crash recording before any screen is created. */
public class CastloraApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        CrashLog.install(this);
    }
}
