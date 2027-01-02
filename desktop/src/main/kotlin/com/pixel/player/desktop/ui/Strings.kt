package com.pixel.player.desktop.ui

import com.pixel.player.desktop.library.SmartList
import com.pixel.player.desktop.model.AudioFormat
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.player.RepeatMode
import com.pixel.player.desktop.player.ReplayGainMode
import com.pixel.player.desktop.server.Server
import com.pixel.player.desktop.server.ServerKind
import com.pixel.player.desktop.server.ServerLoss
import com.pixel.player.desktop.server.ServerProblem
import com.pixel.player.desktop.server.ServerStatus
import java.util.Locale

/** Every text that a person reads in this app. English only for now. */
object Strings {
    const val AppName = "PixelPlayer"

    const val Songs = "Songs"
    const val Albums = "Albums"
    const val Artists = "Artists"
    const val Favorites = "Favorites"
    const val Folders = "Folders"
    const val Library = "Library"
    const val SearchResults = "Search results"
    const val SearchLibrary = "Search library"
    const val SearchShortcut = "⌘ K"
    const val ClearSearch = "Clear search"
    const val ToggleSidebar = "Toggle sidebar"
    const val Back = "Back"
    const val Forward = "Forward"
    const val Equalizer = "Equalizer"
    const val MiniPlayer = "Mini player"
    const val SidePanel = "Toggle side panel"
    const val NowPlaying = "Now playing"

    const val Play = "Play"
    const val Pause = "Pause"
    const val PreviousSong = "Previous song"
    const val NextSong = "Next song"
    const val Shuffle = "Shuffle"
    const val PlayAll = "Play all"
    const val Seek = "Seek"
    const val Volume = "Volume"
    const val Mute = "Mute"
    const val Unmute = "Unmute"
    const val RepeatOff = "Repeat is off"
    const val RepeatQueue = "Repeat queue"
    const val RepeatSong = "Repeat song"
    const val AudioOutput = "Audio output"
    const val SystemDefault = "System default"

    const val Number = "#"
    const val Title = "Title"
    const val Artist = "Artist"
    const val Album = "Album"
    const val Year = "Year"
    const val Format = "Format"
    const val Duration = "Duration"
    const val DateAdded = "Date added"
    const val NoSongs = "No songs here"
    const val NoFavorites = "No favorites yet"
    const val FavoritesHint = "Use the heart beside a song"
    fun noMatches(query: String) = "No matches for ‘$query’"
    const val ViewOptions = "View options"
    const val ColumnsWhenSpacePermits = "Columns when space permits"
    const val SongOptions = "Song options"
    const val Playing = "Playing"

    const val Queue = "Queue"
    const val Lyrics = "Lyrics"
    const val ClosePanel = "Close panel"
    const val UpNext = "Up next"
    const val QueueOptions = "Queue options"
    const val ClearUpNext = "Clear up next"
    const val EmptyQueue = "The queue is empty"
    const val NoLyrics = "No lyrics for this song"
    const val Synced = "Synced"
    const val FollowLyrics = "Follow lyrics"
    const val PlayNow = "Play now"
    const val RemoveFromQueue = "Remove from queue"
    const val Reorder = "Drag to move"

    const val PlayNext = "Play next"
    const val AddToQueue = "Add to queue"
    const val GoToAlbum = "Go to album"
    const val GoToArtist = "Go to artist"
    const val AddToFavorites = "Add to favorites"
    const val RemoveFromFavorites = "Remove from favorites"
    const val SongInfo = "Song info"
    const val ShowInFinder = "Show in Finder"
    const val Done = "Done"

