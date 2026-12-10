package com.vikash.vaultcalls;

import android.os.ParcelFileDescriptor;

interface IRecorder {
    void destroy() = 16777114;
    /** Starts recording 16-bit mono PCM as a WAV into fd. Returns "" on success, otherwise an error text. */
    String start(in ParcelFileDescriptor fd, int source, int sampleRate) = 1;
    /** Stops and finalises the WAV. Returns "bytes=..;peak=.." */
    String stop() = 2;
}
