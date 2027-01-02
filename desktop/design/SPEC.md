# PixelPlayer for desktop

Open `mock.html?theme=dark#songs` directly. No server, network or build step is required. Use `light` or `dark` before the hash. The seven entry points are `#songs`, `#albums`, `#album`, `#now`, `#eq`, `#empty` and `#mini`. A fresh entry shows the corresponding design state. Use the controls inside the window to move between views without changing the song.

`out/` contains 2× PNGs. Unqualified names are dark at 1280 × 820. `-light` changes the theme, `-wide` is 1728 × 1080 and `-small` is 900 × 600. Two more states are useful when implementing the player:

- `lyrics.png`: from Songs, play JMSN in Up next, then choose Lyrics.
- `now-cover.png`: from the initial Songs view, click the playing cover. Chandelier has no supplied lyrics, so the player opens on Queue.

The library contains the 90 files in `tracks.json`. `library.js` packages the tags and cover palettes for offline use. Library order, favorites, playlists, selection and playback positions are demonstration state. The only supplied lyric excerpt is in `ref/4.jpeg`. The standalone Now playing view uses that song, its words and its circular thumbnail, enlarged with a static print texture in `bout-it.jpg`. It isn't a 91st local file. The cue times and 3:24 timeline illustrate synchronization, not measured tags. Don't infer a codec from the image.

The mock runs a silent playback clock. It demonstrates output selection, equalizer settings and the folder handoff; it doesn't change the system audio route, run a DSP, index personal files or persist edits. Choosing a nonempty folder opens the supplied library. The window controls and drag regions below describe the native host.

## Three decisions

1. **Selection and playback use different marks.** A person can select several songs to move while another song plays. A filled row means selected, in the light theme with a bar along its start, the outline identifies the keyboard lead, and four bars replace the playing row's number. None has to displace another.
2. **Queue and lyrics occupy the same space.** Opening the panel gives up metadata columns before it gives up the song list. The queue uses the top of the panel for the cover. When reading, the cover shrinks to 54 px so several lines fit without moving the library.
3. **The cover controls the window, not each row.** The playing song sets the neutral tint, transport and selection colors. A browsed album colors only its own header. In Now playing, the cover and controls take the left 47%; the other side has a fixed reading background. This keeps the text legible without blurring anything as it scrolls.

## Window geometry

All numbers are logical px at 1×, equivalent to desktop dp at unit density. Multiply by the backing scale only when rasterizing. `W` and `H` are the content bounds, `M` the width of the library surface, `P` the panel width. `clamp(a,b,c)` bounds `b` between `a` and `c`. Preserve fractional widths until placing the final edges. The main window minimum is 900 × 600; default is 1280 × 820. The mini window is independent.

Use a full-size content view with native traffic lights and no title strip. Reserve the top-left 78 × 52 in every mode. The reference dots are 12 across, centers x = 19, 39, 59. Center them in the toolbar, or at y = 26 with no toolbar. What shares their row there, such as the mark of the first run, is centered at y = 26 too. Keep native close, minimize, zoom and hover behavior. Empty space in the top row, Now playing header, first-run header and mini title/art region drags the window. Exclude controls, selectable text, folder drop targets and the traffic lights from hit testing for window drag.

| Width | Sidebar S | Panel P | Gap G | Corner | Toolbar T | Footer F |
|---|---:|---:|---:|---:|---:|---:|
| 900–975 | 165 | 232 | 8 | 21 | 56 | 88 |
| 976–1130 | 181 | 255 | 10 | 21 | 62 | 102 |
| 1131–1499 | clamp(200, .166W, 244) | clamp(282, .24W, 368) | 12 | 24 | 62 | 102 |
| ≥1500 | 244 | clamp(282, .24W, 368) | 16 | 28 | 70 | 114 |

At H ≤ 750, override T/F to 54/86 regardless of width. The sidebar switch sets S to 80. Keep the native controls above the switch, center the icons in 42-wide targets and remove text labels, not their accessible names. The main region starts at (S,T), height `H − T − F`. With a panel, `M = W − S − P − 2G`; otherwise `M = W − S − G`. Dock the panel G from the right. Use the same radius on both regions. The transport spans the bottom of the window, independent of the sidebar and panel.

| Songs with queue | S | M | P | Main height | Row | Visible metadata beyond title and artist |
|---|---:|---:|---:|---:|---:|---|
| 900 × 600 | 165 | 487 | 232 | 460 | 38 | Favorite, duration |
| 1280 × 820 | 212.48 | 736.32 | 307.2 | 656 | 41 | Album, favorite, duration |
| 1728 × 1080 | 244 | 1084 | 368 | 896 | 44 | Album, year, format, favorite, duration |

