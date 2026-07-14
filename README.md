# TermuxClone

A lightweight, Termux-like terminal emulator for Android, written in Kotlin.

It runs a persistent `sh` session so your working directory, environment
variables and shell state are preserved between commands — just like a real
terminal. Styled after Termux: dark theme, monospace font, a scrollable output
area and a row of quick keys.

## Features

- Persistent interactive shell (`/system/bin/sh`) — `cd`, env vars and pipes
  survive across commands.
- Termux-style dark UI with monospace output and a green prompt.
- Quick-keys row: `ESC`, `TAB`, `▲`/`▼` (command history), `^C`, and common
  symbols (`- / | ~ $ * "`).
- Command history navigation.
- Exit codes surfaced in red (`[exit N]`) for failed commands.
- Built-in `clear` / `exit`, plus a menu to clear the screen or restart the
  session.
- ANSI escape sequences stripped for clean rendering.

## Build

Requirements: JDK 17 and the Android SDK (compileSdk 34).

```bash
./gradlew assembleDebug
```

The debug APK is written to
`app/build/outputs/apk/debug/app-debug.apk`. Install it with:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Or open the project in Android Studio and run it on a device/emulator
(minSdk 24).

## Architecture

- `TerminalSession` — manages the persistent `sh` process via `ProcessBuilder`,
  streams stdout/stderr on a background thread, and detects command completion
  (and exit codes) with a sentinel echoed after each command.
- `MainActivity` — renders the terminal output, wires up the input field, the
  quick-keys row and command history.

## Limitations

This is a command runner over `sh`, not a full PTY, so full-screen interactive
programs (`vi`, `top`, etc.) are out of scope. Available commands are whatever
Android's Toybox provides.