    const val Playlists = "Playlists"
    const val NewPlaylist = "New playlist"
    const val PlaylistName = "Playlist name"
    const val CreatePlaylist = "Create"
    const val AddToPlaylist = "Add to playlist"
    const val RemoveFromPlaylist = "Remove from playlist"
    const val SaveAsPlaylist = "Save as playlist"
    const val PlaylistOptions = "Playlist options"
    const val Rename = "Rename"
    const val RenamePlaylist = "Rename playlist"
    const val Save = "Save"
    const val Cancel = "Cancel"
    const val Close = "Close"
    const val DeletePlaylist = "Delete playlist"
    const val ImportPlaylist = "Import playlist"
    const val ExportPlaylist = "Export as M3U8"
    const val Undo = "Undo"
    const val Playlist = "Playlist"
    const val SmartMix = "Smart mix"
    const val AddSongs = "Add songs"
    const val FindSongs = "Find songs"
    const val EmptyPlaylist = "Your playlist is empty"
    const val EmptyPlaylistHint = "Drag songs here or choose some from your library."
    const val NoSongsYet = "No songs yet"
    const val EmptyMixHint = "Play some music to start this mix."
    const val BrowseSongs = "Browse songs"
    const val PlaylistGone = "This playlist was deleted"
    const val AddFolder = "Add folder"
    const val ParentFolders = "Parent folders"
    const val EmptyFolder = "No music in this folder"
    const val FolderAway = "This folder can’t be reached"
    const val FolderAwayHint = "Connect its drive and try again. Its songs stay in the library."
    const val Reconnect = "Reconnect"
    const val AddAgain = "Add again"

    fun smartList(list: SmartList) = when (list) {
        SmartList.RecentlyAdded -> "Recently added"
        SmartList.RecentlyPlayed -> "Recently played"
        SmartList.MostPlayed -> "Most played"
    }

    fun addSongs(count: Int) = "Add ${songs(count)}"

    /** "34 min" or "1 hr 3 min". */
    fun length(durationMs: Long): String {
        val minutes = durationMs / 60_000
        return (if (minutes >= 60) "${minutes / 60} hr " else "") + "${minutes % 60} min"
    }

    /** [known] songs were in the playlist before and were left out. */
    fun addedTo(playlist: String, added: Int, known: Int = 0) =
        if (known == 0) "Added to $playlist" else "Added ${songs(added)} to $playlist. $known ${if (known == 1) "was" else "were"} there already."
    fun alreadyIn(playlist: String, count: Int) = "${if (count == 1) "This song is" else "These songs are"} in $playlist already"
    fun removedSongs(count: Int) = "Removed ${songs(count)}"
    fun deleted(playlist: String) = "Deleted “$playlist”"
    fun imported(playlist: String, added: Int, missing: Int) =
        "Imported $playlist with ${songs(added)}" + if (missing > 0) ". $missing not found in the library." else ""
    fun exported(file: String) = "Saved $file"
    fun cannotReadPlaylist(file: String) = "Can’t read $file"
    fun cannotWritePlaylist(file: String) = "Can’t save $file there"

    const val Search = "Search"
    const val SearchOnline = "Search online"
    const val LyricsSettings = "Lyrics settings"
    const val SearchLyrics = "Search lyrics"
    const val SearchLyricsHint = "Title and artist"
    const val SearchingLyrics = "Searching LRCLIB…"
    const val NoLyricsFound = "LRCLIB has no lyrics for these words. Try fewer of them, or another spelling."
    const val LyricsOffline = "This Mac is offline."
    const val LyricsNoAnswer = "LRCLIB doesn’t answer. Try again in a while."
    const val TryAgain = "Try again"
    const val UseLyrics = "Use lyrics"
    const val PlainLyrics = "Plain"
    fun lyricsKind(isSynced: Boolean) = if (isSynced) Synced else PlainLyrics
    fun lyricsResults(count: Int) = "${counted(count, "result")} from LRCLIB"

    const val SleepTimer = "Sleep timer"
    const val EndOfSong = "End of song"
    const val CustomDuration = "Custom duration"
    const val CustomMinutes = "Duration in minutes"
    const val MinutesUnit = "min"
    const val StartTimer = "Start timer"
    const val CancelTimer = "Cancel timer"
    const val SleepsAtEndOfSong = "Stops after this song"
    fun minutes(count: Int) = "$count min"
    fun sleepsIn(minutes: Int, time: String) = "${length(minutes * 60_000L)} left, until $time"
    fun sleepsAt(time: String) = "Stops at $time"

