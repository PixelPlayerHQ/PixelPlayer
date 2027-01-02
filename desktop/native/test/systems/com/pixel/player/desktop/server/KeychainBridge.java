package com.pixel.player.desktop.server;

public class KeychainBridge {
    public static native int store(byte[] service, byte[] account, byte[] label, byte[] secret);
    public static native byte[] load(byte[] service, byte[] account);
    public static native int remove(byte[] service, byte[] account);
}
