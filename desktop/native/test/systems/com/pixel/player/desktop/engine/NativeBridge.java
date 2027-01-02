package com.pixel.player.desktop.engine;

public class NativeBridge {
    public static native byte[] probe(byte[] path);
    public static native long open(boolean isSilent);
    public static native void close(long handle);
    public static native void free(long handle);
    public static native void play(long handle, long token, byte[] path, long stream, float gainDb, long durationMs, long startMs, boolean isPaused);
    public static native void selectOutput(long handle, byte[] deviceId);
    public static native long position(long handle);
    public static native byte[] devices(long handle);
    public static native byte[] nextEvent(long handle, boolean isWaiting);
}
