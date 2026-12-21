package com.lostf1sh.pixelplayeross.presentation.navidrome

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeLoginError
import com.lostf1sh.pixelplayeross.data.navidrome.SubsonicServerFeature
import com.lostf1sh.pixelplayeross.data.navidrome.enabledServerFeatures
import com.lostf1sh.pixelplayeross.data.network.navidrome.ServerCapabilities
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicServerType
import com.lostf1sh.pixelplayeross.ui.theme.RoundedSans

/** Server type with its version, e.g. "Navidrome 0.58.0" or "Subsonic server · API 1.16.1". */
fun subsonicServerLabel(capabilities: ServerCapabilities, resources: Resources): String {
    val name = when (capabilities.serverType) {
        SubsonicServerType.NAVIDROME -> resources.getString(R.string.subsonic_server_navidrome)
        SubsonicServerType.GONIC -> resources.getString(R.string.subsonic_server_gonic)
        SubsonicServerType.LMS -> resources.getString(R.string.subsonic_server_lms)
        SubsonicServerType.NEXTCLOUD_MUSIC -> resources.getString(R.string.subsonic_server_nextcloud_music)
        SubsonicServerType.AIRSONIC -> resources.getString(R.string.subsonic_server_airsonic)
        SubsonicServerType.OTHER_OPEN_SUBSONIC ->
            capabilities.type?.takeIf { it.isNotBlank() }
                ?: resources.getString(R.string.subsonic_server_opensubsonic)
        SubsonicServerType.LEGACY -> resources.getString(R.string.subsonic_server_legacy)
    }
    val serverVersion = capabilities.serverVersion
    val apiVersion = capabilities.apiVersion
    return when {
        serverVersion != null -> resources.getString(R.string.subsonic_server_with_version, name, serverVersion)
        apiVersion != null -> resources.getString(R.string.subsonic_server_with_api_version, name, apiVersion)
        else -> name
    }
}

/** Enabled features as one line, e.g. "Lyrics, Fast sync, Play queue". */
fun subsonicFeatureSummary(capabilities: ServerCapabilities, resources: Resources): String {
    val features = enabledServerFeatures(capabilities)
    if (features.isEmpty()) return resources.getString(R.string.subsonic_features_none)
    return features.joinToString(resources.getString(R.string.subsonic_features_separator)) {
        resources.getString(it.labelRes)
    }
}

@get:StringRes
private val SubsonicServerFeature.labelRes: Int
    get() = when (this) {
        SubsonicServerFeature.LYRICS -> R.string.subsonic_feature_lyrics
        SubsonicServerFeature.FAST_SYNC -> R.string.subsonic_feature_fast_sync
        SubsonicServerFeature.PLAY_QUEUE -> R.string.subsonic_feature_play_queue
        SubsonicServerFeature.PLAYBACK_REPORT -> R.string.subsonic_feature_playback_report
        SubsonicServerFeature.TRANSCODE_SEEK -> R.string.subsonic_feature_transcode_seek
        SubsonicServerFeature.SONIC_SIMILARITY -> R.string.subsonic_feature_sonic_similarity
    }

/** Explains a failed sign-in or server probe. */
fun NavidromeLoginError.toMessage(resources: Resources): String = when (this) {
    NavidromeLoginError.WrongCredentials -> resources.getString(R.string.navidrome_error_wrong_credentials)
    NavidromeLoginError.InvalidApiKey -> resources.getString(R.string.navidrome_error_invalid_api_key)
    NavidromeLoginError.TokenAuthUnsupported -> resources.getString(R.string.navidrome_error_token_unsupported)
    NavidromeLoginError.AuthMethodUnsupported -> resources.getString(R.string.navidrome_error_auth_method_unsupported)
    NavidromeLoginError.NotAuthorized -> resources.getString(R.string.navidrome_error_not_authorized)
    NavidromeLoginError.ServerTooOld -> resources.getString(R.string.navidrome_error_server_too_old)
    NavidromeLoginError.ClientTooOld -> resources.getString(R.string.navidrome_error_client_too_old)
    NavidromeLoginError.NotSubsonicServer -> resources.getString(R.string.navidrome_error_not_subsonic)
    is NavidromeLoginError.RateLimited -> retryAfterSeconds?.takeIf { it > 0 }?.let { seconds ->
        val count = seconds.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        resources.getQuantityString(R.plurals.navidrome_error_rate_limited_seconds, count, count)
    } ?: resources.getString(R.string.navidrome_error_rate_limited)
    is NavidromeLoginError.ServerError -> resources.getString(R.string.navidrome_error_server_error, status)
    NavidromeLoginError.Unreachable -> resources.getString(R.string.navidrome_error_unreachable)
    NavidromeLoginError.SecureConnectionFailed -> resources.getString(R.string.navidrome_error_secure_connection)
    is NavidromeLoginError.InvalidServerUrl -> message.ifBlank { resources.getString(R.string.navidrome_error_not_subsonic) }
    is NavidromeLoginError.ServerMessage -> resources.getString(R.string.navidrome_error_server_message, code, message)
    is NavidromeLoginError.Unknown -> message?.takeIf { it.isNotBlank() }
        ?.let { resources.getString(R.string.navidrome_error_unknown_detail, it) }
        ?: resources.getString(R.string.navidrome_error_unknown)
}

/**
 * Server type, version and enabled features, for the accounts card and the dashboard. Shows a
 * placeholder while capabilities are unknown (read on the first sync after an upgrade).
 */
@Composable
fun NavidromeServerSummary(
    capabilities: ServerCapabilities?,
    modifier: Modifier = Modifier
) {
    val resources = LocalContext.current.resources
    val label = remember(capabilities, resources) { capabilities?.let { subsonicServerLabel(it, resources) } }
    val features = remember(capabilities, resources) {
        capabilities?.let { subsonicFeatureSummary(it, resources) } ?: resources.getString(R.string.subsonic_server_unknown)
    }
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Rounded.Dns,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column {
            if (label != null) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = RoundedSans,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = features,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = RoundedSans,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
