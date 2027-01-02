package com.pixel.player.desktop.ui

import com.pixel.player.desktop.library.SmartList
import com.pixel.player.desktop.library.UNKNOWN_ARTIST
import com.pixel.player.desktop.model.AudioFormat
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.player.RepeatMode
import com.pixel.player.desktop.player.ReplayGainMode
import com.pixel.player.desktop.server.Server
import com.pixel.player.desktop.server.ServerKind
import com.pixel.player.desktop.server.ServerLoss
import com.pixel.player.desktop.server.ServerProblem
import com.pixel.player.desktop.server.ServerStatus
import com.pixel.player.desktop.ui.language.appLanguage
import com.pixel.player.desktop.Host
import java.util.Locale

/** Every text that a person reads in this app, in the [appLanguage]. Observed, so that another language shows at once. */
val Strings: Texts get() = appLanguage.texts

/**
 * The texts in English. Another language overrides what is open, and what it leaves out stays
 * English. The closed ones are the same everywhere or put together from the others.
 */
open class Texts {
    val AppName get() = "PixelPlayer"

    open val Songs get() = "Songs"
    open val Albums get() = "Albums"
    open val Artists get() = "Artists"
    open val Favorites get() = "Favorites"
    open val Folders get() = "Folders"
    open val Library get() = "Library"
    open val SearchResults get() = "Search results"
    open val SearchLibrary get() = "Search library"
    val SearchShortcut get() = if (Host.isMac) "⌘ K" else command("F")
    /** How a shortcut is written where the keys have words on them. */
    fun command(key: String) = "$ControlKey+$key"
    protected open val ControlKey get() = "Ctrl"
    open val MainMenu get() = "Main menu"
    open val ClearSearch get() = "Clear search"
    open val ToggleSidebar get() = "Toggle sidebar"
    open val Back get() = "Back"
    open val Forward get() = "Forward"
    open val Equalizer get() = "Equalizer"
    open val MiniPlayer get() = "Mini player"
    open val SidePanel get() = "Toggle side panel"
    open val NowPlaying get() = "Now playing"

    open val Play get() = "Play"
    open val Pause get() = "Pause"
    open val PreviousSong get() = "Previous song"
    open val NextSong get() = "Next song"
    open val Shuffle get() = "Shuffle"
    open val PlayAll get() = "Play all"
    open val Seek get() = "Seek"
    open val Volume get() = "Volume"
    open val Mute get() = "Mute"
    open val Unmute get() = "Unmute"
    open val RepeatOff get() = "Repeat is off"
    open val RepeatQueue get() = "Repeat queue"
    open val RepeatSong get() = "Repeat song"
    open val AudioOutput get() = "Audio output"
    open val SystemDefault get() = "System default"

    val Number get() = "#"
    open val Title get() = "Title"
    open val Artist get() = "Artist"
    open val Album get() = "Album"
    open val Year get() = "Year"
    open val Format get() = "Format"
    open val Duration get() = "Duration"
    open val DateAdded get() = "Date added"
    open val NoSongs get() = "No songs here"
    open val NoFavorites get() = "No favorites yet"
    open val FavoritesHint get() = "Use the heart beside a song"
    open fun noMatches(query: String) = "No matches for ‘$query’"
    open val ViewOptions get() = "View options"
    open val ColumnsWhenSpacePermits get() = "Columns when space permits"
    open val SongOptions get() = "Song options"
    open val Playing get() = "Playing"

    open val Queue get() = "Queue"
    open val Lyrics get() = "Lyrics"

    /** The same beside the queue, where there is little room. */
    open val LyricsTab get() = Lyrics
    open val ClosePanel get() = "Close panel"
    open val UpNext get() = "Up next"
    open val QueueOptions get() = "Queue options"
    open val ClearUpNext get() = "Clear up next"
    open val EmptyQueue get() = "The queue is empty"
    open val NoLyrics get() = "No lyrics for this song"
    open val Synced get() = "Synced"
    open val FollowLyrics get() = "Follow lyrics"
    open val PlayNow get() = "Play now"
    open val RemoveFromQueue get() = "Remove from queue"
    open val Reorder get() = "Drag to move"