    const val EditMenu = "Edit"
    const val Redo = "Redo"
    const val Cut = "Cut"
    const val Copy = "Copy"
    const val Paste = "Paste"
    const val SelectAll = "Select All"
    const val EnterFullScreen = "Enter Full Screen"
    const val LeaveFullScreen = "Exit Full Screen"
    const val FileMenu = "File"
    const val PlaybackMenu = "Playback"
    const val ViewMenu = "View"
    const val WindowMenu = "Window"
    const val Quit = "Quit PixelPlayer"
    const val AboutApp = "About PixelPlayer"
    const val OpenSettings = "Settings…"
    const val Hide = "Hide PixelPlayer"
    const val HideOthers = "Hide Others"
    const val ShowAll = "Show All"
    const val CloseWindow = "Close window"
    const val Minimize = "Minimize"
    const val Zoom = "Zoom"
    const val Crossfade = "Crossfade"
    const val EvenVolume = "Even out volume"

    fun crossfade(seconds: Int) = if (seconds == 0) Off else "$seconds s"
    fun replayGain(mode: ReplayGainMode) = when (mode) {
        ReplayGainMode.Off -> "No"
        ReplayGainMode.Track -> "By song"
        ReplayGainMode.Album -> "By album"
    }

    const val MusicFolders = "Music folders"
    const val ThisMac = "This Mac"
    const val AddMusicFolder = "Add music folder"
    const val ScanAgain = "Look for new songs"
    const val Settings = "Settings"
    const val Appearance = "Appearance"
    const val FollowSystem = "System"
    const val LightTheme = "Light"
    const val DarkTheme = "Dark"
    const val Theme = "Theme"
    const val AlbumColors = "Album colors"
    const val AlbumColorsDetail = "Match the playing cover"
    const val Motion = "Motion"
    fun motion(choice: MotionChoice) = when (choice) {
        MotionChoice.System -> FollowSystem
        MotionChoice.Full -> "Full"
        MotionChoice.Reduced -> "Reduced"
    }
    const val VolumeLeveling = "Volume leveling"
    const val Output = "Output"
    const val RescanLibrary = "Rescan library"
    const val Rescan = "Rescan"
    const val FolderNotReadable = "Can’t be read. Connect its drive, or allow access in System Settings under Privacy & Security."
    const val OnlineSearch = "Online search"
    const val OnlineSearchDetail = "Finds missing lyrics on LRCLIB. This sends the titles and artists of those songs to lrclib.net."
    const val About = "About"
    const val ThirdParty = "Third-party software"
    const val LicenseDetail = "Free software: you may use, study, share and change it"
    const val AppCopyright = "PixelPlayer\nCopyright © Theo Vilardo and contributors"
    fun version(name: String?) = if (name == null) "Development version" else "Version $name"
    fun copyright(name: String, holder: String) = "$name\nCopyright © $holder"

    fun repeat(mode: RepeatMode) = when (mode) {
        RepeatMode.Off -> RepeatOff
        RepeatMode.All -> RepeatQueue
        RepeatMode.One -> RepeatSong
    }

    const val ChooseFolder = "Choose folder"
    const val ChooseFolderTitle = "Choose your music folder"
    const val FirstRunTitle = "Choose your\nmusic folder"
    const val FirstRunText = "Add a folder from this Mac.\nYour files stay where they are."
    const val DropHint = "Or drop a folder anywhere in this window"
    const val DropFoldersOnly = "Drop a folder rather than individual files."

    const val NothingPlaying = "Nothing is playing"
    const val RestoreWindow = "Restore window"

    const val LibraryOrder = "Library order"
    const val SortAlbums = "Sort albums"
    const val GridSize = "Change grid size"
    const val NoAlbums = "No albums here"
    const val NoArtists = "No artists here"
    const val AlbumOptions = "Album options"
    const val MatchingFiles = "Matching files in Songs"

    const val On = "On"
    const val Off = "Off"
    const val Preset = "Preset"
    const val EqualizerPreset = "Equalizer preset"
    const val CustomPreset = "Custom"
    const val Reset = "Reset"
    const val Preamp = "Preamp"
    const val FrequencyUnit = "Frequency (Hz)"

