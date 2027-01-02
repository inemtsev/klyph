# klyph

**Make games in Kotlin.** klyph is a small, fast 2D game engine. Your game compiles to a native
program for Windows, macOS and Linux, with no JVM and nothing extra to install. With a Mac and
Xcode it also runs on your iPhone: see [Run on your iPhone](docs/iphone.md).

[![Maven Central](https://img.shields.io/maven-central/v/com.eventslooped.klyph/klyph)](https://central.sonatype.com/artifact/com.eventslooped.klyph/klyph)
[![CI](https://github.com/inemtsev/klyph/actions/workflows/ci.yml/badge.svg)](https://github.com/inemtsev/klyph/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE)

| [Rooftop Roller](games/roller) | [Topple](games/topple) | [The Last Orbit](games/flipper) | [Bug Squish](games/squish) | [Shooter](games/shooter) |
|---|---|---|---|---|
| ![A ninja on rollerblades stomps a green blob on a brick rooftop](games/roller/screenshot.png) | ![A bolted wooden tower with two goblins tips over after a stone hits it](games/topple/screenshot.png) | ![A neon pinball table between a dot-matrix score display and a cantina with a three-eyed barkeep](games/flipper/screenshot.png) | ![A fly swatter over a picnic blanket with watermelon and cake](games/squish/screenshot.png) | ![A ship fires at red enemies in a starfield](games/shooter/screenshot.png) |

## Your first window

```kotlin
import klyph.app.AppConfig
import klyph.app.Phase
import klyph.app.runApp
import klyph.platform.Scancode

fun main() {
    runApp(AppConfig(title = "My game", width = 1280, height = 720)) {
        addSystem(Phase.INPUT) { app ->
            if (app.input.keyboard.isJustPressed(Scancode.ESCAPE)) app.quit()
        }
    }
}
```

The whole build file is three lines:

```kotlin
plugins { id("com.eventslooped.klyph") version "1.6.0" }
klyph { entryPoint = "mygame.main" }
kotlin { sourceSets.nativeMain.dependencies { implementation("com.eventslooped.klyph:klyph:1.6.0") } }
```

`./gradlew run` plays it. `./gradlew distribute` zips it with SDL3 for your players. The
quickest start is [klyph-template](https://github.com/inemtsev/klyph-template): press "Use this
template" and you have a window, a ship that flies, an iPhone build, and CI on three desktops.

## Learn

- **[The Quest](https://klyph.eventslooped.com/)**: build a real game in 11 short steps, with Kip,
  a little block with a sprout on top, as your guide. Start here if you are new to game making.
- **[The guide](https://inemtsev.github.io/klyph/guide/index.html)**: one page per topic, from
  sprites to shipping, with every snippet compiled.
- **[API reference](https://inemtsev.github.io/klyph/)**: every public declaration, with samples
  that run as tests.
- **[Five sample games](games/)**: a top-down shooter, a bug-squishing game for small children,
  a platformer, and a slingshot game and a pinball table on the physics module. Each plays itself with
  `-Pklyph.autopilot=1`.
- **[The physics playground](games/physics)**: eighteen scenes of the `klyph-physics` module, from
  a blob garden to 5,000 grains of sand; `./gradlew :games:physics:run`.

## What you get

- **Entities, components, systems and scenes.** Plain data, plain functions, a fixed timestep,
  and a scene stack where a pushed scene freezes the one below.
- **Sprites in one draw call.** Sprite sheets, animation, a camera, text, particles, and a
  debug overlay on F3.
- **Input.** Keyboard, mouse, gamepads and fingers, with sticks and buttons drawn on a phone's
  screen. Haptics give a short tap in the phone or gamepad the player holds.
- **Any screen size.** Draw for one design size, and klyph scales it to fit the window or the
  phone.
- **Saved files.** Best scores and progress in a folder of the game's own, on every system.
- **Audio.** WAV and Ogg Vorbis effects with pitch and pan, streamed music with fades, mixed on
  SDL's audio thread. Games run quietly without a device, so CI is happy.
- **Collisions.** Boxes and circles with layers and masks, reported as events, plus shape queries.
- **Movement.** A velocity the engine applies each fixed step, and kinematic bodies that walk,
  jump and land on solids and one-way ledges, with sweeps for what lies ahead.
- **Scrolling.** Parallax layers, repeating textures, sprite origins, a background sky, camera
  shake and a scene clock.
- **Levels that move.** Tile maps painted in the Tiled editor, with their walls merged into
  solids, platforms that carry whoever stands on them, and an automatic texture atlas.
- **Physics**, in the optional `klyph-physics` module. Rigid bodies that stack and tumble, soft
  bodies that squash, sand, ropes and cloth that tear, joints and motors, solved with XPBD. The
  [physics playground](games/physics) shows all of it in eighteen scenes.
- **A Gradle plugin** that finds or downloads SDL3, runs your game on the desktop or your iPhone,
  and zips it for desktop players.

## Fast and stable

On an Apple M4 Pro, 100,000 moving sprites draw in 2.6 ms a frame and 100,000 particles in
1.1 ms, through the full game loop. [BENCHMARKS.md](BENCHMARKS.md) has the numbers and the
method.

klyph 1.0 is out, and code you write for it keeps working in every 1.x release. The one
exception is the SDL and GPU plumbing marked `@KlyphPlatformApi`, which a game never needs.
Changes are listed in [CHANGELOG.md](CHANGELOG.md).

## How it works

- **Kotlin/Native from top to bottom.** One language from your game to the SDL calls.
- **SDL3 and SDL_GPU.** Windows, input and audio from SDL; one GPU API compiled ahead of time to
  Metal, Vulkan and Direct3D 12. [prior-art.md](prior-art.md) has the survey behind the choice.
- **Vertex pulling.** Sprites are records in a storage buffer and the vertex shader builds each
  quad, so a frame is one buffer write and one draw.
- **An API shaped like the standard library.** [API_STYLE.md](API_STYLE.md) is the rule book:
  a Kotlin developer can guess a call before looking it up.

## Contributing

Issues and pull requests are welcome. [CONTRIBUTING.md](CONTRIBUTING.md) covers building the
repository, the tests, the samples and the benchmarks, and the ideas for what comes after 1.0
are the issues labelled [post-1.0](https://github.com/inemtsev/klyph/issues?q=label%3Apost-1.0).

[Apache License 2.0](LICENSE).