    open val PlayNext get() = "Play next"
    open val AddToQueue get() = "Add to queue"
    open val GoToAlbum get() = "Go to album"
    open val GoToArtist get() = "Go to artist"
    open val AddToFavorites get() = "Add to favorites"
    open val RemoveFromFavorites get() = "Remove from favorites"
    open val SongInfo get() = "Song info"
    val ShowFile get() = if (Host.isMac) ShowInFinder else ShowInFolder
    protected open val ShowInFinder get() = "Show in Finder"
    protected open val ShowInFolder get() = "Show in folder"
    open val Done get() = "Done"

    open val Playlists get() = "Playlists"
    open val NewPlaylist get() = "New playlist"
    open val PlaylistName get() = "Playlist name"
    open val CreatePlaylist get() = "Create"
    open val AddToPlaylist get() = "Add to playlist"
    open val RemoveFromPlaylist get() = "Remove from playlist"
    open val SaveAsPlaylist get() = "Save as playlist"
    open val PlaylistOptions get() = "Playlist options"
    open val Rename get() = "Rename"
    open val RenamePlaylist get() = "Rename playlist"
    open val Save get() = "Save"
    open val Cancel get() = "Cancel"
    open val Close get() = "Close"
    open val DeletePlaylist get() = "Delete playlist"
    open val ImportPlaylist get() = "Import playlist"
    open val ExportPlaylist get() = "Export as M3U8"
    open val Undo get() = "Undo"
    open val Playlist get() = "Playlist"
    open val SmartMix get() = "Smart mix"
    open val AddSongs get() = "Add songs"
    open val FindSongs get() = "Find songs"
    open val EmptyPlaylist get() = "Your playlist is empty"
    open val EmptyPlaylistHint get() = "Drag songs here or choose some from your library."
    open val NoSongsYet get() = "No songs yet"
    open val EmptyMixHint get() = "Play some music to start this mix."
    open val BrowseSongs get() = "Browse songs"
    open val PlaylistGone get() = "This playlist was deleted"
    open val AddFolder get() = "Add folder"
    open val ParentFolders get() = "Parent folders"
    open val EmptyFolder get() = "No music in this folder"
    open val FolderAway get() = "This folder can’t be reached"
    open val FolderAwayHint get() = "Connect its drive and try again. Its songs stay in the library."
    open val Reconnect get() = "Reconnect"
    open val AddAgain get() = "Add again"

    open val RecentlyAdded get() = "Recently added"
    open val RecentlyPlayed get() = "Recently played"
    open val MostPlayed get() = "Most played"
    fun smartList(list: SmartList) = when (list) {
        SmartList.RecentlyAdded -> RecentlyAdded
        SmartList.RecentlyPlayed -> RecentlyPlayed
        SmartList.MostPlayed -> MostPlayed
    }

    open fun addSongs(count: Int) = "Add ${songs(count)}"

    /** "34 min" or "1 hr 3 min". */
    fun length(durationMs: Long): String {
        val minutes = (durationMs / 60_000).toInt()
        return if (minutes >= 60) "${hours(minutes / 60)} ${minutes(minutes % 60)}" else minutes(minutes)
    }

    /** [known] songs were in the playlist before and were left out. */
    fun addedTo(playlist: String, added: Int, known: Int = 0) = if (known == 0) addedTo(playlist) else addedSome(playlist, added, known)
    open fun addedTo(playlist: String) = "Added to $playlist"
    protected open fun addedSome(playlist: String, added: Int, known: Int) =
        "Added ${songs(added)} to $playlist. ${number(known)} ${if (known == 1) "was" else "were"} there already."
    open fun alreadyIn(playlist: String, count: Int) = "${if (count == 1) "This song is" else "These songs are"} in $playlist already"
    open fun removedSongs(count: Int) = "Removed ${songs(count)}"
    open fun deleted(playlist: String) = "Deleted “$playlist”"
    fun imported(playlist: String, added: Int, missing: Int) =
        if (missing == 0) imported(playlist, added) else "${imported(playlist, added)}$SentenceEnd${notFound(missing)}"
    protected open fun imported(playlist: String, added: Int) = "Imported $playlist with ${songs(added)}"
    protected open fun notFound(missing: Int) = "${number(missing)} not found in the library."
    protected open val SentenceEnd get() = ". "
    open fun exported(file: String) = "Saved $file"
    open fun cannotReadPlaylist(file: String) = "Can’t read $file"
    open fun cannotWritePlaylist(file: String) = "Can’t save $file there"
    open fun cannotPlay(title: String) = "“$title” can’t be played"

