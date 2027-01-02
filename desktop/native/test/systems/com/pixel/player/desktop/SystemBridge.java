package com.pixel.player.desktop;

public class SystemBridge {
    public static native boolean isMotionReduced();
    public static native byte[] languages();
    public static native byte[] timeOfDay(long ms, byte[] language);
    public static native byte[] chooseFolder(byte[] message);
    public static native byte[] choosePlaylist(byte[] message);
    public static native byte[] choosePlaylistTarget(byte[] name);
}
