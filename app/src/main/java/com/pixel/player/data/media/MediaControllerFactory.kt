package com.pixel.player.data.media

import android.content.Context
import android.os.Bundle
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaControllerFactory @Inject constructor() {
    fun create(
        context: Context,
        token: SessionToken,
        listener: MediaController.Listener
    ): ListenableFuture<MediaController> {
        return MediaController.Builder(context, token)
            .setListener(listener)
            .setConnectionHints(Bundle().apply { putBoolean(HINT_REORDERS_QUEUE_FOR_SHUFFLE, true) })
            .buildAsync()
    }

    companion object {
        private const val HINT_REORDERS_QUEUE_FOR_SHUFFLE = "com.pixel.player.REORDERS_QUEUE_FOR_SHUFFLE"

        /**
         * Whether [connectionHints] are those of the player UI's controller, which answers a
         * shuffle toggle by reordering the queue. The app's other controllers (auto play, sleep
         * timer, the media notification) do not.
         */
        fun reordersQueueForShuffle(connectionHints: Bundle): Boolean =
            connectionHints.getBoolean(HINT_REORDERS_QUEUE_FOR_SHUFFLE, false)
    }
}
