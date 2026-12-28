package com.pixel.player.data.offline

/** Why a download failed or waits. The database keeps [code]; the Downloads screen shows its text. */
enum class OfflineDownloadError(val code: String) {
    /** The queue waits until enough storage is free. */
    NO_SPACE("no_space"),

    /** The queue waits until the volume that downloads are saved to is connected. */
    LOCATION_UNAVAILABLE("location_unavailable"),
    CONNECTION("connection"),
    ACCESS_DENIED("access_denied"),
    NOT_FOUND("not_found"),
    SERVER("server"),
    NOT_AUDIO("not_audio"),
    TOO_LARGE("too_large"),
    ACCOUNT_UNAVAILABLE("account_unavailable"),

    /** Android stopped the download again and again, and the server can't continue one. */
    INTERRUPTED("interrupted");

    companion object {
        fun fromCode(code: String?): OfflineDownloadError? = entries.firstOrNull { it.code == code }
    }
}

/**
 * Ends a download for a known reason. Not an [java.io.IOException], which stands for a lost
 * connection: only a failure with [canRetry] can go away by itself.
 */
internal class OfflineDownloadException(
    val error: OfflineDownloadError?,
    message: String,
    val canRetry: Boolean = false
) : Exception(message) {
    companion object {
        fun forHttpStatus(code: Int) = OfflineDownloadException(
            error = when (code) {
                401, 403 -> OfflineDownloadError.ACCESS_DENIED
                404, 410 -> OfflineDownloadError.NOT_FOUND
                else -> OfflineDownloadError.SERVER
            },
            message = "Server returned HTTP $code",
            canRetry = code == 408 || code == 429 || code >= 500
        )
    }
}
