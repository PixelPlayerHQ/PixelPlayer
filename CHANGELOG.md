# Changelog

This changelog follows the PixelPlayerOSS codebase into PixelPlayer.

## [Unreleased]

### Added
- "Blurred cover background" (Settings › Appearance › Now Playing, off by default) shows the song's cover, blurred, behind the full player. Its brightness follows the player's theme, so text stays readable on any cover.
- Android Auto: browse Recently played, Liked Songs, playlists, albums, artists and songs (including Navidrome/Subsonic and Jellyfin), search, and "play …" voice requests. Only Android Auto, car media hosts and system controls can browse the library; other apps keep standard playback controls. See the README for setup on GrapheneOS and other devices where PixelPlayer isn't installed from Google Play.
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
- Alternate app icons (Monochrome, Midnight, AMOLED, Retro, Vinyl) in Settings › Appearance › App icon, all with themed icon support.
- Automation apps (Tasker, Automate, MacroDroid) can control playback, play playlists, albums, artists or a Smart Mix, shuffle the library and set a sleep timer after you allow them in Playback settings. See docs/automation.md.
- Shuffle rules: favour liked songs and spread out artists so the same artist doesn't play twice in a row.
- "Why this song?" explains Smart Mix picks, Keep playing additions and Daily Mix songs.
- Import playlists from Exportify CSV, M3U/M3U8 or pasted "Artist - Title" lists, then check and fix the matches before saving.
- First-run setup and the About logo use expressive shapes that morph between steps and when pressed.
- Navidrome / Subsonic: connect several servers or users at once. Each syncs, plays, scrobbles and keeps its likes, playlists and play queue on its own; the dashboard lists your servers with their sync status, and you can rename, switch off or remove one without touching the others. Song info shows which server a streamed song comes from.

### Changed
- New default artist separators are `;`, `,` and `&`; word separators drop "with" and "prod" and add "x". Unchanged old defaults are upgraded and custom lists are kept. "Group by album artist" is on unless you turned it off.
- Opening a screen is quicker and going back settles more smoothly.
- The player opens and closes more smoothly.
- Home and the player keep the processor less busy while you aren't touching the screen: the collage, the wavy seek bar and the playing bars move at 60 fps instead of the display's full rate.
- The app starts faster, and on Android 15 or later so does its first start after installing it.
- Adding a song no longer rescans the whole library.
- PixelPlayer continues as one free, open-source Android app (`com.pixel.player`). Install it alongside PixelPlayerOSS, export a `.pxpl` backup and restore it before removing the old app.
- Both Stable and Alpha now come from PixelPlayer on GitHub. Automatic update checks are opt-in. A channel switch waits for a newer compatible build and never requires uninstalling a signed release.
- On the first launch after an upgrade, PixelPlayer shows the installed version and a link to its release notes.
- Navidrome / Subsonic sync is much faster: it skips the library when the server reports no changes, reads the whole library in a few large requests where the server supports it, and only re-downloads playlists that changed. Long syncs show a progress notification.
- Picking an equalizer preset that changes the sound turns the equalizer on; a flat curve shows a hint that the sound is unchanged.
- Library sync progress floats over the top of the list instead of pushing the titles down.
- Artist pages list every song the artist appears on, as track artist, featured artist or album artist, with "Group by album artist" on or off.
- Backups restore your liked songs on another device or after a reinstall by matching title, artist and album. Restoring never removes Navidrome or Jellyfin likes.
- Navidrome and Jellyfin libraries split artists with your artist separator settings, keep names like AC/DC whole, and use the server's own artist lists; changing the settings rebuilds the server library.
- Downloading a whole cloud library downloads a few tracks at a time from a queue instead of starting hundreds at once.
- Navidrome / Subsonic songs get collision-free ids, so large libraries no longer mix up songs.
- Listening stats no longer rank "Unknown Artist", "Unknown Album" or "Unknown Genre"; their plays still count in the totals.
- The Playlists tab creates and imports playlists from its + menu; settings screens are width-limited on wide screens; the output chip reads "This tablet" or "This device" off phones.

### Fixed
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
- Navidrome / Subsonic plays are no longer counted twice. A play counts after half the song or 4 minutes (also when you skip), and plays made offline are sent later with their original time.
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
