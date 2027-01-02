package com.pixel.player.desktop.server;

public class NativeHttp {
    public static native long newCall(byte[] method, byte[] url, byte[] headers, byte[] body, int timeoutSeconds);
    public static native byte[] execute(long call, long maxBytes);
    public static native void cancel(long call);
}