Keep the source switch, column headings, player and panel controls stationary. The sidebar list, library body and queue/lyrics scroll independently. Preserve the first visible item by stable ID and its offset on resize. An album grid preserves the first visible album, not its former row number. For large libraries use a keyed lazy list/grid, shared column measurements and decoded thumbnails sized for their destinations. A clock tick updates only the transport and any changed lyric cue.

## Color

Use Material Color Utilities, Tonal Spot, contrast level 0. Downsample the cover to 64 × 64 sRGB, drop pixels outside a circular source, quantize with Celebi to at most 64 colors and take the first scored color. Feed its HCT into the scheme. Cache by artwork identity. Use the Chandelier seed before first play or when no art exists. A grey cover has no scored color; its seed is the mean of its pixels. Below an HCT chroma of 8, limit the chroma of N to 1.5, of V to 2.5 and of S to 4, and take P and T from the Chandelier seed. Only hero and stageText stay with the cover, at a chroma of up to 6, so that the photograph ends in its own grey. Never sample a list thumbnail to recolor the window on hover. `library.js` contains the exact offline samples in `[seed, dark, light]` order; the `roles` array gives the array indices.

N = neutral, V = neutral variant, P = primary, S = secondary, T = tertiary. The numbers are palette tones, dark then light. Hex values are the Chandelier example (seed `#B5B0F2`), not fixed brand colors.

| Token | Tone | Dark | Light | Use |
|---|---|---|---|---|
| shell | V10/94 | #1C1B23 | #F0ECF7 | Window, sidebar, toolbar, footer, first run |
| surface | N5/99 | #111016 | #FFFBFF | Library, grid, mixer, dialog field, mini preview matte |
| raised | V17/90 | #2A2931 | #E5E1EC | Search, quiet actions, quality chip, missing art, inactive rails |
| popup | V20/98 | #312F38 | #FCF8FF | Menus, dialogs |
| ink | N94/10 | #F0ECF4 | #1C1B20 | Primary text, titles, selected row text |
| text | V80/32 | #C8C5D0 | #4C4A53 | Body, secondary metadata, normal icons and times |
| muted | V68/41 | #A7A4AF | #616069 | Column labels, numbers, shortcut, grip, hint, axes |
| line | V24/87 | #393841 | #DCD8E3 | Dividers, zero line, menu border |
| primary | P80/40 | #C5C0FF | #5C5891 | Playing text/bars, logo, focus, wave, volume, skip, play all, bands |
| onPrimary | P20/100 | #2D2960 | #FFFFFF | Glyphs and labels on primary |
| accent | T85/40 | #FAC6DE | #7B5267 | Play/pause fill, Shuffle action, saved hearts, preamp |
| onAccent | T20/100 | #472538 | #FFFFFF | Glyphs and labels on accent |
| tonal | P30/90 | #444078 | #E3DFFF | Active navigation, enabled shuffle/repeat, sync, panel tool |
| onTonal | P90/20 | #E3DFFF | #2D2960 | Text and glyphs on tonal |
| select | S24/92 | #39374B | #EAE5FF | Selected rows |
| dock | S14/96 | #232234 | #F6F2FF | Queue/lyrics background, end of album wash |
| hero | P22/87 | #322E64 | #DAD6FF | Record side, mini window, start of album wash |
| stage | S10/97 | #1B1A2C | #F9F5FF | Full-window reading side |
| stageText | P92/16 | #EAE5FF | #242057 | Player text, seek and time, album heading |
| stageSub | S80/38 | #C7C4DC | #59576C | Album facts, inactive lyrics |
| stageBtn | S21/90 | #323044 | #E4DFF9 | Quiet player tools, inactive tabs |
| stageAlt | P80/36 | #C5C0FF | #524E87 | Current lyric, cookie edge, album artist |
| stageAccent | T85/40 | #FAC6DE | #7B5267 | Saved heart on the record side |

For the JMSN seed `#75A6C6`, hero is `#003951 / #B3E0FF`, stage `#0A1D28 / #F0F7FF`, stageText `#D2ECFF / #002B3F`, stageAlt `#92CEF5 / #105B7D`, primary `#92CEF5 / #206487`, accent `#DACEF7 / #62597C`. For no service use seed `#F74400` locally: hero `#5B2313 / #FFCFC3`, dock `#361D16 / #FFF1ED`, primary `#FFB5A0 / #8F4B38`, accent `#E7D39A / #6C5D2F`.