    fun albumFacts(year: Int, songs: Int, durationMs: Long) =
        listOfNotNull(year.takeIf { it > 0 }?.toString(), songs(songs), time(durationMs)).joinToString("\u3000·\u3000")
    fun cannotRead(folder: String) = "PixelPlayer can't read “$folder”. Choose another folder or allow access in System Settings."
    fun files(count: Int) = counted(count, "file")
    /** Enough of [path] to tell two files with the same name apart. */
    fun fileInFolder(path: String) = path.split('/').takeLast(2).joinToString("/")
    fun band(name: String) = "$name Hz"
    fun gain(decibels: Int) = if (decibels > 0) "+$decibels" else if (decibels < 0) "−${-decibels}" else "0"
    fun decibels(decibels: Int) = "${gain(decibels)} dB"

    fun songs(count: Int) = counted(count, "song")
    fun folders(count: Int) = counted(count, "folder")
    fun albums(count: Int) = counted(count, "album")
    fun artists(count: Int) = counted(count, "artist")
    fun selected(count: Int) = "$count selected"
    fun scanning(done: Int, total: Int) = if (total > 0) "Reading $done of $total" else "Looking for songs"
    const val RemoveFolder = "Remove from library"

    const val MusicSources = "Music sources"
    const val LocalFolders = "Local folders"
    const val Servers = "Servers"
    const val NoServers = "No servers"
    const val AddServer = "Add server"
    const val AddServerMenu = "Add server…"
    const val ServerType = "Server type"
    const val ServerAddress = "Server address"
    const val ServerAddressHint = "https://music.example.com"
    const val UserName = "Username"
    const val Password = "Password"
    const val ShowPassword = "Show password"
    const val HidePassword = "Hide password"
    const val TestConnection = "Test connection"
    const val Testing = "Testing…"
    const val Connected = "Connected"
    const val EnterLogin = "Enter your username and password."
    const val LoadingSongs = "Loading songs…"
    const val Downloaded = "Downloaded"
    const val RefreshLibrary = "Refresh library"
    const val Retry = "Retry"
    const val SignIn = "Sign in"
    const val SignInAgain = "Sign in again"
    const val OpenLibrary = "Open library"
    const val WorkOffline = "Work offline"
    const val GoOnline = "Go online"
    const val EditLogin = "Change address or login"
    const val RenameServer = "Rename server"
    const val ServerName = "Server name"
    const val RemoveServer = "Remove server"
    const val Remove = "Remove"
    const val Download = "Download"
    const val RemoveDownload = "Remove download"
    const val RemoveDownloads = "Remove downloads"
    const val CancelDownload = "Cancel download"
    const val NoDownloads = "No downloads yet"
    const val DownloadsHint = "Download in the menu of a song, an album or a playlist keeps it on this Mac."
    const val OfflineNotHere = "Offline · This song isn’t downloaded"
    const val ReconnectToDownload = "Reconnect to download songs"
    const val LoadingSong = "Loading from the server…"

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

    /** In a word or two: whether songs come from the server now, and if not, why. */
    fun serverState(status: ServerStatus): String {
        val sync = status.sync
        return when {
            status.isOffline -> "Offline"
            sync != null -> if (sync.total != null) "Loading songs… ${sync.done} of ${sync.total}" else LoadingSongs
            else -> when (val problem = status.problem) {
                null -> Connected
                ServerProblem.WrongLogin, ServerProblem.KeychainRefused -> SignInAgain
                ServerProblem.Untrusted -> "Certificate not trusted"
                ServerProblem.NotAllowed -> "No access"
                is ServerProblem.Failed -> if (problem.status > 0) "Server error ${problem.status}" else "Server error"
                else -> "Offline"
            }
        }
    }

    fun moreFor(server: String) = "Manage $server"
    fun downloading(songs: Int) = "Downloading ${songs(songs)}"
    fun signInTo(server: String) = "Sign in to $server"
    fun removeServer(server: String) = "Remove $server?"
    fun removeServerText(downloads: Int) = if (downloads == 0) {
        "Its songs leave the library of this Mac. Nothing changes on the server."
    } else {
        "Its songs leave the library of this Mac, with ${counted(downloads, "download")}. Nothing changes on the server."
    }

