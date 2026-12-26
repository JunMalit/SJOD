# Pixel Gridiron

An open source, 8-bit arcade football game for Android, written in plain Kotlin so people can learn from it.
It is an independent project inspired by classic retro football games. All code and art here are original,
and it is not affiliated with any other game or league. "Pixel Gridiron" is a working title.

## Version 0.1: one full game, you vs the CPU
You play your team's offense. The CPU's possessions are simulated play by play.
Four quarters, halftime, downs, punts, field goals, extra points, two point tries, safeties,
turnovers and overtime.

## Controls
| Action | Input |
|---|---|
| Snap | Tap |
| New routes | AUDIBLE button |
| Pass | Drag back from anywhere to aim, release to throw |
| Hand off | Tap the running back right after the snap |
| Quarterback run | Swipe forward |
| Juke | Swipe up or down while running |
| Dive / stiff arm | Swipe forward / back while running |
| Kick | Tap to lock aim, tap to lock power |

## Build
    ./gradlew testDebugUnitTest assembleDebug

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Needs JDK 17 and the Android SDK (API 35).

## Where things live
- `engine/Match.kt` - rules, clock and score
- `engine/PlaySim.kt` - player movement, passing, tackling
- `engine/CpuDrive.kt` - simulated CPU possessions
- `engine/Kick.kt` - kick meters
- `ui/GameView.kt` - game loop, screens, touch
- `ui/Renderer.kt` - field, players, scoreboard
- `ui/Sprites.kt` - sprites as editable text, plus team colors

`engine/` has no Android imports, so it can be tested without a phone.

## Art credit

Player sprites: JordanTRS.