Over the photograph only, active tab = `#F4F1FF` with `#231F43` text; inactive and close = `#1B1A2C` at 85% with white text. These are fixed contrast pairs in both themes. In reading mode switch back to the generated roles. All other layered fills are flat alpha composites. No live blur or moving background.

## Type and shapes

Use `gflex_variable.ttf` (Google Sans Flex) for words and `genre_variable.ttf` (Roboto Flex) for tabular numbers, times, quality, counts, facts and EQ labels. Use the actual installed axes: Google Sans Flex exposes `wght`, `wdth`, `ROND`, `slnt`, `GRAD`; the supplied file has no variable `opsz`. Set `slnt=0`, `GRAD=0`, no synthetic optical sizing. Roboto Flex here exposes `wght`, `wdth`, `GRAD`; use width 100 and grade 0. The `GRAD` of Google Sans Flex starts at 0, so small type can't be made lighter with it in the dark theme, and +12 in the light theme is not worth a second set of typefaces. Enable `tnum` for figures. Preserve tag case, punctuation and scripts. Separate multiple artists with comma-space. Fall back to system fonts for missing glyphs.

| Style | Size / line height | wght | wdth / ROND | Tracking |
|---|---|---:|---|---|
| Wordmark | 20 / 1.12 | 740 | 112 / 100 | −.045em |
| Section | 38 / 1.12 | 755 | 112 / 100 | −.035em |
| Album heading | clamp(34, .057M, 76) / 1.12 | 755 | 112 / 100 | −.035em |
| First run | clamp(46, .051W, 85) / 1.02 | 755 | 112 / 100 | −.05em |
| Full song title | clamp(32, .036W, 68) / 1.12 | 770 | 112 / 100 | −.035em |
| Queue cover title | clamp(22, .086P, 30) / 1.12 | 770 | 112 / 100 | −.03em |
| Up next / dialog title | 17 / 23, line height 1.12 | 755 | 112 / 100 | −.02em |
| Navigation / selected | 15 / 1.35 | 520 / 690 | 100 / 55 | 0 |
| Sidebar heading / playlist | 13 / 14, line height 1.35 | 600 / 520 | 100 / 55 | 0 |
| Action / tab / menu | 14 / 13 / 14, line height 1.35 | 650 / 580 / 510 | 100 / 55 | 0 |
| Search / body | 14 / 1.35 | 450 | 100 / 55 | 0 |
| Column header | 12.5 / 1.35 | 575 | 100 / 55 | 0 |
| Row title / playing / other text | 14 / 1.35 | 585 / 740 / 440 | 100 / 55 | 0 |
| Album grid title / artist | 15.5 / 14, line height 1.35 | 665 / 450 | 95 / 70; 100 / 55 | −.01em / 0 |
| Artist / initials / album monogram | 14/18 / 16 / 18 | 585 / 650 / 665 | 100 / 55 | 0 |
| Empty title / note, complete name in a tip | 17 / 14/19 | 630 / 450 | 100 / 55 | 0 |
| Empty queue or lyrics | 16/22 | 520 | 100 / 55 | 0 |
| Queue item / artist | 14 / 13, line height 1.26 | 630 / 450 | 100 / 55 | 0 |
| Footer title / artist | 17 / 14, line height 1.26 | 680 / 450 | 100 / 55 | −.02em / 0 |
| Lyrics / current cue | clamp(24, .0246W, 54) / 1.23 | 560 / 780 | 100 / 92 | −.022em |
| Row figures / small time / EQ | 13 / 12 / 14, line height 1.35 | 440 / 450 / 550 | Roboto Flex | 0 |
| Quality | 11.5 / 1 | 550 | Roboto Flex | .01em |
| File facts in a dialog | 14/19 | 440 | Roboto Flex | 0 |

Use a 24-unit icon viewport with 2-unit round strokes and joins. Filled transport marks have rounded ends; use the local paths in `icons.js`. Buttons use Material pill ends unless specified. Shape the round source with `MaterialShapes.Cookie12Sided` or the reference unit-box mask: center (.5,.5), radius `.479 + .021 cos(12θ)`. Draw it behind the image, not over the artwork. The first-run cluster also uses a rotated pill and softened squares. Cache outlines by shape and size. No spinning artwork.

## Library and navigation

