package com.vikash.vaultcalls;

import android.os.ParcelFileDescriptor;

interface IRecorder {
    void destroy() = 16777114;
    /** Starts recording 16-bit mono PCM as a WAV into out. Returns "" on success, otherwise an error text. */
    String start(in ParcelFileDescriptor out, int source, int sampleRate);
    /** Stops and finalises the WAV. Returns "bytes=..;peak=.." */
    String stop();
}
