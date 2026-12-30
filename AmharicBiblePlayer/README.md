# Amharic Bible Player

Android Studio project for the simple Amharic audio Bible player.

## Portable playlist and progress files

When the audio folder is selected, the app builds its ordered chapter list from the numeric filename prefixes and writes two small files into that same folder:

- `playlist.json` — ordered audio entries (including their document URIs and chapter numbers).
- `progress.json` — the one-based playlist track number and playback position in milliseconds.

On later starts, the app reads `playlist.json` instead of recursively scanning the audio folder again. It reads `progress.json` to resume. If either file is missing or unreadable, the app falls back to its internal cache or rebuilds the playlist. The app still plays if Android's folder provider does not allow writing these files, but then it cannot use the portable files.

The folder picker requests read and write access. The app does not modify or move the MP3 recordings.

## Build

Open this folder in Android Studio, allow Gradle sync, then build/install the app. This source update has not been compiled or tested on a physical phone in this environment.

## App icon
The launcher icon now uses a simple white cross on a green background. Adaptive launcher icons are included for Android 8.0 and newer, with PNG fallbacks for older supported Android versions.