- Sidebar: 13 horizontal inset; 48-high brand row with 29 mark, 8 gap and 22 leading inset. Section labels sit in 36-high rows. Navigation targets are 41 high, 2 apart, with 15 inset, 21 icon and 14 gap. Playlists use 40-high rows, 26 art, 12 gap. Leave 21 before the playlist heading. Pin This Mac and Settings at the bottom. At W ≤ 1130 use 10 inset, 18 wordmark and 10 icon gap. At W ≤ 975 use 16 wordmark, 14 labels and 37 rows. At H ≤ 750 use 37 brand, 31 headings and 36 rows without gaps; at H ≤ 645 use 32 rows.
- Toolbar: 38-square targets, 5 gaps. Back and Forward use in-app history; disable at the ends. Search is `min(.33W,440) × 38`, 15 inset, 20 icon and 10 gap. Hide the shortcut as soon as the field has text. Match title, artist and album across the library, ignoring case. Keep query editing separate from transport shortcuts. The right tools are Equalizer, Mini player, a 1 × 20 divider, side panel and Now playing.
- This Mac lists local folders and Add music folder. Use the same picker as first run. Only show configured sources. A future Navidrome or Jellyfin connection goes in this menu beside This Mac, with its server name and check mark. Do not ship disabled server actions or merge unrelated libraries. Playlists belong to the active source.
- Library heading: height 82, left/right inset 27/20, gap 8. Count follows the title with 6 extra leading space. Play all and Shuffle are 38-high pills with 17 inset and 18 icons. At W ≥ 1500 use height 96, inset 32/24 and 43 type. At H ≤ 750 use height 66. At M ≤ 690 use height as above, 20/13 inset, 33 type and 12 button inset. Hide count at M ≤ 584; at M ≤ 474 use 28 type and icon-only Shuffle.
- The playlist plus opens a name field. Require nonblank text, maximum 64 characters. A new playlist can start empty, with the selected songs or with the current queue. Show the first item as its cover, or the queue glyph when empty. The Settings menu holds appearance, equalizer and folder access.

### Songs

Use one shared grid for the pinned 34 header and body, 5 gap below the header. The 9 after the last row scroll with it. The body reaches the bottom of the surface, where a cut row tells that there is more; only the keyboard lead keeps the 9 clear. Inset the table 12 horizontally, 16 at W ≥ 1500, 8 at M ≤ 584. The bottom of the header is a 1 px line at 72%. Row heights are 41, 44 at W ≥ 1500, or 38 at H ≤ 750. Allocate columns in this order:

| Column | Width | Rule |
|---|---:|---|
| Number / play | 40 | 48 on wide windows, 32 at M ≤ 690, never less than 16 and 8 per digit of the last row |
| Title including art | 1.53 shares | 1.55 at M ≤ 690; 30 art, radius 6, 11 gap |
| Artist | 1 share | Never hide |
| Album | 1.16 shares | Hide at M ≤ 584 |
| Year | 64 | Hide at M ≤ 845 |
| Format | 104 | Hide at M ≤ 985 |
| Favorite | 34 | 28 at M ≤ 690 |
| Duration | 47 | Right align with 4 inset; 41 at M ≤ 690 |
| More | 30 | 25 at M ≤ 690 |

Divide the space left after fixed columns among visible shares. Keep 14 trailing space in text columns. At M ≤ 690 use 10 trailing, 8 art gap and 13.5 type; M ≤ 584 uses 28 art. Wide windows use 32 art. Ellipsize to one line, expose the complete value to accessibility and after 400 ms of hover in a tip of 14/19, at most 340 wide. Do not marquee. Use the album's art when a file has none; otherwise use a 16 album glyph in muted on raised. Never substitute a different album.

In the light theme every cover with corners has a 1 line of ink at 12% inside its edge, round ones and thumbnails too. Otherwise white artwork has no end on the surface.

| Row state | Appearance and action |
|---|---|
| Rest | Title ink, artist/album/time text, number muted. Reserve the heart and More columns even when hidden. |
| Hover | Ink at 8%, radius 9. Replace number with Play or Pause. Reveal empty heart and More. No change to selection. |
| Playing | Four primary bars, widths 2.5, gap 2, heights 8/15/11/5. Primary text and heavier title. Keep the playing identity when paused; hover offers Play. |
| Selected | Select fill and ink text. Join neighbors with 3 inner corners, 9 outer corners. Playing bars and title retain primary. In the light theme add a 3-wide primary bar 4 inside the leading edge, inset 8 at both ends of the range and continuous across neighbors. |
| Keyboard lead | Inset 1.5 primary outline on the lead row. A focused child gets its own 2 outline. Right-click within a selection keeps the range. |
| Favorite | Filled accent heart, always visible. Unfilled heart appears on hover or keyboard focus. Toggle without playing or selecting. |
| Sorted | Primary header and a 14 arrow 4 behind it, up for ascending, down for descending. First activation sorts ascending, next reverses. Compare times and track numbers numerically. Equal values retain source order. |
| Empty | Center an ink title of 17/630; remove Play all and Shuffle. A search says “No matches for ‘…’” with a 38-high Clear search 12 below. Favorites say “No favorites yet” and, 6 below, “Use the heart beside a song”. Anything else says “No songs here”. Search remains editable. |

