# Automation intents

PixelPlayer accepts playback commands from automation apps such as Tasker, Automate and
MacroDroid. The commands are broadcasts to a receiver in the app.

## Turn it on

Automation is off by default. Turn on **Settings → Playback → Allow automation apps**. While it
is off, PixelPlayer ignores every command. While it is on, any app on the device can send these
commands, so only turn it on if you use an automation app.

## Sending a command

Send a **broadcast** with:

| Field   | Value |
|---------|-------|
| Action  | one of the actions below |
| Package | `com.pixel.player` (debug builds: `com.pixel.player.debug`) |
| Extras  | as listed for the action |

The package is required: Android does not deliver broadcasts to an app's receivers unless the
sender names the app.

Extras may be sent as their own type or as text: `minutes:30` and `shuffle:true` both work, and
so does an album called `1989`. A command with an unknown action, a missing extra or a value out
of range is ignored.

Commands run in the order they were sent, so one task can start a playlist and then set the sleep
timer. A command that starts something else to play, pauses or toggles playback replaces an
earlier one that has not started playing yet.

### Playback

| Action | Extras | What it does |
|--------|--------|--------------|
| `com.pixel.player.automation.PLAY` | – | Plays the current or last queue. With no queue, shuffles the library. |
| `com.pixel.player.automation.PAUSE` | – | Pauses. |
| `com.pixel.player.automation.TOGGLE_PLAYBACK` | – | Pauses while playing, plays otherwise. |
| `com.pixel.player.automation.NEXT` | – | Skips to the next song. |
| `com.pixel.player.automation.PREVIOUS` | – | Goes to the previous song, like the Previous button. |
| `com.pixel.player.automation.SHUFFLE_ALL` | – | Plays a shuffled sample of the library, following your shuffle rules. |

### Play something

| Action | Extras | What it does |
|--------|--------|--------------|
| `com.pixel.player.automation.PLAY_PLAYLIST` | `playlist_id` or `playlist_name`, optional `shuffle` | Plays a playlist in the order its page shows. `playlist_id` wins when both are set. A name matches exactly first (ignoring case and accents), then a unique playlist starting with it. |
| `com.pixel.player.automation.PLAY_ALBUM` | `album`, optional `artist`, optional `shuffle` | Plays the album with that name. |
| `com.pixel.player.automation.PLAY_ARTIST` | `artist`, optional `shuffle` | Plays the artist's songs. |
| `com.pixel.player.automation.SMART_MIX` | `prompt`, optional `length` (1–100, default 25) | Makes a Smart Mix for the prompt, offline, and plays it. |

When nothing matches, what is playing keeps playing.

### Sleep timer

| Action | Extras | What it does |
|--------|--------|--------------|
| `com.pixel.player.automation.SLEEP_TIMER` | `minutes` (0–1440) | Stops playback after that many minutes. `0` cancels the timer. While nothing plays, the timer starts with the music, if that starts within 30 minutes. |

### Limits

Names (`playlist_id`, `playlist_name`, `album`, `artist`) are at most 200 characters, `prompt`
at most 500.

## Examples

### Tasker

Task → **Send Intent**:

- Action: `com.pixel.player.automation.PLAY_PLAYLIST`
- Extra: `playlist_name:Morning`
- Package: `com.pixel.player`
- Target: Broadcast Receiver

### adb

```sh
adb shell am broadcast -a com.pixel.player.automation.SLEEP_TIMER \
  -p com.pixel.player --ei minutes 30
adb shell am broadcast -a com.pixel.player.automation.SMART_MIX \
  -p com.pixel.player --es prompt "chill 90s rock"
```

## Starting from the background

Android limits how apps start playback from the background. PixelPlayer tries to start its
playback service in the foreground and, when Android refuses, asks the media session instead.
Commands that control what already plays (pause, next, previous) are not affected.

- **Android 12 to 16:** set PixelPlayer's battery usage to **Unrestricted** in Android's app
  settings, so that commands start playback reliably while it is closed. Without it, Android 15
  and 16 may refuse the music audio focus.
- **Android 17 and later:** Android also refuses audio focus to playback that an app started in
  the background without the user, and the battery setting does not change that. PixelPlayer then
  loads the music and shows a **Tap to play** notification that starts it. Commands work without
  the tap while PixelPlayer is open on the screen or already plays.