    open val Search get() = "Search"
    open val SearchOnline get() = "Search online"
    open val LyricsSettings get() = "Lyrics settings"
    open val SearchLyrics get() = "Search lyrics"
    open val SearchLyricsHint get() = "Title and artist"
    open val SearchingLyrics get() = "Searching LRCLIB…"
    open val NoLyricsFound get() = "LRCLIB has no lyrics for these words. Try fewer of them, or another spelling."
    open val LyricsNoAnswer get() = "LRCLIB doesn’t answer. Try again in a while."
    open val TryAgain get() = "Try again"
    open val UseLyrics get() = "Use lyrics"
    open val PlainLyrics get() = "Plain"
    fun lyricsKind(isSynced: Boolean) = if (isSynced) Synced else PlainLyrics
    open fun lyricsResults(count: Int) = "${counted(count, "result", "results")} from LRCLIB"

    open val SleepTimer get() = "Sleep timer"
    open val EndOfSong get() = "End of song"
    open val CustomDuration get() = "Custom duration"
    open val CustomMinutes get() = "Duration in minutes"
    open val MinutesUnit get() = "min"
    open val StartTimer get() = "Start timer"
    open val CancelTimer get() = "Cancel timer"
    open val SleepsAtEndOfSong get() = "Stops after this song"
    open fun hours(count: Int) = "$count hr"
    open fun minutes(count: Int) = "$count min"
    open fun seconds(count: Int) = "$count s"
    fun sleepsIn(minutes: Int, time: String) = sleepsIn(length(minutes * 60_000L), time)
    protected open fun sleepsIn(length: String, time: String) = "$length left, until $time"
    open fun sleepsAt(time: String) = "Stops at $time"

    open val EditMenu get() = "Edit"
    open val Redo get() = "Redo"
    open val Cut get() = "Cut"
    open val Copy get() = "Copy"
    open val Paste get() = "Paste"
    open val SelectAll get() = "Select All"
    open val EnterFullScreen get() = "Enter Full Screen"
    open val LeaveFullScreen get() = "Exit Full Screen"
    open val FileMenu get() = "File"
    open val PlaybackMenu get() = "Playback"
    open val ViewMenu get() = "View"
    open val WindowMenu get() = "Window"
    open val Quit get() = "Quit PixelPlayer"
    open val AboutApp get() = "About PixelPlayer"
    open val OpenSettings get() = "Settings…"
    open val Hide get() = "Hide PixelPlayer"
    open val HideOthers get() = "Hide Others"
    open val ShowAll get() = "Show All"
    open val CloseWindow get() = "Close window"
    open val Minimize get() = "Minimize"
    open val Zoom get() = "Zoom"
    open val Crossfade get() = "Crossfade"
    open val EvenVolume get() = "Even out volume"

    fun crossfade(seconds: Int) = if (seconds == 0) Off else seconds(seconds)
    open val NotLeveled get() = "No"
    open val LeveledBySong get() = "By song"
    open val LeveledByAlbum get() = "By album"
    fun replayGain(mode: ReplayGainMode) = when (mode) {
        ReplayGainMode.Off -> NotLeveled
        ReplayGainMode.Track -> LeveledBySong
        ReplayGainMode.Album -> LeveledByAlbum
    }