The opening example shows hover on Ribbon In the Sea, playback on Chandelier, and a range from Answer to step out! with the lead on the latter. The hover example yields to the pointer. Click selects, Command-click toggles, Shift-click spans from the anchor. A double-click or click on the play column starts that file. Play all replaces the queue with the visible order. Shuffle starts a randomized order. View options controls preferred Album, Year and Format visibility; narrow layouts can still suppress them.

### Albums and album detail

Use a scrolling grid with 26 horizontal inset, 4 top, 24 bottom, 18 horizontal and 24 vertical gaps. For minimum tile width `b`, columns = `max(1, floor((M − 52 + 18)/(b + 18)))`. Divide the available width evenly. Use b = 172, 204 on wide windows, 132 in compact grid mode. Default is five across at 1280. Art is square with 16 corners. Place the title 10 below it and artist 2 below the title. In compact mode the title takes up to two 20-high lines, and every tile keeps the room for both. Sort by library order, album, artist or year. Hover raises corner radius to 30, darkens the art 12%, turns the line inside its edge to primary at 40% and colors the title primary. Click opens detail. When a name is cut, hover and keyboard focus on the tile bring up the complete one after 400 ms.

At M ≤ 584 and H ≤ 645 use 20 inset and 12 gaps both ways with b = 132, or 100 in compact mode, the title 6 below the art at 14/18 and the artist at 13/16. That gives three 141 squares in two complete rows at 900 × 600.

An album without art is a raised square with a disc of 36% of its width in muted, and one or two initials of its title 14 from the lower left. Artists have a 42 circle in rows of 66: a cover, or one or two initials in onTonal on tonal. The name follows 12 behind it, on up to two 18-high lines.

Album detail uses one 110° transition from that album's hero to dock. Inset `clamp(22,.032M,46)`, art `clamp(170,min(.24M,.31H),320)` square with radius 18, gap `clamp(22,.03M,42)`. Artist link 18/650 stageAlt, heading up to two lines, year/count/duration 14 stageSub, then 29 gap to actions. At M ≤ 670 use 18 inset, .26M art, 16 gap, title 30 and icon-only Shuffle. At H ≤ 750 reduce vertical inset to 19 and action gap to 16.

Below the header leave 12, then use track numbers from the tags. Album and year are already in the header. Use 48-high rows (42 at H ≤ 750), number 64, title/artist 1.6:1, format 140, favorite 34, time 47 and More 50. At M ≤ 690 omit format; the other columns keep their widths. The sample contains two matching copies of soulless. Keep both in Songs. In album detail, group matching album, track, title, codec, rate, bits and duration; count the song once, keep the original track number and expose a file picker beside the title. Different encodings remain distinct. The four available songs total 8:38.

## Playback

The footer uses equal outside columns around a centered `min(.42W,720)` block. Insets 22, gaps 22. At W ≤ 1130 use .40W, 16 inset and 13 gaps; at W ≤ 975 use .37W and 9 gaps. Cover 62 square, radius 14, 14 to title/artist and heart. Use 54 art at W ≤ 1130 and 68 at W ≥ 1500. Hover darkens it and shows Expand. Click the art or toolbar expand icon to open Now playing.

