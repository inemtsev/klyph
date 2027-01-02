# Contributing to klyph

## Before you change public API

Read [API_STYLE.md](API_STYLE.md). It sets the naming vocabulary, the failure contract and the
KDoc and sample rules every public declaration follows. Copy its review checklist (section 9)
into the pull request description and tick each item.

Every public declaration gets KDoc, and every public function with non-trivial behavior gets a
`@sample` that points at a function in `samples/src/commonTest/kotlin`, the one folder the API
reference reads samples from. Samples compile and run as tests, on Kotlin/Native and the JVM, so a
sample that stops matching the code fails the build.

Add a line under `Unreleased` in [CHANGELOG.md](CHANGELOG.md) for every change a user of the
engine or the plugin would notice.

## The guide

The guide pages are Markdown files in [docs/](docs), rendered into the Dokka site's `guide/`
folder by `./gradlew dokkaGenerate`. A page's first line names the Kotlin file its snippets come
from, under `samples/src/commonTest/kotlin/samples/guide/`, and each code block follows a
`<!-- snippet: <name> -->` marker that matches a `// snippet: <name>` ... `// end snippet` region
there. The samples compile with `check`, and `:samples:checkGuideSnippets`, part of `check`,
fails when a page's code differs from its region. Change the Kotlin file first, then copy the
region into the page. `dokkaGenerate` fails on a broken relative link in the guide or in
`docs/index.md`.

## Stability

From 1.0, every public declaration in `klyph` and `klyph-platform` keeps its name, signature and
behavior across minor releases, except those marked `@KlyphPlatformApi`. That marker sits on the
platform plumbing only the engine calls: the GPU wrappers, the event pump, the audio device and
its renderer, `Sdl.init` and `Sdl.quit`, the `Window` factory, compiled shaders and frame capture.
Those may change in any release. Using one is a compile error until the caller opts in with
`@OptIn(KlyphPlatformApi::class)` or `-opt-in=klyph.platform.KlyphPlatformApi`; `klyph`,
`klyph-platform`, `sandbox` and `benchmarks` opt in for the whole module in their build files,
and the games never do. A declaration a game needs must not carry the marker. If a game in
`games/` stops compiling because of it, remove the marker from that declaration instead of
opting the game in.

## Reviewing a change

- The review checklist in section 9 of [API_STYLE.md](API_STYLE.md) is ticked for every public
  declaration.
- Every public declaration has KDoc and, where it can run without a GPU, a `@sample` in `samples/`.
- `./gradlew check` passes, which covers the samples, the guide snippets, detekt and the
  interop-import rule.
- Nothing outside `klyph-platform` imports `kotlinx.cinterop`, `sdl3`, `stb`, `vorbis`, `cnames`
  or `platform.*`.
- The sample games under `games/` never opt into `@KlyphPlatformApi` and never need an engine
  change the issue did not ask for.
- [CHANGELOG.md](CHANGELOG.md) has a line under `Unreleased` for anything a user can see.
- A change to the frame order is reflected in the "Frame order" section of `CLAUDE.md` and in the
  `runApp` KDoc.

## Layout

| Module | Contents |
|---|---|
| `klyph-platform` | SDL3 bindings and the thin Kotlin API over them; the only module that touches C interop. |
| `klyph` | The engine: entities, scenes, rendering, text, particles, collisions, audio. |
| `klyph-physics` | The physics engine: rigid and soft bodies, particles, constraints, joints and solids, solved with XPBD, and its bridge to `klyph`'s app and entities. |
| `samples` | The `@sample` functions referenced from KDoc, run as tests. |
| `klyph-gradle-plugin` | The Gradle plugin games apply, a separate Gradle build included through `pluginManagement`. Its library mode configures the engine modules too, so the target rules and the SDL3 lookup live only here. |
| `buildSrc` | The engine modules' convention plugins (`klyph.native`, `klyph.publish`, `klyph.docs`, `klyph.lint`) and the shader and guide tasks, built against the plugin above. |
| `games/shooter`, `games/squish`, `games/roller`, `games/topple`, `games/flipper` | The sample games; `games/topple` and `games/flipper` run on `klyph-physics`. |
| `games/physics` | The physics playground: eighteen scenes of `klyph-physics`. Its slow scene tests run only with `-Pklyph.physics.sceneTests=1`. |
| `sandbox` | Smoke test: opens a window and clears it each frame. |
| `benchmarks` | Named benchmarks, such as `sprites`, `mixer` and `physics`. |
| `docs` | The guide pages, rendered into the Dokka site, and in `docs/physics` the physics explainers, read on GitHub. |
| `tools` | The consumer test, the release secrets script, the SDL3 bump script, the template that becomes `klyph-template`, and two separate Gradle builds the root settings include: `detekt-rules`, klyph's own detekt rules, and `dokka-plugin`, klyph's own Dokka plugin. |