    open val MusicFolders get() = "Music folders"
    val ThisDevice get() = if (Host.isMac) ThisMac else ThisComputer
    protected open val ThisMac get() = "This Mac"
    /** Short, because it stands beside the gear in the narrowest sidebar. */
    protected open val ThisComputer get() = "This PC"
    open val AddMusicFolder get() = "Add music folder"
    open val ScanAgain get() = "Look for new songs"
    open val Settings get() = "Settings"
    open val Appearance get() = "Appearance"
    open val FollowSystem get() = "System"
    open val LightTheme get() = "Light"
    open val DarkTheme get() = "Dark"
    open val Theme get() = "Theme"
    open val Language get() = "Language"
    open val AlbumColors get() = "Album colors"
    open val AlbumColorsDetail get() = "Match the playing cover"
    open val Motion get() = "Motion"
    open val FullMotion get() = "Full"
    open val ReducedMotion get() = "Reduced"
    fun motion(choice: MotionChoice) = when (choice) {
        MotionChoice.System -> FollowSystem
        MotionChoice.Full -> FullMotion
        MotionChoice.Reduced -> ReducedMotion
    }
    open val VolumeLeveling get() = "Volume leveling"
    open val Output get() = "Output"
    open val RescanLibrary get() = "Rescan library"
    open val Rescan get() = "Rescan"
    val FolderNotReadable get() = if (Host.isMac) FolderNotReadableOnMac else FolderNotReadableElsewhere
    protected open val FolderNotReadableOnMac get() = "Can’t be read. Connect its drive, or allow access in System Settings under Privacy & Security."
    protected open val FolderNotReadableElsewhere get() = "Can’t be read. Connect its drive, or check the permissions of the folder."
    open val OnlineSearch get() = "Online search"
    open val OnlineSearchDetail get() = "Finds missing lyrics on LRCLIB. This sends the titles and artists of those songs to lrclib.net."
    open val About get() = "About"
    open val ThirdParty get() = "Third-party software"
    open val LicenseDetail get() = "Free software: you may use, study, share and change it"
    val AppCopyright get() = "PixelPlayer\nCopyright © Theo Vilardo and contributors"
    open val DevelopmentVersion get() = "Development version"
    fun version(name: String?) = if (name == null) DevelopmentVersion else released(name)
    protected open fun released(version: String) = "Version $version"
    fun copyright(name: String, holder: String) = "$name\nCopyright © $holder"

    fun repeat(mode: RepeatMode) = when (mode) {
        RepeatMode.Off -> RepeatOff
        RepeatMode.All -> RepeatQueue
        RepeatMode.One -> RepeatSong
    }

    open val ChooseFolder get() = "Choose folder"
    open val ChooseFolderTitle get() = "Choose your music folder"
    open val FirstRunTitle get() = "Choose your\nmusic folder"
    val FirstRunText get() = if (Host.isMac) FirstRunTextOnMac else FirstRunTextElsewhere
    protected open val FirstRunTextOnMac get() = "Add a folder from this Mac.\nYour files stay where they are."
    protected open val FirstRunTextElsewhere get() = "Add a folder from this computer.\nYour files stay where they are."
    open val DropHint get() = "Or drop a folder anywhere in this window"
    open val DropFoldersOnly get() = "Drop a folder rather than individual files."

    open val NothingPlaying get() = "Nothing is playing"
    open val RestoreWindow get() = "Restore window"

    open val LibraryOrder get() = "Library order"
    open val SortAlbums get() = "Sort albums"
    open val GridSize get() = "Change grid size"
    open val NoAlbums get() = "No albums here"
    open val NoArtists get() = "No artists here"
    open val AlbumOptions get() = "Album options"
    open val MatchingFiles get() = "Matching files in Songs"

    open val On get() = "On"
    open val Off get() = "Off"
    open val Preset get() = "Preset"
    open val EqualizerPreset get() = "Equalizer preset"
    open val CustomPreset get() = "Custom"
    open val Reset get() = "Reset"
    open val Preamp get() = "Preamp"
    open val FrequencyUnit get() = "Frequency (Hz)"
    open val FlatPreset get() = "Flat"
    open val BassBoostPreset get() = "Bass boost"
    open val AcousticPreset get() = "Acoustic"
    open val RockPreset get() = "Rock"
    open val VocalPreset get() = "Vocal"