- Transport order: Shuffle, Previous, Play/Pause, Next, Repeat. Use 36 targets for the flanking toggles with 10 outside margins, 5 gaps, skip pills 59 × 41 and center 78 × 45. At W ≤ 975 use 50 × 36 and 68 × 40. Play is a full pill; during playback the pause button has 15 corners. Skip stays primary, play/pause stays accent. Enabled toggles use tonal and a 4 primary dot, centered 8 above the bottom edge, or 5 in targets below 48 where the icon reaches further down. The outline inside the edge belongs to keyboard focus alone. Previous restarts after 3 seconds; otherwise return to play history. Repeat cycles the queue. At the end without repeat, stop on the last frame. With nothing to play, all five are disabled, Play instead of Pause, and seek bar and times are gone; the buttons stay where they are.
- Seek sits 7 below the buttons, 3 in short windows. Use 32-wide tabular times, 12 gaps, 22-high hit area. Draw the played portion in primary: 4 stroke, 26 wavelength, ±3 amplitude. From each center crossing alternate quadratic half-waves of width 13 with control points at (6.5, ±6). Clip at the true position. Thumb 12, 15 on hover. Begin the remaining 4-high track 10 beyond the thumb center, same color at 26%, with a 3 end dot. Clamp to the endpoints. Click to seek; dragging previews continuously. Under the pointer show the time there, 12/450 on popup with 8 horizontal and 5 vertical padding, centered on the pointer and 8 above the 15 thumb. On pause replace the wave with a straight segment.
- Audio group: 25-high raised quality pill, inset 10, 14 waveform icon, 6 gap. Show codec, known bit depth and sample rate in kHz, e.g. `FLAC 16/44.1`. Omit unknown depth, hide the chip for unknown format. Click for song info. Volume uses a 36 mute target and `clamp(64,.068W,118)` track, 56 at W ≤ 975. Track 5 high, thumb 11, 24 hit height. Mute remembers the last nonzero value. Output opens a checked list of system default and available devices. If a route disappears, return to system default.

### Side panel

Queue and Lyrics are mutually exclusive. Keep one position for each. Close hides the panel, not the player. Tabs are 32 high, inset 16, 3 gap, outer corners 24 and adjoining corners 7; the selected tab is a pill. Top inset 14, horizontal 15. Close is 32 square. Below 269 panel width use 10 insets and 12 tab padding.

Queue art height = `min(.98P,.44 × panel height)`, rounded so that the rows start on a whole px, center crop at 50%/40%. Blend the bottom into dock: 0% opacity through 40% height, 16% at 54%, 93% at 80%, opaque at 98%. Inset title 20 left and 12 bottom, artist 15. Up next occupies 48. Rows are 52 high, radius 12, 38 art with 7 corners, 11 gap, two lines, 12 time and a 17 grip. At W ≥ 1500 use 60 rows and 43 art. Below P = 269 omit time, use 33 art, 8 gap, 41 heading and 49 rows (52 at H ≤ 645). A row starts that queue entry; it does not select a library row. An empty queue says “The queue is empty” in the middle of the room for its rows, in stageSub.

Lyrics mode uses a 136 header. Put the 54 cover 18 from the left and 14 from the bottom; start the two-line identity at x = 84. Lyrics have 20 horizontal inset, 19 type and 11 vertical padding per cue. Center the active cue. Fade only the first and last 17% of the viewport, and never the active line, wherever a person scrolled it to. A cue under the pointer keeps its weight and color and gets stageText at 8% behind it, radius 10, 12 beyond the text at both sides. The Synced button sits 14 above the bottom. Scrolling releases centering without interrupting playback; Follow lyrics restores it. A cue click seeks to its start and resumes following. With no lyric data show “No lyrics for this song” and omit sync controls.

### Now playing

Use the whole content area. No sidebar or duplicate footer. Split at .47W. Both header rows are `clamp(72,.10H,104)` high, 68 if H ≤ 750. Right and left action baselines align. Let `E = clamp(32,.04W,82)`; inset the record controls E on each side and the reading column 1.12E left, E right. The Library button returns to the prior view.

- Square artwork fills the left width and upper .69H, centered crop. Blend from clear at 48% of that image to hero at 88%. A circular source instead sits centered in the height left between header and controls, with 4% H bottom clearance. Cookie diameter = `min(.94 × available height, .78 × left width)`; photo diameter = `min(.82 × available height, .68 × left width)`. Do not enlarge a round picture to fill square corners.
- Song and artist gap 5, artist `clamp(18,.0163W,28)`. Heart and More targets 48, gap 10. Leave `clamp(20,.033H,46)` to seek. Scale the wave vertically by 1.25, thumb 15, track 5. Times are 14 below the line, quality centered between them if known. Leave `clamp(25,.044H,57)` before transport. Buttons divide the remaining width in ratios 1:1.6:2.2:1.6:1, with 7 gaps. Height `clamp(52,.08H,82)`, pause radius 22. Bottom inset .05H. At H ≤ 750 use 2% cover clearance, 40 action targets, gaps 12/20 and .04H bottom inset.
- The other header holds 40-high tabs, output and mini player. Output collapses to its icon at W ≤ 1130. Bottom row shares transport height and bottom inset. Volume width `clamp(100,.10W,180)`. Full queue rows use `clamp(64,.09H,84)`, 50 art and 20/16 text. Lyrics have `clamp(13,.022H,28)` vertical padding on each side. Balance wraps inside a cue. Resting text mixes stageSub into stage at 70% dark or 82% light. Current cue uses stageAlt and weight 780. Leave enough scroll padding for the first and last cue to reach center.

