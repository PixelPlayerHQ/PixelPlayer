# Changelog

This changelog follows the PixelPlayerOSS codebase into PixelPlayer.

## [Unreleased]

### Before you update
- **Updating from 1.0.0-alpha.26 or alpha.28:** the library database changed, and this version can't open the old one. Before you update, export a backup in Settings › Backup & Restore. After the update, clear PixelPlayer's app data in Android's settings and import the backup. Without a backup, clearing the data removes your likes, playlists and listening history. If you already updated and the app won't open, clearing its data is the only way to use this version.
- **This can happen again until the stable 1.0.0 is out.** The database still changes between alphas, and alphas don't convert the old one. Export a backup before every alpha update, and check the release notes for a data reset. From 1.0.0 on, updates keep your library.

### Added
- **YouTube Music (beta):** find any song on YouTube Music in Search and stream it in PixelPlayer's own player, without an account. A song you already have on the device plays from your file instead. Like, save or download songs, or add them to playlists, and start stations around the artists you listen to. Sign in if you want your YouTube Music playlists, likes, albums and recommendations as well: PixelPlayer only reads them, and never changes anything on YouTube. And when you have only a part of an album, "Complete album" in its menu saves or downloads the songs that are missing, right into that album. It's off until you turn it on: tap the cloud on Home, then YouTube Music.
- Albums ripped as one audio image plus a `.cue` sheet play as separate tracks when you link the folder holding the sheets (Settings › Music Management › CUE sheets). Each track has its own waveform, loudness and lyrics.
- Songs with embedded chapters show the current chapter and a list of all chapters. Next and Previous move between chapters, also from the notification, a headset and widgets. Turn this off with "Skip by chapter" in Settings › Behavior.
- Hide single songs, such as voice recordings, from the library. Bring them back in Settings › Music Management › Hidden songs.
- "Play last" adds songs to the end of the queue.
- Choose which actions the ⋯ menu of a song shows, and in which order (Settings › Behavior › Song menu).
- Put playlists and liked songs in your own order with the "Custom order" sort option. Liked songs also play in that order.
- Choose how album cards look in the Library grid: with a fade, with the full cover, or as the cover only.
- Use your own image with a transparent background as the icon of a playlist cover.
- Download all server songs of an artist, and pause, resume, retry or cancel the download queue. A "Downloaded" filter shows only downloaded songs in the library.
- Save downloads to an SD card or USB storage, and move existing downloads there.
- When no lyrics are found for the artist, PixelPlayer also searches for the song's composer. The manual search can fill in the composer with one tap.
- Synced lyrics show extra space between paragraphs where the singing pauses.
- Swipe a song in the search results to add it to the queue, as in other lists.
- "Add to playlist" can be a player button, and is in the player's ⋯ menu until you add it.
- Compact grid for playlists: smaller cards, three or four in a row. The "Add to playlist" sheet remembers whether you use the list or the grid.
- "Keep screen on with lyrics" (Settings › Lyrics) keeps the screen on whenever lyrics are open.
- The play button can have the same color as Previous and Next (Settings › Appearance › Now Playing).
- Tap the total time in the player to see the remaining time instead. Tap again to switch back.
- Album titles can all use the same font instead of varying in width and slant.
- Tap the cover in the tag editor to see it full screen, zoom in and save it.
- The fade on play and the fade on pause each have their own length, or can be turned off (Settings › Playback).
- Artists whose names differ only in Arabic vowel signs (harakat) are one artist.
- A full-screen visualizer with six styles moves with the music in the colors of the cover. Open it from Settings › Appearance or the player's ⋯ menu, or make it a player button. It needs no microphone permission.
- New Expressive navigation bar: a low floating bar that shrinks to a small pill beside the mini player as you scroll down, or stays that way if you prefer.
- The navigation bar can blur the page behind it (Android 12 or newer).
- Choose the font, weight and an outline effect for lyrics, separately for the current line and the others, and make the current line larger. Settings › Lyrics shows a live preview.
- Theme presets: choose from eight new color themes or pick your own color. They work in light and dark mode.
- Choose the font of large titles: rounded, wide, condensed, slanted, light, geometric or serif.
- Choose which sections Home shows and drag them into the order you like.
- Choose "Pin to Home" from a song, album or playlist menu. Long-press a pin on Home to remove it. Move or hide the Pinned section in Settings › Appearance › Home sections. Pins stay on this device.
- New Expressive player layout: the cover fills the top of the screen and fades into the player, with a large title and bigger controls. It can also show a square cover.
- Long songs such as audiobooks, podcasts and mixes can continue where you left them, automatically or after asking.
- 5.1 and 7.1 songs can play louder in stereo, with a soft limiter that keeps peaks from clipping.
- Blur settings can blur the app behind bottom sheets (Android 12 or newer).
- Songs marked as explicit show an "E" next to the artist in lists, the queue, the player and song info. The mark comes from the file's tags (`ITUNESADVISORY`, or the rating of M4A files) or from a Navidrome / OpenSubsonic server.
- Album and artist pages show track numbers in front of the song titles.
- Smart Mix understands moods, decades, exclusions and "similar to" requests in all 16 app languages, lengths such as "30 songs" or "two hours of rock", and "recently played" or "never played".
- ReplayGain works for Navidrome / Subsonic and Jellyfin songs: for downloads, and for streams when the server reports a gain.
- Lyrics can be saved word by word, so the `.lrc` file keeps its word timing. Lyrics of server songs and of files opened from other apps can be saved to a place you choose.
- `.lrc` files in older encodings such as GBK, Big5, Shift_JIS, EUC-KR and Windows Cyrillic are read.
- Tap the empty search field to see your recent searches. Remove one or clear them all.
- Automatic M3U sync lists the playlists it couldn't bring together, says why, and lets you choose which version to keep. Importing or exporting an M3U file tells you the result, including how many songs were left out.
- Jellyfin: when the server no longer accepts your sign-in, the Jellyfin page and Accounts offer "Sign in again". Your likes, lyrics and unsent playlist changes are kept.
- Downloads pause with a message when storage runs low and continue once there is room.
- Editing the tags of many songs shows how far it is, and goes on when you close the app.
- "Remove from queue" in the menu of a queued song. Radio stations can be shared and marked as favorites from the song menu.
- Songs saved directly in the root of the internal storage or an SD card appear in the Folders tab.
- Pressing a wired headset's button three times goes to the previous song.
- When Android keeps an automation app or a Bluetooth connection from starting music in the background, a "Tap to play" notification starts it.
- The sleep timer tile and automation command work before anything plays: the timer starts with the music, if that starts within 30 minutes.
- The seek bar can be reached with a keyboard and moved with the left and right keys.
- A backslash before a separator keeps it in the artist's name (`Hall\, Oates`).
- "Blurred cover background" (Settings › Appearance › Now Playing, off by default) shows the song's cover, blurred, behind the full player. Its brightness follows the player's theme, so text stays readable on any cover.
- Android Auto: browse Recently played, Liked Songs, playlists, albums, artists and songs (including Navidrome/Subsonic and Jellyfin), search, and "play …" voice requests, also for a genre ("play jazz"). Long lists end with "Show more". Only Android Auto, car media hosts and system controls can browse the library; other apps keep standard playback controls. See the README for setup on GrapheneOS and other devices where PixelPlayer isn't installed from Google Play.
- The system media resume card and a headset Play button pick up your last queue after the app was closed.
- Playlists can have their own equalizer preset: open the playlist's options and choose "Equalizer preset". It plays while the playlist does, and your own equalizer comes back afterwards. The equalizer screen shows when a playlist preset is active and can switch back to your settings.
- Monthly recaps alongside yearly ones, with a Recaps page that lists every recap. The recap story can hide slides, stop auto-advancing and take its colors from your top song's cover, and you can play or save a mix made from a year's or month's listening.
- New collage styles for Your Mix: 10 shape styles that never overlap, alongside the original Classic layout. Pick how much the collage moves (Still, Gentle, Lively) and the room between shapes (Snug, Balanced, Airy) with a live preview. Motion stops when system animations are off. Retired patterns switch to the closest new style.
- Shuffle mode (Settings › Playback): shuffle the current queue or your whole library after the playing song.
- "This song only" in the playback speed sheet keeps a speed for one song while other songs play at your usual speed.
- Optional continuous playback from search: playing a search result can queue the rest of your library after the matching songs.
- Now Playing, Blur and navigation bar style settings pages. Blur settings turn all blur off at once, blur the app behind the player as it opens, and optionally blur the screen behind while navigating. The navigation bar page has a live, real-size preview and applies changes when you tap Apply.
- A What's New panel opens from the newspaper button on Home and once after an upgrade, with the installed version's release notes and the full changelog.
- A Smart Mix card on Home opens the mix composer.
- Song info can clean up a song's title, artist and album (extra spaces, all-caps or all-lowercase names); you review the changes in the editor before saving.
- Album and artist pages use a side-by-side layout on tablets and unfolded foldables in landscape, and a centred column in portrait. The Shuffle and Play buttons no longer stretch across tablet screens.
- Search inside a playlist: a search button by the mini player filters songs by title, artist or album. Turn it off from the playlist options.
- When a song's embedded lyrics can't be read, PixelPlayer asks once whether to look online or stay offline and remembers the answer (Lyrics settings › "When embedded lyrics can't be read"). Lyrics settings show a live preview of the font size.
- The equalizer is one curve with all ten bands: drag a handle to change it, double-tap a band to reset it, or open "All bands" for full-size sliders. Undo, hold Compare to hear the music without effects, and pick presets from the row below; saved presets you pin appear there too. Screen readers and keyboards can change every band. Virtualizer and Loudness moved to Advanced audio, and the media volume slider is gone. Changes are heard sooner while an equalizer screen is open.
- Settings search remembers your last six searches and suggests settings before you type.
- "Circular queue playback": when the queue ends, or you press Next on the last song, playback continues from the first song, with crossfade if it's on.
- Predictive back follows your finger: the screen shrinks toward the edge you swipe from while the screen behind zooms in under a tint. With system animations off, screens fade in place.
- Navidrome / Subsonic works with any Subsonic-compatible server (Navidrome, gonic, LMS, Nextcloud Music, Airsonic, Subsonic). Sign-in checks the server first, picks token, password or API-key sign-in to match it, and the account screen shows the server type and version.
- Liked songs sync both ways with server stars. When you add a server (or first open this version), choose how to combine likes: merge both, use server stars, keep app likes, or don't sync. Options that would remove likes or stars ask you to confirm the exact number first. Likes made offline are sent later. Turn sync off on the Navidrome / Subsonic account screen.
- Lyrics for Navidrome / Subsonic and Jellyfin songs come from your server, including synced lines and word timing when the server has them, and count as embedded lyrics for "Embedded First".
- Streaming quality for Navidrome / Subsonic: choose Original or Opus/MP3/AAC at 64–320 kbps separately for Wi-Fi, mobile data and offline downloads. Seeking works in transcoded songs on servers that support it.
- Keep playing (Settings › Playback, off by default) adds similar songs when the queue is about to end. Navidrome / Subsonic songs use your server's similar, top and random songs; local and Jellyfin songs use the offline Smart Mix engine. Added songs are labelled in the queue, and "Clear Keep playing songs" removes them. "Start radio" in song options plays a song and keeps adding similar songs after it.
- Navidrome / Subsonic playlists: creating, renaming, adding, removing, reordering and deleting songs updates the server, also when you were offline. Read-only server playlists (smart playlists and other users' playlists) can't be edited.
- "Save play queue to server" (off by default) and "Continue from server" in the queue menu and on the Navidrome / Subsonic account screen.
- Play/pause fade duration setting in Playback settings (0–2000 ms; Disabled for an instant cut).
- An Equalizer shortcut in the full player, next to audio output, bookmark and queue.
- "Play all" in folder view plays the folder and all its subfolders, and folder songs can be sorted by track number.
- "Tap a song" setting (Behavior › Song lists): tapping a song while another one plays can play it now, play it next, add it to the queue, or ask each time.
- "Exclude from Mix" for songs (song info) and albums (album menu): excluded music is left out of Daily Mix, Your Mix, Smart Mix, Keep playing, Start radio and recap mixes. Your Mix's shuffle button now shuffles the mix shown on Home.
- Bluetooth auto play (Playback › Headphones, off by default): music starts when a Bluetooth audio device connects, resuming the last queue, shuffling the library, or playing a chosen playlist. A "Play music" Quick Settings tile plays without opening the app.
- Export a song's original cover art from the metadata editor, and pick any colour for a playlist cover (hue, saturation, brightness or hex).
- Tap the app icon in About to preview and export a Material 3 themed icon as a PNG.
- Jellyfin playlists sync both ways: creating, renaming, adding, removing, reordering and deleting songs reach your server, and offline edits are sent once you're back online.
- Internet radio from Radio Browser: browse popular, trending and local stations, search, filter by genre, keep favourites and recents, and see the live song title from the stream. Live stations show a LIVE badge instead of a seek bar.
- Headphone correction with about 8,800 AutoEq profiles (search by model), parametric EQ with up to 16 peaking/shelf filters and a preamp, crossfeed (Light / Medium / Strong) and a night mode compressor, in the new Advanced audio screen.
- Skip silence, A-B repeat (from the playback speed sheet or by long-pressing the seek bar times), loudness analysis for songs without ReplayGain tags (EBU R128, in the background while charging or on demand), and rhythm haptics on supported Android 12+ phones.
- Seek bar styles: Wavy, Waveform (bars that follow the song's loudness, for local and downloaded songs) and Flat.
- The play button changes shape with playback in the full and mini player (pill, rounded square or cookie, with an optional slow spin). The full player shows where the music is playing from (tap to open it), the current audio output, and an audio quality chip ("FLAC 24/96") that opens codec, bitrate, sample rate, bit depth, channels and file path. Shuffle, repeat, favourite, lyrics and queue are one connected toolbar, with the sleep timer and equalizer in its ⋯ menu; choose which buttons show and their order in "Player buttons" on the Now Playing settings page. Double-tap the sides of the artwork to seek 10 seconds. "Mini player progress": ring, fill, line or off.
- Album, artist, playlist and genre pages have a "Play ▾" split button with Play next, Add to queue, Start radio and Add to playlist. Home shows "Jump back in" and a "Continue listening" card, the Playlists tab has a + menu (New playlist, Smart mix, Import M3U, Export all), the library shows a scan status chip, and the playing song shows animated bars in lists.
- Share lyrics as an image (pick up to 6 lines), share a song card from song options, and share a listening receipt from Stats, in six card styles as a story, portrait or square.
- A Lyrics home-screen widget with the current and next synced line, and a "Now playing" pill widget in 2×1 and 4×1 sizes.
- Sleep timer presets start with one tap; a countdown ring can pause, add 5 minutes or cancel; the countdown appears as a Live Update on Android 16 and has a Quick Settings tile.
- Alternate app icons (Monochrome, Midnight, AMOLED, Retro, Vinyl, Sticker) in Settings › Appearance › App icon, all with themed icon support.
- Automation apps (Tasker, Automate, MacroDroid) can control playback, play playlists, albums, artists or a Smart Mix, shuffle the library and set a sleep timer after you allow them in Playback settings. See docs/automation.md.
- Shuffle rules: favour liked songs and spread out artists so the same artist doesn't play twice in a row.
- "Why this song?" explains Smart Mix picks, Keep playing additions and Daily Mix songs.
- Import playlists from Exportify CSV, M3U/M3U8 or pasted "Artist - Title" lists, then check and fix the matches before saving.
- First-run setup and the About logo use expressive shapes that morph between steps and when pressed.
- Navidrome / Subsonic and Jellyfin: servers outside your local network can be reached over `http://` too. Addresses typed without `http://` still use `https://`.
- Navidrome / Subsonic: connect several servers or users at once. Each syncs, plays, scrobbles and keeps its likes, playlists and play queue on its own; the dashboard lists your servers with their sync status, and you can rename, switch off or remove one without touching the others. Song info shows which server a streamed song comes from.
- Synced lyrics can be shown on the player, below the album art. Turn on "Lyrics on the player" in Settings › Playback › Lyrics. Tap the lyrics to open them in full.

### Changed
- "Add to queue" now plays a song after the ones you queued before and ahead of the rest of the playlist or album. Use "Play last" to add it at the end, as before.
- Search shows the best match first: an artist's name brings up the artist, an album's name the album.
- Settings are more compact: titles, descriptions and icons are smaller, so more settings fit on the screen. Each settings category has its own icon color.
- Genres in Search and in the Library are closer together, artist pictures are round, and the Library tabs are in capitals.
- Shuffle, Play and the menu on album, artist, genre and playlist pages form one group of buttons. The menu opens from the "+".
- The "Your Mix" title on Home is larger in languages where it is long, and the button at the top shows the app's logo and name.
- Music no longer starts by itself when you open the app after it was updated, force-stopped or crashed while playing. The queue comes back paused.
- Cars, watches and Bluetooth devices no longer show the full queue. The playing song and previous/next work as before.
- The app no longer requests the Wi-Fi state, Bluetooth scan and (up to Android 11) location permissions. It can be used without the notification permission, and that setup step has "Skip for now".
- Play counts in Stats, on Home, in recaps and on share cards are higher than before for songs and albums played without a pause, because every repeat counts as its own play. Listening time is unchanged. Daily averages count every day of the period so far.
- Listening history is no longer deleted after two years, so All time and older recaps stay complete.
- A song tapped in a large library starts right away and the rest of the queue follows a moment later. After a restart, long queues are restored in steps.
- Shuffle in the Songs and Liked tabs only plays songs that match the library's filter, including "Cloud only". Queues started from a car, by voice, by automation or by auto play follow the app's shuffle setting.
- Pausing during a crossfade stays on the new song instead of going back to the end of the previous one. A crossfade covers at most a third of the shorter song, so short songs are heard on their own.
- 5.1 and 7.1 songs play quieter and no longer distort in loud parts.
- Crossfade and A-B repeat turn off battery-saving audio offload while they are in use. A flat equalizer no longer does.
- Embedded First looks at a song's own lyrics, then the `.lrc` file next to it, and only then online. Changing the lyrics source priority applies to the playing song right away.
- Saving lyrics asks before it replaces an existing `.lrc` file.
- Translations, romanization and lines that are not sung yet are easier to read in the lyrics. In right-to-left languages, lyrics are aligned right until you choose a side.
- The tag editor shows what the file itself contains and saves only the fields you change. It works on a copy first, so an edit needs free space for one copy of the song.
- Song menus show only the actions that work for that song. Bulk edit and Quick Fill leave out server songs and say how many. "Delete all" deletes the files on this device and leaves server songs in the library.
- The first library scan fills the library as it goes, continues after an interruption, and shows a notification for large libraries.
- On Android 13 and later, the app language is the one in the system settings: change it in either place.
- On Android 11, and wherever dynamic colors are missing, the app has new light and dark color schemes with readable buttons, chips and icons.
- "Use Smooth Corners" applies to cards, buttons, covers and dialogs in the whole app, not only to the player and the navigation bar. With it off, which is the default, corners are circular everywhere.
- On unfolded foldables and tablets held sideways, the player shows a large cover with the controls beside it, and song lists stay in a centered column.
- An open queue follows the playing song only while that song is in view, and otherwise stays where you scrolled it. Its header counts only the songs still to come.
- The playlist page shows how many of its songs are unavailable and can remove them. Unticking a song in "Add songs" removes it from the playlist.
- With automatic M3U sync on, deleting a playlist renames its file to `.bak`. When you delete a synced file instead, PixelPlayer asks before writing it again.
- Removing a Navidrome / Subsonic server also deletes the songs downloaded from it, and playlists of a switched-off server are hidden until you turn it back on. Disconnecting Jellyfin or all Navidrome / Subsonic servers asks first and says what is deleted from the phone.
- Jellyfin syncs keep running when you leave the screen, continue where they stopped and show a progress notification. Selecting every library of a Jellyfin or Navidrome / Subsonic server also covers libraries added to it later.
- Interrupted downloads continue where they stopped when the server supports it. Exported downloads are named "Artist - Title", and exporting again replaces the same file.
- Backups can hold much larger sections, and a backup that couldn't be restored now fails while saving instead of later. New backups appear under recent backups.
- Daily Mix and Your Mix stay varied in libraries without genre tags or with only a few genres, instead of filling up with your most played artist.
- Missing artist pictures from Deezer are looked up for the artists you see in the Artists tab, not for the whole library.
- Library, the queue, playlists and genres scroll with less work, and the Albums and Artists tabs load faster in large libraries.
- Widgets adapt better to their size: in low, narrow and landscape cells the title, cover and buttons stay visible.
- New default artist separators are `;`, `,` and `&`; word separators drop "with" and "prod" and add "x". Unchanged old defaults are upgraded and custom lists are kept. "Group by album artist" is on unless you turned it off.
- Opening a screen is quicker and going back settles more smoothly.
- The player opens and closes more smoothly and follows the speed and direction of your finger when you let go.
- Home and the player keep the processor less busy while you aren't touching the screen: scrolling titles, the collage, the wavy seek bar, the playing bars and other decorative motion run at 60 fps instead of the display's full rate, and stop while the open player or the lyrics cover them.
- The app starts faster, and on Android 15 or later so does its first start after installing it.
- Adding a song, excluding a folder or editing a server playlist no longer rescans or reloads the whole library.
- PixelPlayer continues as one free, open-source Android app (`com.pixel.player`). Install it alongside PixelPlayerOSS, export a `.pxpl` backup and restore it before removing the old app.
- Both Stable and Alpha now come from PixelPlayer on GitHub. Automatic update checks are opt-in. A channel switch waits for a newer compatible build and never requires uninstalling a signed release.
- On the first launch after an upgrade, PixelPlayer shows the installed version and a link to its release notes.
- Navidrome / Subsonic sync is much faster: it skips the library when the server reports no changes, reads the whole library in a few large requests where the server supports it, and only re-downloads playlists that changed. Long syncs show a progress notification.
- Picking an equalizer preset that changes the sound turns the equalizer on; a flat curve shows a hint that the sound is unchanged.
- Library sync progress floats over the top of the list instead of pushing the titles down.
- Artist pages list every song the artist appears on, as track artist, featured artist or album artist, with "Group by album artist" on or off.
- Backups restored on another device or after a reinstall put likes, lyrics, play counts and listening history on the right songs by matching title, artist and album. What the library doesn't have yet is added once a scan finds the songs, and a backup made before that takes it along. Restoring never removes Navidrome or Jellyfin likes.
- Navidrome and Jellyfin libraries split artists with your artist separator settings, keep names like AC/DC whole, and use the server's own artist lists; changing the settings rebuilds the server library.
- Downloading a whole cloud library downloads a few tracks at a time from a queue instead of starting hundreds at once.
- Navidrome / Subsonic songs get collision-free ids, so large libraries no longer mix up songs.
- Listening stats no longer rank "Unknown Artist", "Unknown Album" or "Unknown Genre"; their plays still count in the totals.
- The Playlists tab creates and imports playlists from its + menu; settings screens are width-limited on wide screens; the output chip reads "This tablet" or "This device" off phones.

### Fixed
- Home opens at the top even when you move "Your Mix" down or hide it and the sections above it take longer to load.
- "Skip silence" no longer makes songs stutter. It cut the short gaps between beats and quiet passages; now it only shortens silence that lasts longer than a second.
- Songs converted to another format, such as FLAC to Opus, keep their playlists, likes and listening stats when the new file has the same name and folder, even if its tags changed.
- Downloads from a server on your local network start even when the Wi-Fi has no internet access.
- The Playlists tab has a Shuffle button like the other tabs, which plays a random playlist shuffled, instead of an empty space next to the sort button.
- Searching for lyrics online works again; in release builds it always ended with an error.
- Editing tags or saving lyrics no longer damages songs. Opus songs keep their length, and the composer, further artists, track totals, back cover, booklet pictures and the cover of FLAC files above 96 kHz stay in the file. A full disk or a closed app during a save leaves the song intact.
- OGG files in the Music folder, WAV files with only basic info tags, FLAC files that start with an ID3 tag and M4A files from an interrupted download can be edited. Clearing album artist, track number or lyrics removes them from the file.
- Editing or deleting thousands of songs at once no longer fails without asking for permission, and songs on an SD card can be saved in a bulk edit.
- Likes, lyrics and custom artist images are no longer lost when an SD card is removed, a folder is excluded or the minimum song duration is raised. Songs also keep their playlists, play counts and bookmarks when their file is moved to another storage or Android indexes it anew.
- Backups keep Navidrome and Jellyfin songs in your own playlists, and restoring no longer removes server playlists.
- An encrypted backup is never saved without encryption when the app restarts behind the save dialog, and saving over a longer backup no longer makes it unreadable. Closing the app during a restore no longer leaves half of the old and half of the restored data.
- Moving to a new phone with Android's own backup or transfer keeps likes, lyrics, playlists and statistics with the right songs.
- Playlist cards keep the same height when a name has symbols, their covers have corners that follow the card's, and they no longer count songs in excluded folders, which the playlist's page leaves out.
- Swiping back from the edge with a menu open no longer crashes the app.
- Fixed crashes with the queue pane open on tablets and unfolded foldables, when saving a queue that has the same song twice as a playlist, when opening a folder from "Playing from" or a genre with % in its name, when picking a very large photo as a playlist cover, and when deleting many songs from a large library.
- A damaged settings file or full storage no longer crashes the app at every start. Damaged settings return to their defaults and the library stays.
- Widget buttons work and widgets no longer turn into one another. Like, shuffle, repeat and play work while the app is closed, quick taps such as Play and then Next all count, and a widget no longer keeps the previous song until the new cover has loaded or shows a song as playing after the player was closed.
- A Navidrome / Subsonic server added while Android could not open the encrypted sign-ins no longer disappears at a later start, and its password moves into the encrypted file.
- Next, Previous and pause act at once during a crossfade, and the old song no longer keeps playing or comes back. Crossfades are no longer skipped with the screen off, after opening the app or after editing the queue while paused.
- Music no longer starts by itself when you change repeat or the queue while a song is paused near its end, and music paused during a call stays paused after it.
- A song can be paused while it is still loading, and a song that can't be played is no longer shown as playing.
- Music and radio no longer stay quiet after ReplayGain is turned off or after a song with a negative gain. Opus songs with loudness tags play at the right volume.
- With the screen off, A-B repeat no longer runs past B and the sleep timer ends on time without the alarms permission. Playback speed works on phones whose audio offload can't change it.
- A long track, mix or audiobook continues within about 30 seconds of where it was when the system or an update ends the app during playback. Repeat and shuffle changed from a widget, the notification or the car are kept, and turning shuffle off after a restart brings back the original order.
- Shuffle All in a large library plays every song once instead of repeating some and leaving out others.
- Adding thousands of songs to the queue no longer freezes or closes the app, and adding songs right after starting a long queue no longer shortens it. When you start two things quickly, the last one plays.
- Songs in the queue can be dragged to a new place again after the first change. When a song is in the queue or a playlist more than once, removing, moving and tapping it act on the copy you chose.
- Undo after closing the player brings it back as it was: same position and order, and still paused if it was.
- Flicking the player up on a tablet no longer opens an invisible queue that takes every touch, and the player no longer gets stuck halfway when the screen turns.
- Tapping the media or sleep timer notification opens the full player.
- Back closes the lyrics, the queue or an open menu before the player or the page behind it, and a double tap on a back button no longer closes two screens.
- A back gesture that starts on the seek bar no longer jumps to the start or end of the song, and holding the seek bar while the song changes no longer seeks in the next one.
- Seeking works in Opus, Ogg, AAC, constant-bitrate MP3 and transcoded songs from Navidrome and Jellyfin. Server songs start sooner, and transcoded songs play to their end.
- Losing the connection no longer skips through the queue: the song waits for the server and keeps its position. Server songs also play again after the player was closed and reopened.
- Songs, likes, lyrics and playlist entries no longer disappear when a sync runs while a Navidrome / Subsonic server scans its files.
- Navidrome / Subsonic playlist edits made offline are sent even when the app was closed in between, and a lost connection no longer duplicates songs or playlists on the server. Edits the server refused are no longer shown as saved. Long queues and large playlists reach Subsonic and Airsonic servers.
- A temporary error in Android's key storage no longer signs you out of your Navidrome / Subsonic servers.
- Signing in to Jellyfin on a second phone or tablet no longer signs out the first one, and accounts without a password can sign in.
- A failed Jellyfin sync is shown as an error with its reason instead of "Synced". Playlists and songs deleted on the server disappear from the app, and songs of a disconnected account no longer come back.
- Songs of a removed server no longer stay in the queue, and songs of a removed or switched-off server no longer stay in Daily Mix and Your Mix.
- Searching for several words finds songs again, such as an artist and a title in any order. Search ignores accents and Turkish İ/ı ("beyonce" finds Beyoncé) and lists the exact title first.
- Names that start with letters like Ç, Ö, Ş, İ or É are sorted with C, O, S, I and E instead of after Z.
- An artist appears once, even if songs spell the name with different upper and lower case or come from both the phone and a server, and the artist's page shows all of these songs together.
- Artist and genre pages show their songs at once instead of waiting for artist pictures, and artists no longer get a picture of someone with a similar name.
- New folders appear in the library without a restart while a folder is excluded, and the library loads on Android 11 with an excluded folder and a thousand or more folders.
- Songs, Albums, Artists and Folders open where you left them, also after Android closed the app in the background. Dragging the scrollbar far down a long list no longer loads everything in between or loses the letter bubble.
- A changed cover no longer turns back into the old one after the next library scan, covers no longer stay cut off or gray after the storage was full, and files with several pictures show the front cover.
- Titles and artists damaged by a wrong text encoding are repaired for Turkish, Greek, Polish and many other languages. Track and disc numbers corrected in another tag editor are picked up.
- M3U files with `file://` addresses, `%20`, relative paths or older text encodings find their songs, and lists saved as UTF-16, such as iTunes exports, import correctly. Deleted playlists no longer come back from their M3U file.
- Changing a playlist while something else changes it, such as a sync, no longer loses one of the changes. Playlists sorted by date no longer jump to the top when they are synced.
- Lyrics you picked, imported or edited are never replaced by an automatic source, and lyrics you reset no longer come back by themselves.
- The lyrics source priority works for songs that already have saved lyrics. Online lyrics are found for common titles such as "Stay" and for remastered, album version, live and radio edit tracks.
- The `[offset:]` value of a lyrics file is followed, lines that repeat at several times are shown every time, and instrumental breaks in LRCLIB lyrics show again.
- Synced lyrics stay where you scroll them for 4 seconds, or for as long as playback is paused, before they return to the sung line. Tapping a line or seeking returns at once.
- Arabic, Hebrew, Persian and Urdu lyrics with word timing are written in the right order. Romanization spells many Korean, Chinese, Russian, Bulgarian and Serbian words correctly, and writes the vowels Hindi and Punjabi leave out.
- Regenerating the Daily Mix makes a different Daily Mix and Your Mix instead of the same songs in the same order. A song you have twice, on the phone and on a server or on two editions of an album, appears only once in them.
- "Don't play Drake", "anything but rock" and "no rap, only rock" no longer return the music you wanted to leave out of a Smart Mix. "Before 1990" and "80s and 90s rock" use the right years, and artists are found without punctuation or with one wrong letter ("ACDC", "Metalica").
- A song playing across midnight, the start of a week or New Year counts as one play, Stats and Home follow a change of time zone, and Recently Played lists every song of the selected period instead of only the last 500 plays.
- Long words, month names and totals are no longer cut off in recaps and on share cards, and receipt cards line up in every language.
- Radio stations play while a VPN or proxy app in fake-IP mode is on, and Radio starts with the region of the device instead of the United States. Live radio always plays at normal speed.
- A song opened from another app starts right away instead of waiting for the rest of its folder, and files opened from the system's Files app no longer share lyrics, likes and playback speed.
- Bluetooth auto play no longer starts music when a tracker or other device without audio reconnects, or while another app is playing.
- Android Auto shows covers, artist photos and station logos, and its lists follow changes to the library, playlists and history. Playlists play in the order picked in the app from the car, Bluetooth auto play, the Quick Settings tile and automation apps.
- Crossfeed and virtualizer work on 5.1 and 7.1 songs, except with direct or bit-perfect USB output, and the "Light" and "Strong" crossfeed levels are no longer swapped. Songs from two playlists keep their own equalizer preset while they crossfade.
- A bookmark is saved to the song you opened the dialog for, and tapping a bookmark whose song is gone no longer clears the queue. Choosing an artist of a song with several artists opens that artist.
- Album, artist, genre and bookmark pages are black in the AMOLED theme, near-black covers no longer give a green player, and text and icons stay readable with grayscale system colors.
- Sheets and dialogs scroll when they don't fit, for example on small screens, in split screen or with large text. Long translations and large fonts no longer break words in buttons and titles or push buttons off the screen.
- In right-to-left languages, arrows, fades, the scrollbar, the Previous and Next buttons of widgets and the player's queue and lyrics panes on tablets are on the correct side.
- Notifications, playback messages and Quick Settings tiles use the app language, and Interface size applies to sheets, dialogs and menus too.
- Tapping a collapsed header no longer changes a setting or deletes a download hidden behind it, and returning to a scrolled page keeps its position.
- Sign-in forms, the tag editor and the playlist dialogs keep what you typed when the screen is rebuilt, for example after a change of font size.
- Screen readers read the name and value of settings sliders, name icon buttons that had no label, and no longer read the player's lyrics, queue, timer and equalizer buttons as checkboxes.
- Texts that stayed in English in every language are translated: backup sections, progress and problems, Jellyfin sign-in and sync, Accounts, Recently Played ranges, lyrics import and song sharing. Backup dates follow your language's format, and messages explain what to do instead of quoting technical errors.
- The player and its lyrics stay dark in the dark and AMOLED themes when your system colors are grayscale, instead of turning light gray.
- Genre pages show the artist image you picked, and songs by several artists show the first artist's image that is available.
- Daily Mix and Your Mix leave out songs in excluded folders as soon as you exclude them, instead of keeping them until a library scan finishes.
- All 15 translations are complete, including Brazilian Portuguese, and about 1,400 wrong or unclear texts in them are corrected.
- The progress bar on the lyrics screen follows the song again instead of staying at 0:00, or where you last dragged it.
- Animated lyrics move smoothly: the sung line arrives right away with the lines below following one after another, words rise gently as they are sung instead of popping, held words glow, and a finished line fades out. Lines no longer jump when an instrumental break starts or ends, turn bold and rewrap as they are sung, or run words together.
- Playback no longer stops or skips when the audio output fails briefly (Bluetooth disconnect, audio route change, offload error); the track continues where it was. The 32-bit float output switches to standard output if it fails, and while speed or pitch is changed, so speed changes work in that mode.
- Starting a long queue no longer briefly shortens the queue shown in the player.
- Player colours no longer show the previous song's palette after quick skips, the first song after launch uses your chosen palette style, and changing the style restyles album cards, lists and genres too.
- Band names with punctuation (AC/DC; Earth, Wind & Fire; Tyler, The Creator; Simon & Garfunkel …) are no longer split into several artists. "/", "&" and "+" only separate artists when spaced, "prod." is no longer a featured artist, and "feat. X" at the end of a title is recognised. Existing libraries are re-read once on the next sync. Song subtitles keep the original credit ("A & B").
- With "Group by album artist" on, album artist tags such as "1tbsp feat. Beaks" or "A x B" no longer appear as separate artists in the Artists tab; the album groups under its first credited artist (local, Navidrome/Subsonic and Jellyfin). Albums still show the full credit.
- Sorting albums and artists by number of songs matches the counts shown. Batch-editing songs no longer risks clearing their embedded lyrics.
- Picking a built-in equalizer preset no longer overwrites your Custom curve. Saved presets keep their pins and playlist assignments when renamed, and two presets can't share a name.
- Grabbing the queue sheet while it is closing keeps it open.
- Listening history, Daily Mix stats and cached lyrics saved by earlier releases keep loading after updates.
- Turning shuffle off on a long queue no longer restarts the current song.
- Changing the queue or shuffle during a crossfade no longer cuts a long queue down to 200 songs or fewer. Pausing during the crossfade keeps the change.
- Turning shuffle on or off near the end of a song no longer cuts the audio several times, restarts the player or leaves playback stopped at the end of the song.
- Turning shuffle off keeps songs you added to the queue and leaves out the ones you removed. A radio keeps adding songs after you turn shuffle on.
- Word-by-word TTML lyrics no longer run words together when the file puts spaces or line breaks between words.
- Embedded lyrics saved under tags such as `LYRICS:ENG` or `LYRICS-ENG` are found. Embedded lyrics stored as JSON, other XML or damaged data are no longer shown as raw text; the app looks for lyrics elsewhere instead.
- When a phone's built-in decoder fails partway through an ALAC or Dolby (E-AC-3, E-AC-3 JOC) track, playback continues from the same position with the bundled decoder instead of skipping the song. Device capabilities list AC-3, E-AC-3 and E-AC-3 JOC separately.
- Pressing back quickly while a screen is still opening no longer skips past the previous screen.
- Restore warnings are grouped by problem, with the backup section and number of affected entries, instead of one line per entry.
- Albums whose tracks all share one credit keep the full credit (for example a collaboration single), and untagged compilations show "Various Artists". Editing one track of an album no longer relabels the whole album after a rescan.
- Navidrome/Subsonic and Jellyfin streams and offline downloads check every redirect: they never follow a redirect from HTTPS to HTTP, to a host other than your server, or to a loopback or cloud-metadata address, and sign-in headers are not sent to another host.
- A Navidrome / Subsonic sync that fails partway no longer drops albums, or their favourites, lyrics and playlist entries; the previous library is kept and the account screen shows the error.
- Navidrome / Subsonic songs without a genre no longer appear under a "Navidrome" genre; servers that send several genres per song are used.
- Navidrome / Subsonic plays are no longer counted twice. A play counts after half the song or 4 minutes (also when you skip), repeats and songs that start through a crossfade count too, and plays made offline are sent later with their original time.
- Navidrome / Subsonic list covers download smaller images, at most 4 at a time, avoiding "too many requests" errors. Album covers use the album's own cover.
- Downloaded Navidrome / Subsonic and Jellyfin songs show the lyrics stored in their files. Deleted server playlists no longer come back after a sync.
- Pausing or closing the player during a crossfade stops both songs instead of leaving the outgoing one playing.
- Songs that play fine no longer trigger a "no decoder" warning or get paused.
- One unreadable or corrupt audio file no longer makes the whole library sync fail or leaves songs unindexed, and a sync that couldn't read some files no longer deletes those songs. Stopping or restarting a sync no longer shows "Library sync failed".
- Fixed a crash ("Couldn't read row … from CursorWindow") when library screens loaded while a sync was removing songs.
- The navigation rail scrolls in short windows (landscape, split screen) instead of crashing.
- The player's file info (codec, bitrate, sample rate) updates when you switch tracks instead of keeping the previous track's values.
- Album list rows keep their rounded corners on the title side.
- Recently added and the Date added sort no longer pin old songs at the top when the system saved their date in the wrong unit.
- Listening stats no longer show a random artist photo for unknown artists, and no longer lump plays into Unknown when first opened during a library scan.
- Queued cloud downloads no longer get stuck when the phone is low on storage or after their scheduled work is lost.
- Navidrome/Subsonic (including Gonic) and Jellyfin covers no longer hold up other artwork while a slow server answers. A cover download kept one of the threads that decode every image in the app until the server replied, even after its list item had scrolled away, so a burst of slow covers left the rest of the library on placeholders. Downloads now run off those threads and stop as soon as their cover leaves the screen, and a cover shown in several places at once is downloaded once instead of once per place ([#118](https://github.com/PixelPlayerHQ/PixelPlayerOSS/issues/118)).

## [0.4.0] - 2026-10-17

### Added
- An Updates screen (Settings → Updates, also linked from Settings → About) that checks for new versions on a chosen channel: Stable pulls from F-Droid, Alpha from the GitHub prereleases built for every merged change. Same-channel updates download and install in the app; switching channels walks through backing up, downloading the other build, and uninstalling, since F-Droid and GitHub builds are signed with different keys. An optional daily check notifies when an update is available (on by default for alpha builds, off for F-Droid builds).
- Smart Mix composer that replaces the "Describe it" dialog. Describe a mix, adjust its energy and length, preview it, then play it, save it as a playlist, or use it as today's Daily Mix (with undo). It suggests mixes based on your library and listening habits and remembers recent requests. History can be cleared in Settings. Everything still runs offline.
- The offline mix engine handles more requests: include or exclude artists and genres, "rock but not metal", "only" requests, "like <playlist>", spelled-out decades, and mood words nobody listed by hand. It ranks results by your listening habits and keeps mixes varied. Songs without genre tags get a genre from their artist, using a bundled Wikidata (CC0) table.
- AMOLED theme preset with true-black surfaces.
- Lyrics settings screen with an adjustable lyrics font size.
- Multi-selection in Search for songs, albums, playlists, and genres.
- Optional swipe-to-skip on the mini player.
- Audio output picker in the player (phone speaker, wired, USB, or a Bluetooth device).
- Audio bookmarks are now part of backups, can be selected and deleted in bulk, and reconnect to their songs after a rescan, even when the scan gives their old song id to a different song.
- Excluded folders now open on their own screen, with a list of every audio folder.
- In-app licenses screen under About.
- Battery optimization exemption prompt in setup and Playback settings.
- "Show scrollbar" setting, grid view for the Playlists tab, and customizable sidebar shortcuts.
- Redesigned album and artist headers, segmented library lists, a new Stats screen with Heavy Rotation drill-down, and an animated splash.
- Playback speed in exact 0.05× steps from 0.25× to 3×, with − and + buttons, presets, and a typed value with two decimals. The same controls open from a new Speed button in the Next up queue, which is highlighted while the speed isn't 1× ([#145](https://github.com/PixelPlayerHQ/PixelPlayerOSS/issues/145)).
- "Auto-play on skip" setting (Settings → Behavior, on by default): Next, Previous, and the mini player's swipe-to-skip start playback when you skip while paused.
- Hide library tabs you don't use from the Reorder library tabs sheet, and bring them back from its Hidden tabs group.
- Multi-selection on genre pages.
- Choose the app language from the setup welcome page.
- Five new Home collage patterns.
- The Next up queue follows the predictive back gesture on Android 14 and newer.

### Changed
- The playback service now runs the sleep timer. Duration timers no longer drift while audio offload lets the CPU sleep. End-of-track pauses exactly at the end of the song, even with crossfade on. Counted play restores your previous repeat mode.
- Shuffle All queues up to 10,000 songs instead of 500.
- On devices where audio offload stalls, playback falls back after 1.5 seconds instead of 4, and offload stays off until the next system update.
- Library tabs keep their scroll position when you come back to them.
- Better online lyrics matching for non-Latin titles.
- Settings search scrolls to the matching setting and highlights it once. It also finds the playback speed (with words like "podcast"), Auto-play on skip, crossfade duration, ReplayGain mode, the lyrics auto-hide delay, the artist parsing options, and Listening stats.
- The library toolbar animates between its Shuffle, New playlist, and folder modes, and the storage filter button is tinted while a filter is active.
- Sleep-timer sliders tick as you drag, and equalizer knobs no longer buzz continuously.
- Smoother player expand and collapse: the full player keeps its layout and the mini player stays aligned with its card, including next to the navigation rail.
- Navidrome/Subsonic logins accept server addresses typed without http:// or https://, using http for local and VPN hosts and https otherwise, as Jellyfin already did.
- Performance reports include library scan, metadata, and artwork timings.

### Fixed
- Navidrome/Subsonic and Jellyfin album artwork no longer gets stuck on the placeholder after a few songs. The player loaded cloud covers through the app's own artwork content provider, and concurrent loads could exhaust the image decoder slots that provider waited on, freezing every artwork load until the app restarted. Server error responses are also no longer cached as cover images, and concurrent cover downloads no longer corrupt each other's cache file ([#138](https://github.com/PixelPlayerHQ/PixelPlayerOSS/issues/138)).
- System media controls can load album artwork through the app's artwork URI again. System UI reads that URI without connecting as a media controller, so it never received the per-track read grant and was refused on every track; privileged media surfaces (holders of `MEDIA_CONTENT_CONTROL`) may now open the artwork the session currently shows, while every other cover, and every other app, still needs the explicit grant. Stock Android fell back to the session bitmap, but System UIs without that fallback could show no artwork.
- Jellyfin playlists no longer go missing on Jellyfin 10.10 and newer, where playlists can hold mixed content and audio playlists are often reported without a media type.
- With crossfade on, queues longer than 200 songs no longer shrink to a 200-song window after a transition, and the shortened queue is no longer restored after the app is killed.
- Restoring a backup before the library scan finishes no longer drops songs from playlists. They are added back once the scan finds them, without undoing changes you made to those playlists in the meantime. Transition rules restored on another device now point at the right songs.
- Correctly accented titles such as "Château" or "CORAÇÃO" are no longer turned into garbled text during library scans. Libraries scanned by an earlier version are checked once after updating, so titles that were already garbled are repaired.
- Reordering the queue no longer flickers, and a swiped-away queue item no longer jumps back before it is removed.
- Metadata edits work on files that can only be written through the system's media permission. If saving the edited file is interrupted, the app keeps a full copy and restores the song instead of leaving it cut off.
- Songs whose files were already deleted can now be removed from the library.
- Empty library tabs no longer stay stuck on the loading placeholder.
- File info (bitrate, sample rate) no longer disappears when you toggle shuffle or repeat.
- Tracks no decoder can play now pause and show a message, instead of playing silence while the progress bar moves.
- The widget's "next up" artwork follows shuffle and repeat order.
- When a song from elsewhere is queued between playlist songs, it now gets the playlist's default transition. A song pair's custom transition only plays while the two songs are still next to each other, and shuffling no longer gives playlist transitions to a song you queued again by hand.
- The scrollbar no longer keeps outdated state or reserves space when the list can't scroll. The folder picker no longer lists folders that contain no audio.
- The "locate current song" button no longer appears in Liked for songs that aren't liked, or in Folders for folders that don't contain the current song.
- Back closes the settings search before leaving Settings.
- Kugou word-by-word lyrics get correct spacing. Plain lyrics no longer have romanization written into the text. Large Apple Music TTML files and `<smil>`-rooted TTML import correctly. Titles containing `$`, `#`, or `%` are no longer cut short when searching for lyrics.
- Recently Played hour labels follow the system 24-hour setting, and the Search filter chips are translated.
- Updated Netty to 4.2.28 for security fixes.
- Pressing back with the Now Playing screen or the Next up queue open inside a folder in the Folders tab now closes the player instead of leaving the folder ([#136](https://github.com/PixelPlayerHQ/PixelPlayerOSS/issues/136)).
- Albums copied to the device while music was playing, while a library scan was running, or while the app was in the background no longer show only some of their songs. Syncs started by new files, pull-to-refresh, and Refresh library no longer wait up to about 15 minutes for playback to stop, and changes that arrive during a scan get a follow-up scan ([#126](https://github.com/PixelPlayerHQ/PixelPlayerOSS/issues/126)).
- Listening Stats are easier to find: the Home card is always shown, with loading and "No listening data yet" states, and the Home menu button opens a sidebar with a Listening Stats shortcut ([#142](https://github.com/PixelPlayerHQ/PixelPlayerOSS/issues/142)).
- Previous goes back to the previous song during the first 10 seconds of a track. After 3 seconds it used to restart the current song.
- Adding songs to a playlist or creating one no longer breaks library sorting, search, album colours, the seek bar, and the sleep timer until the app restarts.
- Closing the player that opens audio files from other apps no longer breaks library sorting, search, album colours, the seek bar, and the sleep timer in the app until it restarts.
- Closing the app while music keeps playing no longer splits the current song's listening session in your stats.
- Reordering a playlist no longer removes songs that are currently unavailable (excluded folder, unmounted storage, signed-out server, or not scanned yet). Deleting a playlist or removing songs from it also removes their saved transition rules.
- Deleting several selected playlists in Library or Search asks for confirmation first. Select all in Liked selects every liked song, not only the ones loaded so far.
- The Songs tab's locate button works again, Locate on Liked scrolls to the playing song's place in the Liked list, and Locate no longer moves the neighbouring tab. The Folders locate button keeps working after moving between folders, and the Library header and back handling follow the tab on screen during fast swipes.
- Rapid next/previous taps in the full player no longer land on an intermediate song or stall the album carousel, and the player colours keep up. Paging the carousel with TalkBack, Switch Access, the keyboard, or a mouse wheel changes the song again.
- The full player's album carousel no longer keeps re-measuring on every frame after it scrolls to another song.
- The full player no longer keeps redrawing on every frame after you pause it, which wasted battery while it sat paused.
- A paused full player also stops animating its flat progress wave out of sight, which kept the app busy on every screen refresh.
- Pulling the Next up queue down from its list and back up brings it back with your finger.
- Widget controls no longer flash a placeholder notification or drop the paused media notification after the app is swiped away. The main widget follows the album palette like the other widgets.
- Library scans no longer extract embedded artwork from poorly tagged files or log per-file tag details.
- Public IPv6 servers are no longer treated as local, so they no longer skip the HTTPS requirement; .home and .internal hosts count as local. Cloud streaming and offline downloads accept .ogg, .webm, .mka, and .3gp files served with video/ or application/ content types.
- The setup wizard's Next button stays above the navigation bar, and setup pages scroll on short screens and with large font sizes. Changing the app language also updates text from background work, such as backup restore progress.
- Stats weekday, month, and "Week N" labels, library sort options, collage pattern names, the bottom navigation labels, and the message shown when cloud downloads start follow the app language.
- Song counts, listening durations, and "time ago" labels are translated, with each language's plural forms (for example Russian 2 песни and 5 песен). Zero songs reads "0 Songs" instead of "0 Song".
- Lyrics sheet: square corners at rest, a loading skeleton, and the options sheet stays below the status bar.
- The playlist options sheet scrolls on small screens and in landscape, so Export stays reachable. The New playlist dialog opens with the keyboard ready, creates the playlist on Done, and ignores names made only of spaces.
- Multi-selection sheets no longer clip long translated labels, and the genre header keeps its size after rotation.
- Home and Audio bookmarks restore their scroll position when you come back to them.
- Equalizer sliders no longer draw dark fills while the equalizer is off, and checked switches in the sort sheet are readable.
- The cover editor shows a music-note placeholder instead of a broken-image icon when artwork can't be loaded.
- The playing song's scrolling title in song lists fades with its row highlight.
- The screen revealed by a predictive back gesture is dimmed every time, not only every other time after a cancelled gesture.

## [0.3.0] - 2026-08-15

### Added
- Optional ListenBrainz scrobbling, disabled by default. Connect a ListenBrainz account with a user token from the Accounts screen; listens that reach the ListenBrainz threshold (4 minutes or half the track, whichever is lower) queue offline and submit with retry, with per-source toggles for local files, Subsonic, and Jellyfin playback. Now-playing status is reported while scrobbling is enabled, and disconnecting deletes any queued listens. An optional custom server URL scrobbles to self-hosted ListenBrainz-compatible servers such as Maloja instead of listenbrainz.org.
- Offline downloads for Navidrome/Subsonic and Jellyfin tracks, with per-track progress, retry/removal actions, album downloads, app-private storage, and transparent local playback when a download is available, plus a dedicated download management screen.
- On-demand MusicBrainz enrichment with ranked result selection and local recording, release, and artist identifiers. Existing metadata is preserved except for missing or unknown values.
- Translations for twelve languages with an in-app language picker, including Turkish and Simplified Chinese (`zh-rCN`). The selected language now also applies to the login and external player screens.
- Audio bookmarks for saving your place inside long tracks such as mixes, audiobooks, and DJ sets.
- Offline natural-language playlist creation: describe the playlist you want and it is built locally, with no network calls.
- Passphrase-protected backups.
- Search in Settings, so a toggle can be found without digging through categories.
- Tempo-matched crossfades and smoother play/pause transitions.
- Opt-in performance recorder for debugging lag reports.

### Changed
- Listening-stats hour labels follow the system 12/24-hour clock format.
- Cached album art is size-capped and artwork extraction is skipped during library scans, reducing memory use and scan time.
- Alpha releases are skipped for docs-only and CI-only changes; the standalone phone APK workflows were dropped in favour of alpha releases.

### Fixed
- Cloud artwork now reaches media notifications, the lock screen, and external media controllers.
- Offline download cancellation races that could leave partial files or stuck progress.
- Restored queues no longer keep dead local proxy links.
- Cloud streams that cannot be resolved now surface a clear error instead of failing silently.
- Synced embedded lyrics are preferred, and the lyrics API rate limiter no longer throttles valid requests.
- Shuffle changes stay in sync with the media session.
- Folder filters stay in sync with the library, and comma-separated genre tags are split correctly.
- The song info sheet no longer overflows on small screens.
- Bookmark buttons that were still hardcoded English are localized.
- The themed launcher icon is restored.

### Security
- Credentials are redacted from debug network logs.

### Removed
- Android Auto media-library browsing and discovery. Standard MediaSession playback controls for notifications, lock screen, Bluetooth devices, and other system surfaces remain available.

## [0.2.0] - 2026-07-17

### Added
- Navidrome library selector for servers that expose more than one music library.
- The Artists tab and cloud albums are grouped by album artist.
- Source code and F-Droid links in the About screen, plus GitHub Sponsors metadata.

### Changed
- Material 3 Expressive pass: motion scheme, wavy progress indicators, and shape morphs.
- New app icon and redesigned header.
- Leaner R8 rules and regenerated baseline profiles.
- Coroutines, Flow, and Compose hygiene pass, plus dead-code and deprecated-API cleanup.
- Dependency bumps across Material 3, Compose, OkHttp, core-ktx, and lifecycle.

### Fixed
- Local server connections on Android 17.
- Plain HTTP is allowed for local Navidrome and Jellyfin servers, including Tailscale and VPN hosts.
- GitLab mirror repository guard after the organisation move.

### Security
- User-installed CAs are trusted so self-signed cloud servers work without disabling verification.
- State-changing media session commands are restricted to trusted clients, and artwork sharing stays private behind explicit URI grants.

## [0.1.0] - 2026-06-09

### Initial release
- First public FOSS release of PixelPlayerOSS, an OSS-focused Android music player.
- Includes local music playback, playlists, favorites, lyrics, listening stats, dynamic Material 3 theming, widgets, and backup/restore.
- Keeps self-hosted library support for Navidrome/Subsonic and Jellyfin, plus optional LRCLIB lyrics and Deezer artist artwork lookups.

### Removed for FOSS
- Removed non-FOSS and Google Play oriented integrations: Telegram, NetEase, QQ Music, Google Drive, Gemini, Cast, Wear OS, Play Store billing, Firebase, Crashlytics, and Google Play Services runtime dependencies.
- Removed public scrobbling integrations such as Last.fm and ListenBrainz; self-hosted Navidrome/Subsonic playback reporting remains scoped to the user's own server.
- Removed bundled translations and the in-app language selector for the first FOSS release; the initial source release ships with English resources only.
- Removed release paths that depended on local/private signing artifacts, dummy signing values, or app-store-only assumptions.

### Release readiness
- Added F-Droid metadata, Fastlane store metadata, dependency/license documentation, privacy notes, security notes, and contributor guidance.
- Release builds now stay unsigned when local signing keys are absent, and `pixelplayer.disableReleaseSigning=true` forces unsigned verification builds even on a maintainer machine.
- Documented third-party asset and dependency licenses, including native/binary Maven artifacts and JitPack source trails.

### Security and privacy
- The loopback cloud-stream proxy now requires a per-session token so other apps on the device cannot stream the user's cloud library by guessing local proxy URLs.
- Backup restore now ignores preference keys owned by dedicated module handlers, preventing crafted global-settings payloads from bypassing module validation.
- Release logging is tightened so HTTP request headers and remaining raw Android logs do not bypass the Timber release filter.

### App polish included in this FOSS release
- Added smart playlist persistence, duplicate-track scanning, playback speed control, clearer playback/sync failure messages, and retry actions on album/artist detail failures.
- Improved accessibility for toggle states and song row actions.