    fun albumFacts(year: Int, songs: Int, durationMs: Long) =
        listOfNotNull(year.takeIf { it > 0 }?.toString(), songs(songs), time(durationMs)).joinToString("\u3000·\u3000")
    fun cannotRead(folder: String) = if (Host.isMac) cannotReadOnMac(folder) else cannotReadElsewhere(folder)
    protected open fun cannotReadOnMac(folder: String) = "PixelPlayer can’t read “$folder”. Choose another folder or allow access in System Settings."
    protected open fun cannotReadElsewhere(folder: String) = "PixelPlayer can’t read “$folder”. Choose another folder or check its permissions."
    open fun files(count: Int) = counted(count, "file", "files")
    /** Enough of [path] to tell two files with the same name apart. */
    fun fileInFolder(path: String) = path.split('/').takeLast(2).joinToString(Host.current.separator.toString())
    open fun band(name: String) = "$name Hz"
    fun gain(decibels: Int) = if (decibels > 0) "+$decibels" else if (decibels < 0) "−${-decibels}" else "0"
    fun decibels(decibels: Int) = "${gain(decibels)}\u00A0$DecibelUnit"
    protected open val DecibelUnit get() = "dB"

    open fun songs(count: Int) = counted(count, "song", "songs")
    open fun folders(count: Int) = counted(count, "folder", "folders")
    open fun albums(count: Int) = counted(count, "album", "albums")
    open fun artists(count: Int) = counted(count, "artist", "artists")
    open fun selected(count: Int) = "${number(count)} selected"
    open val LookingForSongs get() = "Looking for songs"
    fun scanning(done: Int, total: Int) = if (total > 0) reading(done, total) else LookingForSongs
    protected open fun reading(done: Int, total: Int) = "Reading ${number(done)} of ${number(total)}"
    open val RemoveFolder get() = "Remove from library"

    open val MusicSources get() = "Music sources"
    open val LocalFolders get() = "Local folders"
    open val Servers get() = "Servers"
    open val NoServers get() = "No servers"
    open val AddServer get() = "Add server"
    open val AddServerMenu get() = "Add server…"
    open val ServerType get() = "Server type"
    open val ServerAddress get() = "Server address"
    val ServerAddressHint get() = "https://music.example.com"
    open val UserName get() = "Username"
    open val Password get() = "Password"
    open val ShowPassword get() = "Show password"
    open val HidePassword get() = "Hide password"
    open val TestConnection get() = "Test connection"
    open val Testing get() = "Testing…"
    open val Connected get() = "Connected"
    open val EnterLogin get() = "Enter your username and password."
    open val LoadingSongs get() = "Loading songs…"
    open val Downloaded get() = "Downloaded"
    open val RefreshLibrary get() = "Refresh library"
    open val Retry get() = "Retry"
    open val SignIn get() = "Sign in"
    open val SignInAgain get() = "Sign in again"
    open val OpenLibrary get() = "Open library"
    open val WorkOffline get() = "Work offline"
    open val GoOnline get() = "Go online"
    open val EditLogin get() = "Change address or login"
    open val RenameServer get() = "Rename server"
    open val ServerName get() = "Server name"
    open val RemoveServer get() = "Remove server"
    open val Remove get() = "Remove"
    open val Download get() = "Download"
    open val RemoveDownload get() = "Remove download"
    open val RemoveDownloads get() = "Remove downloads"
    open val CancelDownload get() = "Cancel download"
    open val NoDownloads get() = "No downloads yet"
    val DownloadsHint get() = if (Host.isMac) DownloadsHintOnMac else DownloadsHintElsewhere
    protected open val DownloadsHintOnMac get() = "Download in the menu of a song, an album or a playlist keeps it on this Mac."
    protected open val DownloadsHintElsewhere get() = "Download in the menu of a song, an album or a playlist keeps it on this computer."
    open val OfflineNotHere get() = "Offline · This song isn’t downloaded"
    open val ReconnectToDownload get() = "Reconnect to download songs"
    open val LoadingSong get() = "Loading from the server…"

    fun service(kind: ServerKind) = when (kind) {
        ServerKind.Subsonic -> "Navidrome / Subsonic"
        ServerKind.Jellyfin -> "Jellyfin"
    }

