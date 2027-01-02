# PixelPlayer · Windows 11 and Linux

Only the header gives up space to window buttons. Remove the 78 × 52 traffic-light slot. Keep [SPEC](SPEC.md) and [MOTION](MOTION.md), including `(S,T)` for the well, centred transport and `.47W` split. All sizes in dp inside the frame unless marked px.

## Who draws the frame

**Windows 11.** Extend `shell` (Now playing: `stage`; mini: `hero`) behind native [caption buttons](https://learn.microsoft.com/en-us/windows/apps/design/basics/titlebar-design#caption-controls-minimize-maximize-restore-close). No title strip. Flush top right: Minimise, Maximise/Restore, Close. Assume adjoining 46 × 48 targets; measured native bounds win. Mini: Minimise and Close only, 46 × 32, no Snap.

- Custom drawing: 10 dp Segoe Fluent Chrome glyphs, `ink` on `shell`, `stageText` elsewhere, inactive 60%. Clear rectangles; hover/press add 9/14% foreground. Close instead uses system red (`#C42B1C` at 100/90%) with white. Native names and actions; no pill, spring or app tooltip.
- Keep resizable frame styles. `DwmDefWindowProc` first; custom `WM_NCHITTEST` returns `HTMINBUTTON`, **`HTMAXBUTTON` over the entire middle target**, `HTCLOSE`. Forward non-client hover, leave and clicks. Windows owns [Snap Layouts](https://learn.microsoft.com/en-us/windows/apps/desktop/modernize/ui/apply-snap-layout-menu) on hover and `Win+Z`. Keep the 900 × 600 minimum; not every zone fits.
- [DWM](https://learn.microsoft.com/en-us/windows/apps/desktop/modernize/ui/apply-rounded-corners) owns border, 8-radius corners, shadow and snapped edges. Maximised: work area, square, no resize gutter, Restore glyph, unchanged insets; Close hits the top-right pixel. Without a system frame: square, 1 physical px `line` inside, no shadow.

**Linux.** On Wayland prefer client decoration for GNOME, server decoration for KDE. Honour the [configured mode](https://wayland.app/protocols/xdg-decoration-unstable-v1.html); absent negotiation, draw client-side. On X11 use client decoration for GNOME, managed frame for KDE. A server frame owns buttons, resize, corners and shadow **outside** content. No duplicate buttons or reservations.

- Follow GNOME's live [gtk-decoration-layout](https://docs.gtk.org/gtk4/method.WindowControls.set_decoration_layout.html) (`org.gnome.desktop.wm.preferences button-layout`). Preserve physical sides and order around `:`, even empty groups. Fallback `:close`; `close,minimize,maximize:` puts all three left. Omit unsupported actions, including maximise in mini.
- Client targets: 36 square, 2 gaps, 6 outer inset, centred in header (mini y = 18). Swap Maximise for Restore in place. GNOME: 16 symbolic glyph on 24 circle, 12/20/28% foreground at rest/hover/press. Same foreground and inactive rules as Windows; no red Close. KDE client fallback: KWin's groups, else window menu left, minimise/maximise/close right. Breeze chevrons and cross, clear at rest, same hover/press circles, theme negative Close hover. Over art use SPEC's dark photo plate and white glyphs.
- Floating client frame: radius 12 GNOME / 6 KDE, 1 physical px `line` inside. Prefer host shadow, else black 20%, y 6, blur 18 outside input. Maximised/tiled: square, no shadow or resize on joined edges, extend outer hits to screen edges. **X11 without compositing:** opaque, square, keep the line; no shadow, transparent gutters or window fades. Switch mini atomically. Wayland always has a compositor.

Drag blank headers, wordmark and mini art/title; exclude controls, selectable text and drop targets. Use native move/resize (`HTCAPTION` and resize hits, `xdg_toplevel` with press serial, X11 `_NET_WM_MOVERESIZE`). Respect desktop double-click (normally maximise/restore) and secondary-click window menu. Keep captions above transitions, outside app Tab order. Full screen releases both groups; exit restores placement. Mini returns to prior mode, bounds and focus. Wayland chooses position.

## Fitting the header

`L` and `R` measure from each edge through its last caption target, zero if absent. Leave 12 clear on occupied sides. Examples are LTR; mirror the app, not the desktop layout.

**Library.** Centre brand in `T` at `max(usual inset,L + 12)`. Drop name, then 29 mark if crowded. Navigation starts below `T`. From `max(S,L + 12)`: sidebar switch, Back, Forward, Search, drag space, EQ, Mini, divider, Panel, Now playing, Main menu. End at `W − R − 12` (no right buttons: `W − G`). In the 80 rail replace brand with switch at x 40; if occupied, keep switch before Back.

Use 38 targets, 5 gaps, 14 extra before Search; at W ≤ 975 use 2 and 6. Divider 1 × 20 plus 7 each side. Limit SPEC search width to leave 40 draggable; hide the hint before truncating the placeholder. At 900 × 600, `T = 54`:

| Expanded sidebar | Search x | EQ through menu x | Window buttons x |
|---|---:|---:|---:|
| Windows | 291–495 | 535–750 | 762–900 |
| GNOME `:close` | 291–588 | 631–846 | 858–894 |
| GNOME left three | 291–588 | 677–892 | 6–118 |

**Now playing.** Library moves to `max(E,L + 12)`; use the photo pair over square art. Align both header centres. Tabs start at `.47W + 1.12E`; Output, Mini and Main menu end `max(E,R + 12)` from the right. Targets 40, gaps 10. Cap Output at 190. At W ≤ 1130 or under 112 available for Output, use its icon, 8 tool gaps and two 68 × 40 tabs 3 apart. If labels or group overflow, use two named 40-square tab icons. Windows at 900: tabs 463–602, tools 614–750.

**Mini.** Fixed 408 × 148, art 126 wide. Start identity at (141,12); end both lines at x `min(393,408 − R − 8)` (308 on Windows). Move Heart and Return to 30 squares centred at (156,86) and (378,86), flanking the 168-wide transport. Seek y 129. No app menu.

**First run.** Mark at `max(18,L + 12)`, centred in the 72 header. Keep Choose folder and Add server visible.

## Commands without the Mac menus

Main menu: horizontal ellipsis on Windows, three lines on Linux. Click or `F10`: SPEC `popup`, 280 wide, below and end aligned. Groups:

1. New playlist (`Ctrl+N`), Import playlist… (library only; sidebar plus still creates directly).
2. Add music folder… (`Ctrl+O`), Add server… (both also in Sources), Look for new songs (`Ctrl+R`, refresh active source).
3. Enter/Leave full screen (`F11`), Settings (`Ctrl+,`), About PixelPlayer.
4. Exit on Windows, Quit on Linux (`Ctrl+Q`).

| Keep visible here, not in Main menu | Keys or state |
|---|---|
| Sidebar, gear, history, search | `Ctrl+1`…`Ctrl+5`: Songs, Albums, Artists, Favorites, Folders. Back/Forward `Alt+Left`/`Alt+Right`. `Ctrl+F` returns to library and selects the query. |
| Toolbar, cover, panel tabs | EQ `Ctrl+E`, Mini/Return `Ctrl+Shift+M`, Panel `Ctrl+J` in library, Lyrics `Ctrl+L` in either main view. Cover opens Now playing; Library returns. |
| Transport and speaker | Previous/Next `Ctrl+Left`/`Ctrl+Right`, Play/Pause `Space`, Shuffle, Repeat off/queue/song, Mute/Unmute. |
| Moon or current song's More → Sleep timer | 15/30/45/60 minutes, End of song, Custom; show deadline and Cancel when set. |
| Settings → Playback → Volume leveling | Replace the switch with Off / By song / By album. |
| Window controls/system menu | Minimise, Maximise/Restore, Close. Close or `Alt+F4` quits even in mini. No hidden tray player. Omit Hide, Hide Others and Show All. |

**Dock:** Previous, Play/Pause, Next in Windows taskbar thumbnail buttons and System Media Transport Controls; MPRIS for GNOME Shell and Plasma. Share state and media keys while minimised. Disable skips without a song, Play without playable music.

**Shortcut only:** `Ctrl+W` quits from main but returns from mini; `Ctrl+A` selects results; `Left`/`Right` seek 5 s; `Alt+Up`/`Alt+Down` reorder. Accept `Ctrl+K` and `Ctrl+[`/`Ctrl+]` for search/history without advertising them. Ctrl-click toggles selection. Keep SPEC traversal and Esc order.

Editors, menus and sliders first. Editor context menu: Undo `Ctrl+Z`, Redo `Ctrl+Shift+Z` (also `Ctrl+Y` on Windows), Cut `Ctrl+X`, Copy `Ctrl+C`, Paste `Ctrl+V`, Select all `Ctrl+A`. No cut/copy of secrets.

Use Ctrl for Command. Empty search: `Ctrl+F`; tip: `Search library (Ctrl+F)`; menu: `Ctrl+F` end-aligned in `muted`. Localised key names, no spaces or Mac glyphs. Windows/Linux: **This PC / This device**, **Show in File Explorer / Show in File Manager**. Reserve the 36 gear; drop the source chevron before ellipsising.

## Rendering

- Keep the 10-wide overlay lane, 6-wide `muted` thumb at 60%, minimum length 32. Show on scroll/hover/drag. With Always show scrollbars, overlay scrolling off or high contrast, reserve the lane permanently for overflowing lists; never cover More or grips.
- Keep Google Sans Flex, its axes and tabular runs. Honour Windows text smoothing and Linux fontconfig hinting/antialiasing. Use greyscale rather than LCD colour fringes on transparent or transformed layers. Keep SPEC keyboard rings; don't replace them with hover.
- Windows contrast themes or Linux High Contrast override album colours. Use system window/text, button/text, highlight/highlight-text and disabled pairs, opaque plates behind text over art, no fades. Keep bars, hearts and checks. Draw a 2 contrasting inner focus ring with 1 opposing keyline, including on selection. System motion follows the desktop's animation setting.

| Scale | 100% | 125% | 150% | 200% |
|---|---:|---:|---:|---:|
| 1 dp rule / 2 dp ring, physical px | 1 / 2 | 1 / 3 | 2 / 3 | 2 / 4 |
| 138 dp caption group, physical px | 138 | 173 | 207 | 276 |

Use the window's effective scale once. Round shared edges from one origin (captions from their outer edge), halves up; subtract neighbours for widths. Snap frame, hit bounds, pane seams, table columns, row and art edges, baselines, rules and resting rails. Centre odd-pixel strokes on half pixels, even on integers. Keep shaped advances, curves, motion and seek fractions continuous. On monitor change remeasure and rerasterise without animation; preserve scroll anchors and playback.

**Icons.** `src/main/icon/icon-{windows,linux}.svg` and matching 1024 px PNGs use the original sticker without the Mac tile, 100 px margin or cast shadow. Windows has a narrow offset backing; Linux a deeper [lower edge](https://developer.gnome.org/hig/guidelines/app-icons.html). Render each [ICO size](https://learn.microsoft.com/en-us/windows/apps/design/iconography/app-icon-construction#icon-scaling) directly with 32-bit alpha: **16, 20, 24, 30, 32, 36, 40, 48, 64, 96, 128, 256 px**. Install the Linux SVG in `hicolor/scalable/apps` under the desktop ID.