    /** What is wrong and what to do about it. */
    fun problem(problem: ServerProblem) = when (problem) {
        ServerProblem.InvalidAddress -> "Enter a complete address."
        ServerProblem.LoginInAddress -> "Leave the username and password out of the address."
        ServerProblem.Duplicate -> "This account is already connected."
        ServerProblem.Offline -> "This Mac is offline."
        ServerProblem.NotFound -> "Server not found. Check the address."
        ServerProblem.NoAnswer -> "Server unreachable. Check the address."
        ServerProblem.Untrusted -> "This Mac doesn’t trust the certificate of this server."
        is ServerProblem.NotA -> when (problem.kind) {
            ServerKind.Subsonic -> "No Navidrome or Subsonic server answers there."
            ServerKind.Jellyfin -> "No Jellyfin server answers there."
        }
        ServerProblem.WrongLogin -> "Sign-in failed. Check your details."
        ServerProblem.NotAllowed -> "This account may not use the server."
        ServerProblem.TooOld -> "This server is too old. Update it first."
        is ServerProblem.Failed -> when {
            problem.message.isNotEmpty() -> "The server says: ${problem.message}"
            problem.status > 0 -> "The server has a problem (${problem.status}). Try again later."
            else -> "The server has a problem. Try again later."
        }
        ServerProblem.KeychainRefused -> "The keychain didn’t take the password. Unlock it and try again."
    }

    const val ChangeAccountTitle = "Change to another account?"
    const val ChangeAccount = "Change account"

    /** What is deleted when a server gets another account. At least one of the two is there. */
    fun changeAccountText(loss: ServerLoss): String {
        val downloads = "${counted(loss.downloads, "downloaded song")} (${size(loss.bytes)})"
        val favorites = counted(loss.favorites, "change") + " to favorites that the server doesn’t have yet"
        return when {
            loss.favorites == 0 -> "This deletes $downloads from this Mac."
            loss.downloads == 0 -> "This deletes $favorites."
            else -> "This deletes $downloads from this Mac, and $favorites."
        }
    }

    /** As Finder counts: 1 MB is a million bytes. */
    private fun size(bytes: Long): String = when {
        bytes >= 1_000_000_000 -> String.format(Locale.US, "%.1f\u00A0GB", bytes / 1e9)
        else -> "${maxOf(1, (bytes + 500_000) / 1_000_000)}\u00A0MB"
    }

    /** A path as people know it, with ~ for the home folder. */
    fun folder(path: String): String {
        val home = System.getProperty("user.home")
        return if (home.isNotEmpty() && path.startsWith("$home/")) "~" + path.removePrefix(home) else path
    }
    fun sortBy(column: String) = "Sort by ${column.lowercase(Locale.ROOT)}"
    fun output(device: String) = "$AudioOutput: $device"
    fun position(positionMs: Long, durationMs: Long) = "${time(positionMs)} of ${time(durationMs)}"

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
    fun artist(tag: String) = if (';' in tag) tag.split(';').joinToString(", ") { it.trim() } else tag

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

    /** [path] without as many folders from its middle as it takes to satisfy [fits]. The name of the file stays. */
    fun shortPath(path: String, fits: (String) -> Boolean): String {
        if (fits(path)) return path
        val parts = path.split('/')
        val folders = parts.dropLast(1)
        for (kept in folders.size - 1 downTo 1) {
            for (atEnd in kept / 2 downTo 0) {
                val short = (folders.take(kept - atEnd) + "…" + folders.takeLast(atEnd) + parts.last()).joinToString("/")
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
        track.format.bitDepth.takeIf { it > 0 }?.let { "$it\u00A0bit" },
        track.format.sampleRate.takeIf { it > 0 }?.let { "${kiloHertz(it)}\u00A0kHz" },
        track.format.bitrateKbps.takeIf { it > 0 }?.let { "$it\u00A0kbps" },
    ).joinToString(" · ")

    private fun kiloHertz(hertz: Int) = if (hertz % 1000 == 0) "${hertz / 1000}" else "${hertz / 1000.0}"
    private fun counted(count: Int, noun: String) = if (count == 1) "1 $noun" else "$count ${noun}s"
}