    /** What the server calls itself. */
    fun service(server: Server) = when {
        server.kind == ServerKind.Jellyfin -> "Jellyfin"
        server.details.product.isEmpty() -> "Subsonic"
        else -> server.details.product.replaceFirstChar(Char::uppercaseChar)
    }

    open val ServerOffline get() = "Offline"
    open val CertificateRefused get() = "Certificate not trusted"
    open val NoAccess get() = "No access"
    open val ServerError get() = "Server error"
    protected open fun serverError(status: Int) = "Server error $status"
    protected open fun loadingSongs(done: Int, total: Int) = "Loading songs… ${number(done)} of ${number(total)}"

    /** In a word or two: whether songs come from the server now, and if not, why. */
    fun serverState(status: ServerStatus): String {
        val sync = status.sync
        return when {
            status.isOffline -> ServerOffline
            sync != null -> sync.total?.let { loadingSongs(sync.done, it) } ?: LoadingSongs
            else -> when (val problem = status.problem) {
                null -> Connected
                ServerProblem.WrongLogin, ServerProblem.PasswordNotKept -> SignInAgain
                ServerProblem.Untrusted -> CertificateRefused
                ServerProblem.NotAllowed -> NoAccess
                is ServerProblem.Failed -> if (problem.status > 0) serverError(problem.status) else ServerError
                else -> ServerOffline
            }
        }
    }

    open fun moreFor(server: String) = "Manage $server"
    open fun downloading(songs: Int) = "Downloading ${songs(songs)}"
    open fun signInTo(server: String) = "Sign in to $server"
    open fun removeServer(server: String) = "Remove $server?"
    fun removeServerText(downloads: Int) = if (downloads == 0) RemovesSongs else removesDownloads(downloads)
    val RemovesSongs get() = if (Host.isMac) RemovesSongsOnMac else RemovesSongsElsewhere
    protected open val RemovesSongsOnMac get() = "Its songs leave the library of this Mac. Nothing changes on the server."
    protected open val RemovesSongsElsewhere get() = "Its songs leave the library of this computer. Nothing changes on the server."
    private fun removesDownloads(count: Int) = if (Host.isMac) removesDownloadsOnMac(count) else removesDownloadsElsewhere(count)
    protected open fun removesDownloadsOnMac(count: Int) =
        "Its songs leave the library of this Mac, with ${counted(count, "download", "downloads")}. Nothing changes on the server."
    protected open fun removesDownloadsElsewhere(count: Int) =
        "Its songs leave the library of this computer, with ${counted(count, "download", "downloads")}. Nothing changes on the server."

    open val InvalidAddress get() = "Enter a complete address."
    open val LoginInAddress get() = "Leave the username and password out of the address."
    open val DuplicateServer get() = "This account is already connected."
    val DeviceOffline get() = if (Host.isMac) DeviceOfflineOnMac else DeviceOfflineElsewhere
    protected open val DeviceOfflineOnMac get() = "This Mac is offline."
    protected open val DeviceOfflineElsewhere get() = "This computer is offline."
    open val ServerNotFound get() = "Server not found. Check the address."
    open val ServerUnreachable get() = "Server unreachable. Check the address."
    val ServerUntrusted get() = if (Host.isMac) ServerUntrustedOnMac else ServerUntrustedElsewhere
    protected open val ServerUntrustedOnMac get() = "This Mac doesn’t trust the certificate of this server."
    protected open val ServerUntrustedElsewhere get() = "This computer doesn’t trust the certificate of this server."
    open val NotSubsonic get() = "No Navidrome or Subsonic server answers there."
    open val NotJellyfin get() = "No Jellyfin server answers there."
    open val WrongLogin get() = "Sign-in failed. Check your details."
    open val ServerNotAllowed get() = "This account may not use the server."
    open val ServerTooOld get() = "This server is too old. Update it first."
    open val ServerFailed get() = "The server has a problem. Try again later."
    val PasswordNotKept get() = if (Host.isMac) PasswordNotKeptOnMac else PasswordNotKeptElsewhere
    protected open val PasswordNotKeptOnMac get() = "The keychain didn’t take the password. Unlock it and try again."
    protected open val PasswordNotKeptElsewhere get() = "The password store of the system didn’t take the password. Unlock it and try again."
    protected open fun serverSays(message: String) = "The server says: $message"
    protected open fun serverFailed(status: Int) = "The server has a problem ($status). Try again later."

