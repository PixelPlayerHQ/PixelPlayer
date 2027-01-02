package com.pixel.player.desktop.engine;

public class NativeStream {
    public static native long open(byte[] path, long durationMs, long maxUnknownBytes, long reservedBytes, long patienceMs);
    public static native void provide(long stream, byte[] method, byte[] url, byte[] headers, byte[] body);
    public static native void load(long stream, boolean isWanted);
    public static native byte[] await(long stream, long loaded, long step, long ms);
    public static native void close(long stream);
}