## Equalizer

Use the full library well, not a modal sheet. Inset `clamp(20,.033M,50)`. Header `clamp(76,.12H,110)`. Power switch 50 × 30 with 4 inset and 22 thumb. On: primary track and checked onPrimary thumb at right. Off: raised track, muted thumb at left. The word stands 12 before the track, outside of everything that reacts to the pointer. Preserve settings, disable sliders and draw the mixer at 45%. Preset selector 170 × 38 minimum, radius 12. Reset chooses Flat.

Reserve 44 for scale labels. Start the mixer `clamp(26,.06H,78)` below presets. The preamp receives 1.5 shares, each band 1. Put a divider between preamp and bands. Reserve 46 above and below the rails for gain and frequency. Rules at +12, +6, 0, −6 and −12 dB, 1 px; use line at zero, ink at 8% elsewhere. Rails are 12 wide. Fill only the distance from zero to gain. Thumb 34 × 18, radius 6, 3 surface clearance and a centered 17 × 2 notch. Preamp uses accent; frequency bands use primary. Hit width up to 44. Where a share is less than 44, give the preamp 64 with the divider at its end, split the rest equally, and use 26 × 18 thumbs with 13 × 2 notches. Position from top = `(12 − gain)/24`. Drag or use arrows in 1 dB steps. Double-click resets one control to 0. Any manual edit selects Custom. Bypass never erases a custom setting.

| Preset, dB | Preamp | 31 | 62 | 125 | 250 | 500 | 1k | 2k | 4k | 8k | 16k |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| Flat | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Bass boost | −5 | 5 | 4 | 3 | 1 | 0 | 0 | 0 | 0 | 0 | 0 |
| Acoustic | −3 | 2 | 3 | 2 | 0 | −1 | 1 | 3 | 4 | 3 | 2 |
| Rock | −4 | 4 | 3 | 1 | −1 | −2 | 0 | 2 | 3 | 4 | 4 |
| Vocal | −4 | −2 | −1 | 0 | 2 | 3 | 4 | 3 | 1 | 0 | −1 |

## First run and mini window

**First run.** With no library, omit the disabled player. Use a 72 header, then center two equal columns in `H − 112`, together `min(.84W,1480)` wide, the illustration at their right edge. “Add a folder from this Mac.” and “Your files stay where they are.” are two lines. Body width ≤ 370, type `clamp(16,.014W,22)` at 1.48, margins 23/34. Choose folder is 54 high with 26 inset, 23 icon and 17 label. The 14 drop hint follows 16 below.

The static cover cluster fits a square of side `min(.43W,.74H,660)`. Relative to that square, the 70 × 38% pill starts at (14%,29%) and rotates −42°. Place the 25% cookie at (4%,3%), 20% circle at (80%,48%), 24% soft arch at (61%,74%) and 20% soft square at (4%,77%). These are the supplied sample covers, not a claim that the folder was read. A folder drag outlines the window 3 dashed primary, inset 20. Drop and Choose folder use the same native permission flow. Cancel leaves the view untouched. Reject individual files here. In the native app, keep the chooser available on denial or no playable files, and name the affected folder in the error.

**Mini.** The window is 408 × 148. Its corners are those of the system's windows; the 22 in the PNG and the matte around it are not drawn. Art fills the first 126 × 148, crop at 33%/50%; keep the lights over it. Inset the rest 15 horizontally, 12 top, 8 bottom. Title/artist 16/13, favorite and restore targets 30, skip 48 × 34, pause 62 × 38 radius 12. Use the same seek geometry with 11 times and 8 gaps. Keep the playback session, queue, volume and previous window bounds on entry and return. Mini has no separate copy of the queue.

## Input and state

State precedence: disabled, pressed, keyboard focus, selection, hover, rest. The playing marker and saved heart are independent. General buttons use 36 targets with 20 icons, or 38 for toolbar actions. Hover adds 9% foreground; pressed darkens by 9%. Disabled controls use 40% opacity and do not take focus. A 2 primary outline sits inside focused controls; on sliders draw it 3 outside the thumb. The search field uses an inset 2 primary ring. Selected tabs use primary/onPrimary except over art. The unselected tab, panel close and unfilled heart use quiet surfaces. Show names for icon-only controls on hover and to accessibility. Such a tip stays 8 inside the window and 6 clear of the controls next to its own, the panel tabs and the actions of a heading: it moves sideways first, then up over the edge of its own control. Announce the current song, selection count, gain in dB and seek position, not each clock tick.

