package com.pixel.player.desktop.server

import com.pixel.player.desktop.engine.loadNativeLibrary

/** Passwords and tokens by account. They are nowhere else on disk. */
internal interface Secrets {
    fun load(account: String): String?

    /** [label] is what a person sees of it in the program of the system for passwords. False when it could not be stored. */
    fun store(account: String, label: String, secret: String): Boolean
    fun remove(account: String)
}

/**
 * The login keychain of macOS, the credentials of Windows or the Secret Service of Linux, with one
 * entry per account under [service].
 */
internal class Keychain(service: String = "com.pixel.player.desktop") : Secrets {
    private val service = service.encodeToByteArray()

    override fun load(account: String): String? = KeychainBridge.load(service, account.encodeToByteArray())?.decodeToString()

    override fun store(account: String, label: String, secret: String): Boolean {
        val error = KeychainBridge.store(service, account.encodeToByteArray(), label.encodeToByteArray(), secret.encodeToByteArray())
        if (error != 0) System.err.println("Servers: the system took no password: error $error")
        return error == 0
    }

    override fun remove(account: String) {
        KeychainBridge.remove(service, account.encodeToByteArray())
    }
}

/** The functions of the engine for passwords. They return 0 or an error number of the system. */
private object KeychainBridge {
    init {
        loadNativeLibrary(KeychainBridge::class.java)
    }

    @JvmStatic external fun store(service: ByteArray, account: ByteArray, label: ByteArray, secret: ByteArray): Int
    @JvmStatic external fun load(service: ByteArray, account: ByteArray): ByteArray?
    @JvmStatic external fun remove(service: ByteArray, account: ByteArray): Int
}
