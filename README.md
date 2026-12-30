# Somebody Jump Offsides, Damn!

An open source, 8-bit arcade football game for Android, written in plain Kotlin so people can learn from it.
It is an independent project inspired by classic retro football games.

## Version 0.23: the full season mode
You play your team's offense, moving right to left. The CPU's possessions are simulated play by play.
Four quarters, halftime, downs, punts, field goals, extra points, two point tries, safeties,
turnovers, penalties, injuries and overtime. The main menu sliders set how often flags fly (Low, Realistic, High) and how rough injuries are (Cupcake to Dangerous).

Season mode is a saved career. All 32 rosters are random at the start and change only by what happens.
You are hired with one game left in a lost season. Play or sim your games, reach the playoffs, re-sign or
release, shop in free agency, trade players and picks, draft, upgrade the building, hire coordinators,
and keep the owner happy or move to a better offer.

Two text announcers, MAC and DOC, call exhibition games. Settings (main menu or pause) turns them off,
moves the captions to the top or bottom and sizes them.

## Controls
| Action | Input |
|---|---|
| Run play | Tap the running back before the snap (he follows the green line) |
| Jet touch pass | On a JET call, tap the motion receiver; tap the back instead to fake it |
| Walk / sprint | Push the stick inside the ring to walk, drag past it to sprint |
| Pass | Drag from the quarterback (snaps the ball), pull back to aim, release |
| Scramble | Release a throw aimed backwards |
| Hard count | Tap the center before the snap |
| New routes and formation | AUDIBLE button |
| Lob / bullet pass | Tap open grass (a second finger works while aiming); the arc shows which |
| Timeout, tempo, roster | COACH button, before the snap or after the whistle |
| Play action | PA button before the snap |
| Skip the celebration | Tap after the whistle |
| Juke | Swipe up or down while running |
| Dive / stiff arm | Swipe forward / back while running |
| Skill stick | Flick up or down to spin, ahead to truck, back to hurdle |
| Stiff arm / free run | Tap the stick / drag and keep holding, then steer |
| Move the passer | Drag the stick in the pocket |
| Lateral | Tap a teammate behind the ball carrier |
| Coach the catch | With the pass in the air, swipe up (attack), ahead (run) or down (secure) |
| Kick | Tap to lock aim, tap to lock power |

## Game systems
- Stamina: runners fade on long runs; linemen fade first.
- Composure: steadies a quarterback's aim against pressure, big moments and a loud stadium.
- Ice and fire: repeated failures ice a player, repeated big plays set him on fire, for the rest of the game.

## Build
    ./gradlew testDebugUnitTest assembleDebug

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Needs JDK 17 and the Android SDK (API 35).

## Where things live
- `engine/Match.kt` - rules, clock and score
- `engine/PlaySim.kt` - the flow of a play: snap, throw, tackle
- `engine/Brains.kt` - how the 22 players think
- `engine/Blocking.kt` - line battles and downfield blocks
- `engine/BallPlay.kt` - catches, coverage, pass breakups, interceptions
- `engine/Playbook.kt` - screens, jet, pitches, block-after-route calls and run holes
- `engine/Season.kt`, `ui/SeasonScreens.kt` - the league, schedule, weekly play and screens
- `engine/NewGame.kt`, `engine/Offseason.kt` - a new career; contracts, free agency and aging
- `engine/Trades.kt`, `engine/FrontOffice.kt` - deals, upgrades, staff, calls and awards
- `engine/SaveGame.kt`, `engine/MatchDay.kt` - the save file; season rosters on the field
- `engine/Draft.kt` - rookies, scouting and the draft
- `engine/Headlines.kt` - news cards from around the league
- `engine/Schemes.kt` - offensive formations, run concepts and defensive coverages
- `engine/League.kt` - the 32 clubs, their numbers and ratings
- `engine/Actor.kt`, `engine/Ball.kt` - momentum and ball physics
- `engine/Roster.kt` - players, ratings and backups
- `engine/Abilities.kt` - superstar abilities and Zone objectives
- `engine/SkillMoves.kt` - spin, truck, hurdle, stiff arm and lateral
- `engine/Penalty.kt`, `engine/Fouls.kt` - flag odds and how players commit fouls
- `engine/Injury.kt` - who gets hurt and when
- `engine/CpuDrive.kt` - simulated CPU possessions
- `engine/Kick.kt` - kick meters
- `engine/Announcer.kt` - the radio booth and its line pools
- `ui/GameView.kt` - game loop, screens, touch
- `ui/Renderer.kt` - field, players, scoreboard
- `ui/Sprites.kt` - sprites as editable text, plus team colors

`engine/` has no Android imports, so it can be tested without a phone.

## Art credit

Player sprites: JordanTRS.
