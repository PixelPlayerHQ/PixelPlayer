package com.pixel.player.data.youtube.account

import com.pixel.player.data.youtube.YouTubeAccount
import com.pixel.player.data.youtube.YouTubeAccounts
import com.pixel.player.data.youtube.YouTubeChannel
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeItemPage
import com.pixel.player.data.youtube.YouTubeLibraryKind
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.YouTubeWebSession
import com.pixel.player.data.youtube.innertube.InnerTubeAccountEndpoint
import com.pixel.player.data.youtube.innertube.InnerTubeParser
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The account on the YouTube Music website, signed in to with the cookies of its sign-in page. */
@Singleton
class InnerTubeAccounts @Inject constructor(
    private val client: YouTubeAccountClient,
    private val sessions: YouTubeSessions,
) : YouTubeAccounts {

    override val account: Flow<YouTubeAccount?> = sessions.account
        // New cookies are nothing to tell about.
        .distinctUntilChanged { old, new -> old?.id == new?.id && (old?.login == null) == (new?.login == null) }
        .map { stored ->
            stored?.let { YouTubeAccount(it.name, it.handle, it.avatarUrl, isExpired = it.login == null) }
        }

    override suspend fun channelsOf(session: YouTubeWebSession): List<YouTubeChannel> {
        val page = DataSyncId.parse(session.dataSyncId)
        val channels = try {
            val (answer, _) = client.tryOut(
                YouTubeLogin.of(session, pageId = null),
                InnerTubeAccountEndpoint.ACCOUNTS_LIST,
                buildJsonObject {
                    put("requestType", "ACCOUNTS_LIST_REQUEST_TYPE_CHANNEL_SWITCHER")
                    put("callCircumstance", "SWITCHING_USERS_FULL")
                },
            )
            AccountParser.channels(answer, page)
        } catch (e: YouTubeException) {
            if (e.problem != YouTubeProblem.CHANGED) throw e
            emptyList()
        }
        return channels.ifEmpty {
            val (menu, _) = client.tryOut(
                YouTubeLogin.of(session, page.pageId),
                InnerTubeAccountEndpoint.ACCOUNT_MENU,
            )
            listOf(AccountParser.activeChannel(menu, page.pageId) ?: YouTubeChannel(page.pageId, NAMELESS, isSelected = true))
        }
    }

    override suspend fun signIn(session: YouTubeWebSession, channel: YouTubeChannel) {
        val begun = sessions.beginSignIn()
        val (menu, login) = client.tryOut(
            YouTubeLogin.of(session, channel.pageId),
            InnerTubeAccountEndpoint.ACCOUNT_MENU,
        )
        val active = AccountParser.activeChannel(menu, channel.pageId)
        sessions.signIn(
            StoredYouTubeAccount(
                id = UUID.randomUUID().toString(),
                name = active?.name ?: channel.name,
                handle = active?.handle ?: channel.handle,
                avatarUrl = active?.avatarUrl ?: channel.avatarUrl,
                login = login,
            ),
            begun,
        )
    }

    override suspend fun signOut() = sessions.signOut()

    override suspend fun library(kind: YouTubeLibraryKind): YouTubeItemPage {
        val owner = client.owner() ?: throw YouTubeException(YouTubeProblem.SIGNED_OUT, "Nobody is signed in")
        val page = when (kind) {
            YouTubeLibraryKind.PLAYLISTS -> library(owner, "FEmusic_liked_playlists")
            YouTubeLibraryKind.ALBUMS -> library(owner, "FEmusic_liked_albums")
            // What the website lists as "Artists" are those of the saved songs. Who never saved a
            // song may still follow some.
            YouTubeLibraryKind.ARTISTS -> library(owner, "FEmusic_library_corpus_track_artists")
                .takeIf { it.items.isNotEmpty() || it.continuation != null }
                ?: library(owner, "FEmusic_library_corpus_artists")
        }
        return page.markedFor(owner)
    }

    override suspend fun libraryMore(continuation: String): YouTubeItemPage {
        val mark = requireNotNull(AccountMark.read(continuation)) { "Not a continuation of a library" }
        return client.more(mark.owner, mark.value, InnerTubeParser::libraryMore).markedFor(mark.owner)
    }

    private suspend fun library(owner: String, browseId: String): YouTubeItemPage =
        client.browse(owner, browseId, parse = InnerTubeParser::library)

    private fun YouTubeItemPage.markedFor(owner: String) =
        copy(continuation = continuation?.let { AccountMark.put(owner, it) })

    private companion object {
        /** For an account whose name can't be read. A brand, so the same in every language. */
        const val NAMELESS = "YouTube Music"
    }
}