| macOS | Action |
|---|---|
| Command-K | Focus and select library search |
| Command-A | Select visible result set; normal text selection in inputs |
| Up, Down, Home, End | Move the lead to a neighbor or end of the list; Shift extends |
| Return | Play the lead row or activate the focused control |
| Space | Play/pause; activate a focused button instead |
| Left / Right | Seek −5 / +5 seconds, bounded by start and end |
| Command-Left / Right | Previous / next song |
| Command-J / Command-L | Toggle side panel / show lyrics |
| Command-E | Equalizer |
| Command-M in the mock | Toggle mini player. In the native Mac app reserve Command-M for Minimize and use Command-Shift-M for mini. |
| Escape | Dismiss the top menu or dialog, clear a query, return from a player window, clear selection or close the panel, in that order |
| Tab / Shift-Tab | Traverse actions in visual groups; use arrows within a list, menu or range |

Use Control in place of Command on Windows and Linux. Let text fields, native menus and focused sliders consume their own keys before handling playback shortcuts.

**Menus.** Anchor to the button or pointer, flip above if necessary and clamp 8 inside the window. Width 190–340, inset 6, radius 16, 1 line border. Items have 9 × 12 padding and 10 corners. Mark the current preset, device and visible columns with a check. A menu with checks is 240 wide and keeps 20 for them in every row. System default names the device behind it in a second line, 12/16 in muted, while it is checked. Separate groups with a 1 line, 4 above and below. Dialog width ≤ 380, padding 24, 16 corners, scrim `#08071572`. Escape and outside click dismiss menus. Do not close a menu merely because the pointer moves toward a submenu.

- Song context menu or More: Play next, Add to queue, Add to playlist. For one file add a group of Go to album, Go to artist and favorite toggle, and one of Song info and Show in Finder, where available. In a playlist add Remove from playlist. A multi-selection acts once, in visual order. Never delete source files.
- Song info has artist, album and year on one line of 14/19, the genre on one of its own, and “FLAC · 16 bit · 44.1 kHz” 4 below. The path follows after 12 on one line of 12/16, where folders from the middle give way before the name of the file does.
- Album More acts on the track order. Queue More offers Save as playlist and Clear up next; clearing it does not stop the current song. A queued entry offers Play now and Remove from queue. Audio quality opens the current file's metadata. Output only changes the destination.
- Dragging a selected row carries the whole selection. Dragging an unselected row carries that row alone. Dropping on a playlist adds the files, without a second copy of the same ID. Inside the queue, drag the grip or row to move an occurrence, not every copy of a song. Show a 2 primary insertion line above or below the midpoint. Over the queue the label of the drag leaves the pointer and ends 12 left of the panel, centered on that line, so that it covers neither the line nor the rows. Dropping on the free end appends. An outside drop or Escape cancels. Keep play order and library sort independent.

## Motion and rendering

These are native timing targets. The HTML switches whole views immediately so that entry hashes can be inspected at a stable layout. The wave and playback cues run only with an active, visible player.

| Change | Timing | Property |
|---|---|---|
| Hover, focus, checked state | 140 ms | Fill and foreground only |
| Thumb hover | 130 ms | Diameter 12 ↔ 15 |
| Album hover | 200 ms | Corner 16 ↔ 30 |
| Play/pause | 220 ms | Morph pill to the specified rounded rectangle; center stays fixed |
| Open or close panel | 220 ms | Slide panel 16 and fade. Measure final column set once, no per-frame relayout of the table. |
| New song or expanded player | 280 ms | Crossfade artwork and role colors; keep the title and controls anchored |
| Lyric advance | 240 ms | Scroll the cue to center and change text color/weight. Manual input cancels the scroll. |
| Seek wave | 1600 ms per 26 px, linear | Translate the clipped path one wavelength toward the leading edge |

Use `cubic-bezier(.2,0,0,1)` except for the linear wave. Pointer dragging and key repeats follow input directly. With reduced motion, change states without interpolation and keep a static wave during play. No pulse on the bars, artwork or buttons. Cache color extraction, masks and any static art composite. Stop the frame callback when paused, minimized, hidden or occluded. Do not run a second player clock for mini or for hidden views. On return, sample the playback engine, find the active cue and resume only if playing. When idle, schedule no repeating visual work.
