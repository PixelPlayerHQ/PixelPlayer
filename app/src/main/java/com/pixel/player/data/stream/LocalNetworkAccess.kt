package com.pixel.player.data.stream

import android.annotation.SuppressLint
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.NoRouteToHostException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Android 17's permission for reaching servers on the local network. Without it a connection to
 * one fails like it does to a server that is switched off.
 */
@Singleton
class LocalNetworkAccess @Inject constructor(@param:ApplicationContext private val context: Context) {

    private val reportedMissing = AtomicBoolean(false)

    val isMissing: Boolean
        get() = Build.VERSION.SDK_INT >= FIRST_SDK_WITH_PERMISSION &&
            ContextCompat.checkSelfPermission(context, PERMISSION) != PackageManager.PERMISSION_GRANTED

    /** Whether [serverUrl] is on the local network, by its host or by the address that resolves to. */
    suspend fun isLocalServer(serverUrl: String): Boolean {
        val host = serverUrl.toHttpUrlOrNull()?.host ?: return false
        if (CloudStreamSecurity.isLocalNetworkHost(host)) return true
        return withContext(Dispatchers.IO) {
            runCatching { InetAddress.getAllByName(host).any(CloudStreamSecurity::isLocalNetworkAddress) }
                .getOrDefault(false)
        }
    }

    /** Whether the missing permission can be why connecting to [serverUrl] failed with [failure]. */
    suspend fun explains(failure: Throwable, serverUrl: String): Boolean {
        val isUnreachable = failure is ConnectException || failure is NoRouteToHostException ||
            failure is InterruptedIOException
        return isUnreachable && isMissing && isLocalServer(serverUrl)
    }

    /** Whether one of the saved [serverUrls] can't be reached without the permission. */
    suspend fun isMissingFor(serverUrls: List<String>): Boolean {
        val isNeeded = isMissing && serverUrls.any { isLocalServer(it) }
        if (isNeeded) reportedMissing.set(true)
        return isNeeded
    }

    /** True once after the permission was granted that [isMissingFor] had found missing. */
    fun takeGrant(): Boolean = !isMissing && reportedMissing.getAndSet(false)

    companion object {
        private const val FIRST_SDK_WITH_PERMISSION = 37

        @SuppressLint("InlinedApi")
        const val PERMISSION = Manifest.permission.ACCESS_LOCAL_NETWORK
    }
}
