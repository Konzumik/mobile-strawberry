<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/hero-dark.png">
    <img src="docs/hero-light.png" alt="Mobile Strawberry — the now playing screen and a Strawberry playlist on an Android phone" width="100%">
  </picture>
</p>

**English** · [Русский](README.ru.md)

Built with [Claude Code](https://claude.com/claude-code) — Anthropic's AI coding agent is my pair programmer on this project.

# Mobile Strawberry

An Android music player for your own music collection that looks like
[Strawberry Music Player](https://github.com/strawberrymusicplayer/strawberry) and takes your playlists, tags,
play counts and lyrics from Strawberry on your PC.

The interface is in English, with a Russian translation that follows the phone's language.

> **This is not an official Strawberry project.** Strawberry is made by
> [Jonas Kvinge](https://github.com/jonaski) and its contributors, originally forked from Clementine in 2018. The look
> follows Strawberry's desktop interface, and the strawberry and the icons are Strawberry's own. Huge respect to
> Strawberry: I wanted the same player in my pocket, so I made this. If you like it,
> [support Strawberry](https://github.com/sponsors/jonaski).

## What it does

- **Strawberry on the phone**: playlists, tags, play counts and synced lyrics come from Strawberry's database. Tracks
  are matched to the files on the phone by their path in your music folder, then by title and artist.
- **Tabs**: Context (now playing), Collection, Queue, Playlists, Files, and **Coda**.
- **Coda**: a port of my terminal visualizer [coda](https://github.com/konzumik/coda): a spectrum that matches what
  you actually hear, colored with a palette taken from the cover.
- **Lyrics**: a `.lrc` file next to the track → synced lyrics from Strawberry → [LRCLIB](https://lrclib.net) → plain
  text.
- **Widgets**: a 4×1 bar, a 2×2 cover and a 4×2 now-playing card, tinted with the cover colors.
- Picks up where you left off: the queue, track, position, shuffle and repeat are restored after a restart, and play
  from headphones or a widget resumes them.
- **Colors**: Strawberry red by default, Material You from your wallpaper (Android 12+), colors from the album cover of
  the playing track, or your own accent from a color picker. Only the colors change: the layout, the icons and the
  strawberry stay Strawberry's, and text keeps readable contrast with any accent.
- Custom background image, list transparency, a mini visualizer.

Two builds from the same code: one for Android 13+ and an `-android8` one for Android 8–12.

## Build

Needs JDK 17+ and the Android SDK (`local.properties` → `sdk.dir`).

```sh
./gradlew dist                   # → dist/MobileStrawberry-<version>.apk and dist/MobileStrawberry-<version>-android8.apk
adb install -r dist/MobileStrawberry-<version>.apk
```

Release builds are signed with your debug key.

## Getting music and playlists onto the phone

For now over a cable (the phone connected with adb):

```sh
tools/mobstraw-sync.py --list              # playlists and their sizes
tools/mobstraw-sync.py Chill "Road trip"   # push the music of these playlists
tools/mobstraw-sync.py --only-json         # update only playlists, counters and lyrics
tools/mobstraw-sync.py -s SERIAL Chill     # if several phones are connected
tools/mobstraw-sync-library.py --go        # push the whole library (without --go: dry run)
```

Files go to `/sdcard/Music` with the same folder layout as your music folder on the PC (the XDG Music folder; use
`--music DIR` or `MOBSTRAW_MUSIC` for another one). Strawberry's database is read from a copy; the original is never
touched, and nothing is ever deleted on the phone.

## License

GPL-3.0, because the icons in `app/src/main/res/drawable-nodpi` come from Strawberry (GPL-3.0).