## Requirements

- JDK 17 or newer for Gradle.
- SDL3 3.4 or newer. On macOS, `brew install sdl3`. The build finds Homebrew, `/usr/local` and
  `/usr` on its own; pass `-Psdl3.prefix=<path>` for anything else. On Windows, use SDL's
  `SDL3-devel-<version>-mingw.zip` and pass its `x86_64-w64-mingw32` folder with forward slashes,
  such as `-Psdl3.prefix=C:/SDL3-3.4.22/x86_64-w64-mingw32`. To move the plugin's SDL3 download
  to a new release, run `tools/bump-sdl3.sh <version>`, which rewrites the default version and
  the pinned SHA-256 hashes in `Sdl3Release.kt`. The iOS targets need no install: the build
  copies `SDL3.xcframework` out of SDL's release disk image, or uses the one named by
  `-Psdl3.xcframework=<path>`.
- A C compiler (`cc` or `clang`) on macOS and Linux, for the native library the JVM tests load.
  Without one, without SDL3 or on Windows, the tests that need it are left out of the JVM run and
  the build says so.
- The [Android NDK](https://developer.android.com/ndk) r27 or newer, only to compile the engine's
  C for Android: `sdkmanager "ndk;27.0.12077973"`, found through `-Pklyph.android.ndk=<folder>`,
  `ANDROID_NDK_HOME`, `ANDROID_NDK_ROOT` or the Android SDK's `ndk/` folder. Without one those
  builds are skipped with a warning. With one, the build fetches SDL's Android package, or uses the
  `.aar` named by `-Psdl3.android=<path>`.
- [SDL_shadercross](https://github.com/libsdl-org/SDL_shadercross), only to change a shader.
  Without it the build uses the checked-in compiled shaders and prints a warning. Commit the
  regenerated `klyph/src/commonMain/kotlin/klyph/render/generated/Shaders.kt` with the HLSL.

## Build and test

```
./gradlew check                        # every module's tests and samples, and the interop rule
./gradlew :klyph:macosArm64Test        # one module's tests on the host target
./gradlew :klyph:jvmTest               # that module's shared tests on the JVM
./gradlew -p klyph-gradle-plugin check # the Gradle plugin's unit and TestKit tests
./gradlew -p buildSrc check            # the tests of the engine's own build logic
./gradlew -p tools/detekt-rules check  # the tests of klyph's own detekt rules
./gradlew -p tools/dokka-plugin check  # the test of klyph's own Dokka plugin
./gradlew dokkaGenerate                # the API reference, in build/dokka/html
```

Run `./gradlew check` and the Gradle plugin's `check` before opening a pull request, the detekt
rules' or the Dokka plugin's `check` after changing them, and `buildSrc`'s after changing the build
logic. Engine tests live in
`klyph/src/commonTest/kotlin`, `klyph-platform/src/commonTest/kotlin` and
`klyph-physics/src/commonTest/kotlin`, all of which also run on the JVM; those that need
Kotlin/Native are in each module's `src/nativeTest/kotlin`. A `klyph` test that reaches a
`klyph-platform` function with no JVM actual yet goes on the list in `klyph/build.gradle.kts` that
leaves it out of the JVM run, and one that reaches a function written in C goes in that file's
`klyphJniTests(…)`, so it is left out only where the library cannot be built. Samples are in
`samples/src/commonTest/kotlin`, with the same kind of list in `samples/build.gradle.kts`, and the
plugin's tests in `klyph-gradle-plugin/src/test` and
`klyph-gradle-plugin/src/functionalTest`. Only `klyph-platform` may import `kotlinx.cinterop`,
`sdl3`, `stb`, `vorbis`, `cnames` or `platform.*`; `check` fails on such an import anywhere else.

Engine code goes in `commonMain`, which builds for Kotlin/Native and for the JVM. It may call only
what the common standard library has, and a value class there carries `@JvmInline`. A test that
counts allocations with the garbage collector, or needs a `Worker`, goes in `nativeTest`; every
other test goes in `commonTest`.

The build configures the host's own target: `macosArm64`, `linuxX64`, `linuxArm64` or
`mingwX64`. `-Pklyph.targets=all` configures the four plus `iosArm64` and `iosSimulatorArm64` on a
macOS host, and only the four on Linux and Windows; `run` stays on the host target. On a Mac,
`./gradlew check -Pklyph.targets=all` also runs the engine modules' tests in the iOS Simulator,
which needs Xcode with an iOS Simulator runtime. One module's simulator tests are
`./gradlew :klyph:iosSimulatorArm64Test -Pklyph.targets=host,iosSimulatorArm64`. `KLYPH_VALIDATION=1` turns on the GPU validation layer, which is
slow but worth a run after touching `klyph-platform`.

## Lint

`check` runs [detekt](https://detekt.dev) on every module and on the plugin build, with the one
configuration in [config/detekt/detekt.yml](config/detekt/detekt.yml). Each module keeps the
findings that predate detekt in `detekt-baseline.xml` next to its build file, so `check` fails
only on new ones. Fix a new finding rather than adding it to the baseline; after fixing old
ones, `./gradlew detektBaseline` (and `./gradlew -p klyph-gradle-plugin detektBaseline`) rewrites
the baselines without them. detekt runs without type resolution everywhere (Kotlin/Native has
none, and in the plugin build it would fight the sam-with-receiver compiler plugin), so the rules
that need it never fire. `MagicNumber` is off, since an engine's tuning values and maths are
numbers, and lines may run to 140 columns. The rules of [API_STYLE.md](API_STYLE.md) that detekt
can check from syntax alone are on for the library modules (`klyph`, `klyph-platform`,
`klyph-physics` and the plugin; the executables and samples are excluded by path): KDoc on every public declaration, a
first sentence that ends, KDoc links only to public declarations, no Manager, Helper, Util,
Wrapper, Data or Info in a class name, and no public `data class`, the last from detekt's
`libraries` rule set, which both builds add to `detektPlugins`.

The API_STYLE rules stock detekt cannot express are klyph's own, the `api-style` rule set in
[tools/detekt-rules](tools/detekt-rules), on for `klyph` and `klyph-platform` only:
`FunctionKDocStartsWithVerb` (a public function's KDoc opens with a third-person verb such as
Returns or Creates), `BooleanBehaviorParameter` (no `Boolean` parameter on a public function or
constructor, except a constructor `val` or `var` and an override's parameters) and
`StatefulClassWithoutToString` (a public class that declares a `var` overrides `toString`). They
read syntax only, like the rest. The rules are a separate Gradle build that the root settings
include, so `check` builds them before detekt runs; their tests run with
`./gradlew -p tools/detekt-rules check`.

## Games and benchmarks

The games live in `games/` and build with the klyph Gradle plugin, the way a game outside the
repository does. IntelliJ picks up the same tasks as run configurations from `.run/`.

```
./gradlew :games:shooter:run                                         # WASD/arrows/stick, mouse aim, Space/click/south
./gradlew :games:shooter:run -Pklyph.autopilot=1 -Pklyph.seconds=10  # plays itself, fails if no kill
./gradlew :games:squish:run                                          # click, or arrows/stick and Space/south
./gradlew :sandbox:run -Pklyph.frames=120
```

Benchmarks run the release build. The offscreen variants draw into a texture and wait for the
GPU each frame, so the display is out of the loop; use them for numbers.

```
./gradlew :benchmarks:benchmarkSpritesOffscreen -Pklyph.sprites=100000
./gradlew :benchmarks:benchmarkCollisionsOffscreen -Pklyph.sprites=10000
./gradlew :benchmarks:benchmarkMixer -Pklyph.music=games/shooter/assets/music.ogg
./gradlew :benchmarks:benchmarkPhysics
./gradlew :benchmarks:benchmarkList
```

[BENCHMARKS.md](BENCHMARKS.md) has the method and the current results.

## Dependency updates

Third-party versions live in [gradle/libs.versions.toml](gradle/libs.versions.toml), which the
root build, `buildSrc` and `klyph-gradle-plugin` all read. [Renovate](renovate.json) opens weekly
pull requests for the catalog, the Gradle wrapper and the GitHub Actions, with Kotlin and detekt
each grouped into one. It runs only once the Mend Renovate GitHub app is installed on the
repository.

## Testing a release locally

`tools/consumer-test.sh local` builds the shooter in a fresh folder from the artifacts in `~/.m2`,
the way a game outside the repository would, then runs it and checks its distribution zip.
Publish first:

```
./gradlew publishToMavenLocal -Pklyph.targets=all
./gradlew :klyph-gradle-plugin:publishToMavenLocal
tools/consumer-test.sh local
```

Releases are published by `.github/workflows/release.yml` when a `v*` tag is pushed. A repository
ruleset lets only administrators create, move or delete `v*` tags, so a contributor's push cannot
start a publish; the secrets the workflow needs are never available to pull requests.
`tools/set-release-secrets.sh` copies the maintainer's Central and signing credentials from
`~/.gradle/gradle.properties` into those repository secrets.
