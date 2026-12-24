package com.pixel.player

import android.util.Log
import timber.log.Timber

/**
 * A release-optimized Timber Tree that:
 * - Only logs WARN, ERROR, and WTF (suppresses VERBOSE, DEBUG, and INFO)
 * - Strips method/line information for performance
 */
class ReleaseTree : Timber.Tree() {
    
    override fun isLoggable(tag: String?, priority: Int): Boolean {
        return priority >= Log.WARN
    }
    
    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
        val logTag = tag ?: DEFAULT_TAG
        when (priority) {
            Log.WARN -> Log.w(logTag, message, t)
            Log.ERROR -> Log.e(logTag, message, t)
            Log.ASSERT -> Log.wtf(logTag, message, t)
        }
    }

    private companion object {
        const val DEFAULT_TAG = "PixelPlayer"
    }
}