    /** What is wrong and what to do about it. */
    fun problem(problem: ServerProblem) = when (problem) {
        ServerProblem.InvalidAddress -> InvalidAddress
        ServerProblem.LoginInAddress -> LoginInAddress
        ServerProblem.Duplicate -> DuplicateServer
        ServerProblem.Offline -> DeviceOffline
        ServerProblem.NotFound -> ServerNotFound
        ServerProblem.NoAnswer -> ServerUnreachable
        ServerProblem.Untrusted -> ServerUntrusted
        is ServerProblem.NotA -> when (problem.kind) {
            ServerKind.Subsonic -> NotSubsonic
            ServerKind.Jellyfin -> NotJellyfin
        }
        ServerProblem.WrongLogin -> WrongLogin
        ServerProblem.NotAllowed -> ServerNotAllowed
        ServerProblem.TooOld -> ServerTooOld
        is ServerProblem.Failed -> when {
            problem.message.isNotEmpty() -> serverSays(problem.message)
            problem.status > 0 -> serverFailed(problem.status)
            else -> ServerFailed
        }
        ServerProblem.PasswordNotKept -> PasswordNotKept
    }

    open val ChangeAccountTitle get() = "Change to another account?"
    open val ChangeAccount get() = "Change account"

    /** What is deleted when a server gets another account, one sentence in each line. */
    fun changeAccountText(loss: ServerLoss): String = listOfNotNull(
        if (loss.downloads > 0) losesDownloads(loss.downloads, size(loss.bytes)) else null,
        if (loss.favorites > 0) losesFavorites(loss.favorites) else null,
    ).joinToString("\n")
    private fun losesDownloads(count: Int, size: String) = if (Host.isMac) losesDownloadsOnMac(count, size) else losesDownloadsElsewhere(count, size)
    protected open fun losesDownloadsOnMac(count: Int, size: String) =
        "${counted(count, "downloaded song", "downloaded songs")} ($size) will be deleted from this Mac."
    protected open fun losesDownloadsElsewhere(count: Int, size: String) =
        "${counted(count, "downloaded song", "downloaded songs")} ($size) will be deleted from this computer."
    protected open fun losesFavorites(count: Int) =
        "${counted(count, "change", "changes")} to favorites that the server doesn’t have yet will be lost."

    /** As Finder and the file managers of Linux count: 1 MB is a million bytes. */
    private fun size(bytes: Long): String {
        val tenths = (bytes + 50_000_000) / 100_000_000
        return if (tenths >= 10) {
            "${tenths / 10}$decimalSeparator${tenths % 10}\u00A0$GigabyteUnit"
        } else {
            "${maxOf(1, (bytes + 500_000) / 1_000_000)}\u00A0$MegabyteUnit"
        }
    }
    protected open val MegabyteUnit get() = "MB"
    protected open val GigabyteUnit get() = "GB"

    /** A path as people know it. */
    fun folder(path: String): String = Host.current.shown(path)

    open val SortByDateAdded get() = "Sort by date added"
    open val SortByTitle get() = "Sort by title"
    open val SortByArtist get() = "Sort by artist"
    open val SortByAlbum get() = "Sort by album"
    open val SortByYear get() = "Sort by year"
    open val SortByFormat get() = "Sort by format"
    open val SortByFavorites get() = "Sort by favorites"
    open val SortByDuration get() = "Sort by duration"
    fun sortBy(column: SongColumn) = when (column) {
        SongColumn.Added -> SortByDateAdded
        SongColumn.Title -> SortByTitle
        SongColumn.Artist -> SortByArtist
        SongColumn.Album -> SortByAlbum
        SongColumn.Year -> SortByYear
        SongColumn.Format -> SortByFormat
        SongColumn.Favorite -> SortByFavorites
        SongColumn.Duration -> SortByDuration
    }

    open fun output(device: String) = "$AudioOutput: $device"
    fun position(positionMs: Long, durationMs: Long) = position(time(positionMs), time(durationMs))
    protected open fun position(now: String, end: String) = "$now of $end"

