package com.vikash.vaultcalls;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.AttributionSource;

/** Context that identifies itself as the shell (uid 2000). Only used inside the shell helper process. */
public class FakeContext extends ContextWrapper {
    public FakeContext(Context base) { super(base); }
    public String getPackageName() { return "com.android.shell"; }
    public String getOpPackageName() { return "com.android.shell"; }
    public Context getApplicationContext() { return this; }
    // Android 14+ asks for the device id when audio is opened; 0 is the phone itself
    public int getDeviceId() { return 0; }
    public AttributionSource getAttributionSource() {
        return new AttributionSource.Builder(2000).setPackageName("com.android.shell").build();
    }
}
