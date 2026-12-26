package org.weboard.ime.speech;

import java.io.IOException;

public final class SpeechDecoder {
    static { System.loadLibrary("weboard_speech"); }
    private SpeechDecoder() {}
    public static native long newJob();
    public static native void stopJob(long job);
    public static native void freeJob(long job);
    public static native byte[] decode(long job, String model, String recording) throws IOException;
}