    /** Minutes and seconds, with hours once there are some. */
    fun time(ms: Long): String {
        val seconds = ms / 1000
        val minutes = seconds / 60
        val rest = (seconds % 60).toString().padStart(2, '0')
        if (minutes < 60) return "$minutes:$rest"
        return "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}:$rest"
    }

    /** Several artists in one tag, with a comma and a space between them. */
    fun artist(track: Track) = artist(track.artist)
    fun artist(tag: String) = when {
        ';' in tag -> tag.split(';').joinToString(", ") { it.trim() }
        tag == UNKNOWN_ARTIST -> UnknownArtist
        else -> tag
    }
    open val UnknownArtist get() = UNKNOWN_ARTIST

    fun year(year: Int) = if (year > 0) year.toString() else "—"

    /** "FLAC 16/44.1". Empty when the codec is unknown, without the depth when that is. */
    fun quality(format: AudioFormat): String {
        if (format.codec.isEmpty()) return ""
        return buildString {
            append(format.codec.uppercase(Locale.ROOT))
            if (format.sampleRate <= 0) return@buildString
            append(' ')
            if (format.bitDepth > 0) append(format.bitDepth).append('/')
            append(kiloHertz(format.sampleRate))
        }
    }

    /** One or two letters that stand for a name without a picture: the first artist of a tag, or an album. */
    fun initials(name: String): String = name.substringBefore(';').substringBefore(',').split(' ')
        .mapNotNull { word -> word.codePoints().filter(Character::isLetterOrDigit).findFirst().takeIf { it.isPresent }?.asInt }
        .take(2)
        .joinToString("") { Character.toString(Character.toUpperCase(it)) }
        .ifEmpty { name.trim().take(1) }

    /** A shown [path] without as many folders from its middle as it takes to satisfy [fits]. The name of the file stays. */
    fun shortPath(path: String, fits: (String) -> Boolean): String {
        if (fits(path)) return path
        val separator = Host.current.separator
        val parts = path.split(separator)
        val folders = parts.dropLast(1)
        for (kept in folders.size - 1 downTo 1) {
            for (atEnd in kept / 2 downTo 0) {
                val short = (folders.take(kept - atEnd) + "…" + folders.takeLast(atEnd) + parts.last()).joinToString(separator.toString())
                if (fits(short)) return short
            }
        }
        return parts.last()
    }

    fun songTags(track: Track) = listOfNotNull(
        artist(track).ifEmpty { null },
        track.album.ifEmpty { null },
        track.year.takeIf { it > 0 }?.toString(),
    ).joinToString(" · ")

    fun fileFacts(track: Track) = listOfNotNull(
        track.format.codec.uppercase(Locale.ROOT).ifEmpty { null },
        track.format.bitDepth.takeIf { it > 0 }?.let { "$it\u00A0$BitUnit" },
        track.format.sampleRate.takeIf { it > 0 }?.let { "${kiloHertz(it)}\u00A0$KiloHertzUnit" },
        track.format.bitrateKbps.takeIf { it > 0 }?.let { "$it\u00A0$BitrateUnit" },
    ).joinToString(" · ")
    protected open val BitUnit get() = "bit"
    protected open val KiloHertzUnit get() = "kHz"
    protected open val BitrateUnit get() = "kbps"

    private fun kiloHertz(hertz: Int) =
        if (hertz % 1000 == 0) "${hertz / 1000}" else "${hertz / 1000.0}".replace('.', decimalSeparator)

    protected open val decimalSeparator get() = '.'
    protected open val groupSeparator get() = ','

    /** "1,234": a count with its thousands apart. */
    protected open fun number(count: Int): String {
        val digits = count.toString()
        if (digits.length <= 3) return digits
        return buildString {
            digits.forEachIndexed { index, digit ->
                if (index > 0 && (digits.length - index) % 3 == 0) append(groupSeparator)
                append(digit)
            }
        }
    }

    /** For a language in which only 1 is singular. */
    protected fun counted(count: Int, one: String, other: String) = "${number(count)} ${if (count == 1) one else other}"
}
