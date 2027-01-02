# klyph Gradle plugin

`com.eventslooped.klyph` turns a Gradle project into a klyph game, and
`com.eventslooped.klyph.library` into a library for one (see [Libraries](#libraries)). It applies Kotlin
Multiplatform 2.4.20, so the game does not declare Kotlin itself, configures the Kotlin/Native
target for your machine with one executable, finds or downloads SDL3, copies your assets next to
every binary, and adds tasks to run the game and zip it for players. On a Mac with Xcode it also
builds the game as an iPhone app (see [iOS apps](#ios-apps)).

## Build file

```kotlin
plugins { id("com.eventslooped.klyph") version "1.5.0" }
klyph { entryPoint = "my.game.main" }
kotlin { sourceSets.nativeMain.dependencies { implementation("com.eventslooped.klyph:klyph:1.5.0") } }
```

`settings.gradle.kts` resolves both from Maven Central:

```kotlin
pluginManagement { repositories { mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { mavenCentral() } }
```

Sources go in `src/nativeMain/kotlin`, assets in `assets/`. Apply this plugin instead of
`org.jetbrains.kotlin.multiplatform`: the build fails if Kotlin is applied first. The shorter
`kotlin { dependencies { } }` block also works, but Kotlin 2.4.20 marks it experimental and
warns on every build script compile.

## `klyph { }`

```kotlin
klyph {
    entryPoint = "my.game.main"                         // required
    assetsDir = layout.projectDirectory.dir("assets")   // default
    assetExcludes = listOf("README.md")                 // default
    sdl3Prefix = "/opt/sdl3"                            // default: unset, see below
    sdl3Version = "3.4.22"                              // only used for a download
    targets = listOf("host")                            // or listOf("host", "ios"), listOf("all"), target names
    ios {                                               // optional, see iOS apps below
        bundleId = "com.example.mygame"
    }
}
```

| Property | Meaning |
|---|---|
| `entryPoint` | Fully qualified name of `main`. The build stops with `Set klyph { entryPoint = "my.game.main" }.` when it is missing. |
| `assetsDir` | Folder copied to `assets/` next to each executable and into each distribution. A missing folder copies nothing. |
| `assetExcludes` | Ant-style patterns, relative to `assetsDir`, of files left out of both copies, such as `"*.psd"` or `"drafts/**"`. Defaults to `listOf("README.md")`; an empty list copies everything. |
| `sdl3Prefix` | Folder holding `include/SDL3/SDL.h` and the SDL3 library (plus `bin/SDL3.dll` on Windows), for the desktop targets. See [Where SDL3 comes from](#where-sdl3-comes-from) for the library folders it tries. |
| `sdl3Version` | SDL release to download when none is installed. The plugin pins the SHA-256 of 3.4.22; any other version needs `-Pklyph.sdl3.sha256=<hash>`. |
| `targets` | `host` (default), `all`, or any of `host`, `ios`, `macosArm64`, `linuxX64`, `linuxArm64`, `mingwX64`, `iosArm64`, `iosSimulatorArm64`. See [Targets](#targets). |
| `ios { }` | The iPhone app: `bundleId`, `displayName`, `icon`, `teamId` and `orientation`. See [iOS apps](#ios-apps). |

`klyph.runEnvironment(defaults)` returns the `KLYPH_*` environment the run tasks use, for `Exec`
tasks of your own; `dependsOn("checkRun")` makes such a task stop on a malformed screenshot value
as `run` does. Eight read-only members serve build logic of your own:

| Member | Value |
|---|---|
| `hostTarget` | `Provider<String>`, the target of the machine running the build. |
| `supportedTargets` | `List<String>`, all six targets in the order a build configures them. |
| `allTargets` | `Provider<List<String>>`, the targets `all` selects on this machine: `supportedTargets` on macOS, the same without the two iOS targets elsewhere. |
| `configuredTargets` | `Provider<List<String>>`, the targets this project configures after `-Pklyph.targets` and `-Pklyph.target`, with `host` and `ios` replaced by the targets they name here and the iOS targets an `ios { }` bundle id adds. It follows `targets`, so read it in a task or a provider, not while the script runs. |
| `sdl3IncludeDir` | `Provider<Directory>`, the `include` folder of the SDL3 the desktop targets build against, for a cinterop of your own: `includeDirs(klyph.sdl3IncludeDir)`. It has a value once the script has run, and every cinterop task runs after `fetchSdl3` when there is one. A build that configures only iOS targets gives it no value. |
| `sdl3FrameworkDirOf(target)` | `Provider<Directory>`, the folder that holds `SDL3.framework` for `iosArm64` or `iosSimulatorArm64`, for a cinterop of your own: `compilerOpts("-F" + klyph.sdl3FrameworkDirOf(target.name).get().asFile)`. It throws `IllegalArgumentException` for any other target. |
| `sdl3LibraryDir` | `Provider<Directory>`, the folder that holds the host's SDL3 library, for native code of your own that links against it: `lib/`, or on Linux also `lib64/` or `lib/<architecture>-linux-gnu/`. It has a value when `sdl3IncludeDir` has one. In a cross build, one whose `configuredTargets` leave the host out, that SDL3 may be another system's, and the folder then holds no library for the host. |
| `sdl3AndroidAar()` | `Provider<RegularFile>`, the `.aar` of SDL's Android package, which holds SDL's headers and `libSDL3.so` for each ABI, for native code of your own built for Android. The first call registers `fetchSdl3Android` unless `-Psdl3.android` names a file, and whatever reads the provider runs after the download. Call it while the build script runs, `val aar = klyph.sdl3AndroidAar()`, and give `aar` to your task: a first call inside `tasks.register { }` fails, since Gradle registers no task from there. |

## Libraries

A game split into modules keeps its shared code in a library module that applies
`com.eventslooped.klyph.library` instead:

```kotlin
plugins { id("com.eventslooped.klyph.library") version "1.5.0" }
kotlin { sourceSets.nativeMain.dependencies { implementation("com.eventslooped.klyph:klyph:1.5.0") } }
```

It configures the same targets, finds or downloads SDL3 the same way and links the module's test
binaries against it, but builds no executable: it needs no `entryPoint` and registers none of
`run`, `runRelease`, `copyAssets`, `distribute` or the iOS app tasks. The game module applies
`com.eventslooped.klyph` and depends on the library with `implementation(project(":core"))`.

A library builds for the host alone unless its `targets` say otherwise. When the game module has
an `ios { }` block, give the library the iOS targets too:

```kotlin
klyph { targets = listOf("host", "ios") }
```

`ios` selects `iosArm64` and `iosSimulatorArm64` on a Mac with Xcode and nothing on Linux,
Windows or a Mac without Xcode, so the same build file works on every machine. Without it the
game's iOS compile stops with Gradle's error about the library, such as:

```
Could not determine the dependencies of task ':game:compileKotlinIosSimulatorArm64'.
> Could not resolve all dependencies for configuration ':game:iosSimulatorArm64CompileKlibraries'.
   > Could not resolve project ':core'.
      > No matching variant of project ':core' was found. The consumer was configured to find a library for use during 'kotlin-api', [...] attribute 'org.jetbrains.kotlin.native.target' with value 'ios_simulator_arm64' [...]
```

The line above in the library's build file is the fix. When a targets setting names
`iosSimulatorArm64` itself or is `all`, such as `-Pklyph.targets=all`, the module's test binary
links and `iosSimulatorArm64Test` runs in the iOS Simulator next to the host's tests, so `check`
runs it (it needs Xcode with a Simulator runtime). With `ios` alone the simulator's tests only
compile, and `iosArm64` only ever compiles, since a phone's test binary cannot run on the Mac.

## Tasks

| Task | What it does |
|---|---|
| `run` | Links the debug executable for the host and runs it. |
| `runRelease` | The same with the release executable. |
| `copyAssets` | Copies `assetsDir`, less `assetExcludes`, next to every executable. Each link also does this for its own binary. |
| `distribute` | Zips the host's release executable, `assets/` and the SDL3 library into `build/distributions/<project>-<version>-<target>.zip`, or `<project>-<target>.zip` when the project sets no `version`. |
| `distribute<Target>` | The same for one target whose executables link (see [Targets](#targets)), such as `distributeMingwX64` in a cross build. |
| `fetchSdl3` | Downloads SDL3. Registered only when no installed SDL3 is found, once per build on the root project however many projects apply the plugin; every link and distribution depends on it. |
| `fetchSdl3Xcframework` | Copies `SDL3.xcframework` out of SDL's release disk image for the iOS targets. Registered on the root project when an iOS target is configured and `-Psdl3.xcframework` is not set; every iOS cinterop and link task runs after it. |
| `fetchSdl3Android` | Copies SDL's `.aar` out of the Android package of SDL's release into the Gradle user home. Registered on the root project by the first call of `klyph.sdl3AndroidAar()` when `-Psdl3.android` is not set. |
| `checkIosSetup`, `runIosDevice`, `assembleIosDevice`, `assembleIosSimulator`, `openIosProject`, `generateIosProject` | Check the Mac and the phone, build the iPhone app and run it on a phone; see [iOS apps](#ios-apps). |

The zip holds one folder named after the zip, with the executable, `assets/` and
`libSDL3.0.dylib` or `SDL3.framework` on macOS, `libSDL3.so.0` on Linux, `SDL3.dll` on Windows.
Release executables look for SDL3 in their own folder first (`@executable_path` on macOS,
`$ORIGIN` on Linux). On macOS the copied executable is rewritten to load SDL3 through `@rpath`
and signed again ad hoc. The zip is for desktop players and is not signed for distribution; the
iPhone app comes from the [iOS tasks](#ios-apps).

## Gradle properties

| Property | Effect |
|---|---|
| `-Psdl3.prefix=<path>` | SDL3 folder for the desktop targets; tried before `klyph { sdl3Prefix }`. |
| `-Psdl3.xcframework=<path>` | The `SDL3.xcframework` the iOS targets link, in place of the fetched one. A relative path resolves against the root project folder. A folder without both `ios-arm64` and `ios-arm64_x86_64-simulator` frameworks stops the build. |
| `-Psdl3.android=<path>` | The `.aar` of SDL's Android package that `klyph.sdl3AndroidAar()` returns, in place of the fetched one. A file that does not hold SDL's headers and its `libSDL3.so` for `arm64-v8a` and `x86_64` stops the build. |
| `-Pklyph.targets=all` | Overrides `targets`: `host`, `all` or a comma-separated list such as `host,ios`. `-Pklyph.target=<name>` picks one; setting both fails. |
| `-Pklyph.<name>=<value>` | Passed to `run` and `runRelease` as `KLYPH_<NAME>`, for `sprites`, `children`, `textures`, `interpolate`, `frames`, `seconds`, `offscreen`, `vsync`, `validation`, `autopilot`, `music`, `cell`, `overlay`, `screenshot`, `fullscreen`, `frameDelta`, `atlas`, `moving`, `touch`, `haptics`, `design`, `window` and `pad`. `frameDelta` sets `KLYPH_FRAME_DELTA`: a name of several words is camelCase. A property wins over the shell variable; `klyph.music` and the path in `klyph.screenshot` resolve against the root project directory. A `klyph.screenshot` or `KLYPH_SCREENSHOT` not of the form `<frame>:<path>`, with the frame counted from 1, stops `run` and `runRelease` before the link, where the game would ignore it. `runIosDevice` passes them to the phone as they are, with every `KLYPH_*` shell variable; see [Running on a phone](#running-on-a-phone). |
| `-Pklyph.ios.bundleId=<id>` | Replaces the bundle id for one run, in every game of the build whose `ios { }` block sets one. It switches iOS on for no other project. |
| `klyph.ios.teamId=<id>` | The Apple team that signs the phone build. Put it in `~/.gradle/gradle.properties`; `checkIosSetup` prints the line for each team with a certificate in the keychain. It wins over `ios { teamId }`, as the other `-P` properties win over the build file; blank counts as not set. |
| `-Pklyph.ios.device=<name or UDID>` | The phone `runIosDevice` and `assembleIosDevice` build for, when several are paired: its name (case ignored), UDID or CoreDevice identifier. |
| `-Pklyph.sdl3.sha256=<hash>` | Expected SHA-256 when downloading an SDL version the plugin does not pin. |
| `-Pklyph.sdl3.ignoreSystem=true` | For testing the download: skips the system locations below. |
| `-Pklyph.sdl3.download=false` | Never downloads the desktop SDL3: without an installed one the build stops and names the folders it searched. Put it in `gradle.properties` for a build that must use the system's SDL3. It does not stop the iOS fetch, because no system has an SDL3 for iOS; pass `-Psdl3.xcframework` to build iOS offline. |

## Targets

`targets`, `-Pklyph.targets` and `-Pklyph.target` take `host`, which names the machine's own
target, `all`, or a list of names among `host`, `ios` and the target names. `ios` names
`iosArm64` and `iosSimulatorArm64` on a Mac with Xcode's iPhone SDK and nothing anywhere else,
with no error and no Apple tool run off a Mac; `-Pklyph.target=ios` is a list of those two. A
selection that ends up empty, such as `ios` alone on Linux, stops the build and says why. `all`
counts only as the whole value; inside a list it is an unknown name. An unknown name, or both properties at once, stops the build. Whatever the
order given, targets are configured in the order `macosArm64`, `linuxX64`, `linuxArm64`,
`mingwX64`, `iosArm64`, `iosSimulatorArm64`, each once.

Kotlin/Native builds the two iOS targets, `iosArm64` for a phone and `iosSimulatorArm64` for the
iOS Simulator on an Apple silicon Mac, only on macOS. There `all` selects all six; on Linux and
Windows it selects the four desktop targets, and naming an iOS target by its own name stops the
build with `Cannot build iosArm64 on this machine: an iOS target needs macOS, and this host builds
linuxX64.` Use `ios` for a build file shared with those machines.

Every configured target compiles, but binaries link against the one SDL3 found for the host. So
when the host's own target is among the configured ones, only its executables and test binaries
link: the other targets' link tasks are skipped (they stay in `assemble` and `build`, which still
pass) and they get no `distribute<Target>`. A build whose targets leave the host out is a cross
build and links every target, for example a Windows game from macOS or Linux:

```
./gradlew distributeMingwX64 -Pklyph.target=mingwX64 -Psdl3.prefix=<SDL3-devel-mingw folder>/x86_64-w64-mingw32
```

`run` and `runRelease` exist only for the host.

An iOS target follows the same rule, with one exception: a game with an `ios { }` bundle id links
its iOS executables next to the host's, because its app is made of them. Without one, an iOS
target next to the host's compiles and does not link. A build of iOS targets alone, such as
`-Pklyph.target=iosArm64`, is a cross build and links the executable to a `.kexe`, against the
frameworks of `SDL3.xcframework` with `-F<framework folder> -Wl,-rpath,@executable_path/Frameworks`.
In a game the iOS test tasks stay off. An iOS target gets no `run`, `runRelease`, `distribute` or
`prepareDistribution`, and asset sync next to the linked executable still happens.

A bundle id in `ios { }` adds `iosArm64` and `iosSimulatorArm64` to the targets on a Mac with
Xcode, unless `-Pklyph.targets` or `-Pklyph.target` is given; then that property decides, and the
iOS tasks stop when it leaves either iOS target out. A library gets them only from its own
`targets`; see [Libraries](#libraries).

## Where SDL3 comes from

This section is about the desktop targets; the iOS targets are [below](#sdl3-for-ios).

The plugin tries, in order, `-Psdl3.prefix`, `klyph { sdl3Prefix }`, then `/opt/homebrew/opt/sdl3`,
`/opt/homebrew`, `~/.homebrew/opt/sdl3`, `~/.homebrew`, `/usr/local/opt/sdl3`, `/usr/local` and
`/usr`. The first folder containing `include/SDL3/SDL.h` wins. A blank `-Psdl3.prefix=` counts as
unset; a set one without the header logs a warning naming where it came from, and the search goes
on.

Inside the prefix, the link's `-L` and runtime path and the distribution take the library from
the first of these folders that holds it, or `lib/` when none does:

- **Linux**: `lib/`, `lib64/` (Fedora), `lib/x86_64-linux-gnu/`, `lib/aarch64-linux-gnu/` (Debian
  and Ubuntu), each for `libSDL3.so.0` or `libSDL3.so`.
- **macOS**: `lib/`, for `libSDL3.0.dylib`, `libSDL3.dylib` or `SDL3.framework`.
- **Windows**: `lib/`, for `libSDL3.dll.a`. `SDL3.dll` always comes from `bin/`.

When no folder holds the header:

- **macOS** downloads SDL's `SDL3-<version>.dmg`, checks its SHA-256 and builds a prefix from
  its `SDL3.xcframework`: `lib/SDL3.framework`, `include/SDL3` and `lib/libSDL3.dylib`. `brew
  install sdl3` avoids the download.
- **Windows** downloads SDL's `SDL3-devel-<version>-mingw.zip`, checks its SHA-256 and uses its
  `x86_64-w64-mingw32` folder. Every link copies `SDL3.dll` next to the executable.
- **Linux** has no official SDL binary, so the build stops and names the package to install:
  `libsdl3-dev` on Debian 13 and Ubuntu 25.04 or newer, `sdl3` on Arch, `SDL3-devel` on Fedora.
  On older distributions, build SDL from source as described in
  [README-linux](https://github.com/libsdl-org/SDL/blob/main/docs/README-linux.md) and install it
  into `/usr/local` or pass its folder with `-Psdl3.prefix`.

One `fetchSdl3` on the root project serves every project of the build. Downloads are cached for
every build on the machine in
`<Gradle user home>/caches/klyph/sdl3/<version>/` (normally `~/.gradle/caches/klyph/sdl3/`): the
release file itself and the unpacked prefix in `<version>/<target>/`. A file whose SHA-256 does
not match is deleted and fails the build. Delete the folder to download again. In the klyph
repository, `tools/bump-sdl3.sh <version>` moves the default version and its pinned SHA-256
hashes to another SDL release.

### SDL3 for iOS

No package manager installs SDL3 for iOS, so the iOS targets link the frameworks inside
`SDL3.xcframework`: the `ios-arm64` folder for `iosArm64`, `ios-arm64_x86_64-simulator` for
`iosSimulatorArm64`. `-Psdl3.xcframework=<path to SDL3.xcframework>` names one. Without it,
`fetchSdl3Xcframework` on the root project copies the whole `SDL3.xcframework` out of the same
`SDL3-<version>.dmg`, with the same pinned SHA-256, that the macOS download uses, into
`<Gradle user home>/caches/klyph/sdl3/<version>/ios/SDL3.xcframework`. Every iOS cinterop and link
task runs after it. `-Pklyph.sdl3.download=false` does not stop this fetch; `-Psdl3.xcframework`
does. A build that configures only iOS targets does not look for a desktop SDL3 at all, and
`sdl3.prefix` plays no part in it. The iOS cinterop reads SDL's headers through `-F<framework
folder>`, and the engine's `sdl3.def` links `-framework SDL3` there and `-lSDL3` everywhere else.

## iOS apps

On a Mac with Xcode, one line makes the game an iPhone app. This section is the reference;
[Run on your iPhone](../docs/iphone.md) in the guide walks through the setup, the first run and the
errors for somebody new to iOS. The app needs iOS 15.0 or newer.

```kotlin
klyph {
    entryPoint = "my.game.main"
    ios {
        bundleId = "com.example.mygame"              // required
        displayName = "My Game"                      // default: the project's name
        icon = layout.projectDirectory.file("icon.png") // optional, 1024 by 1024 PNG
        teamId = "ABCDE12345"                        // the klyph.ios.teamId property wins over it
        orientation = landscape                      // the default; or portrait, or any
    }
}
```

| Property | Meaning |
|---|---|
| `bundleId` | The app's id: letters, digits, hyphens and periods, in at least two parts. An id belongs to the first Apple team that signs it, so pick one under a domain or name of your own. `-Pklyph.ios.bundleId` replaces it for one run, in every game of the build that sets one. |
| `displayName` | The name under the icon on the home screen. It may not hold a `$`, which Xcode would replace. |
| `icon` | A PNG of 1024 by 1024 pixels; Xcode makes every smaller size from it. Without it the app has the system's blank icon. A missing file, one that is not a PNG or one of another size stops the app builds before anything links. |
| `orientation` | Which way the phone or iPad is held: `landscape`, the default, `portrait` or `any`, written as a bare name inside the block. Landscape allows both ways round; portrait is the right way up on an iPhone and both ways round on an iPad; `any` allows all of these. It goes into the app's `Info.plist`, so the launch screen comes up the right way, and the engine reads nothing about it at run time. A turn publishes `WindowResized` and `WindowSafeAreaChanged` when the size or the area changes, as between portrait and landscape, and may publish nothing between the two landscapes. A game locked to an orientation runs full screen on an iPad, with no Split View. |
| `teamId` | The id of the Apple team that signs the phone build: ten capital letters and digits, not the team's name. Keep it out of the repository with a line `klyph.ios.teamId=ABCDE12345` in `~/.gradle/gradle.properties`. That property wins over `teamId`, so a contributor signs a project whose build file names its owner's team; since the line then applies to every build on the machine, a phone build prints the team it signs with and where the id came from, as in `Signing with team ABCDE12345, from the Gradle property klyph.ios.teamId.` Without an id, `checkIosSetup` and the phone tasks print that line for the team of every Apple Development certificate in the keychain, or say how Xcode makes one; the plugin uses no id you did not set and never writes the file. |

Nothing else needs installing: Xcode builds and signs the app, and `xcrun` and `devicectl` come
with it. The bundle id adds the iOS targets to every build on such a Mac, so the IDE sees them
and their executables link with `assemble`. A library module the game depends on needs
`klyph { targets = listOf("host", "ios") }`; see [Libraries](#libraries). Every iOS executable is stamped with the installed
iPhone SDK's version, which keeps new phones from showing the app letterboxed.

| Task | What it does |
|---|---|
| `checkIosSetup` | Checks what a game on a phone needs and prints one line each, `ok`, `FAIL`, `UNKNOWN` or `note`, with the fix for what is missing; see [First run on an iPhone](#first-run-on-an-iphone). It fails after the last line when one is not met. |
| `runIosDevice` | Builds the release app like `assembleIosDevice`, installs it on the phone and runs it, with the game's output in the terminal; the task fails unless the game exits with code 0. Release because a debug build runs too slowly on a phone to judge a game by. See [Running on a phone](#running-on-a-phone). |
| `runIosDeviceDebug` | The same with the debug executable. |
| `assembleIosDevice` | Links the release executable and builds and signs the app for the paired iPhone or iPad, cable before Wi-Fi. Release is the default because a debug build runs too slowly on a phone to judge a game by. Needs the team id. |
| `assembleIosDeviceDebug` | The same with the debug executable. |
| `assembleIosSimulator` | Builds the iOS Simulator app from the release executable, unsigned, so it needs no team id and no phone. Use it to check that the app builds, such as in CI. |
| `assembleIosSimulatorDebug` | The same with the debug executable. |
| `openIosProject` | Links the phone executables, writes the Xcode project and opens it in Xcode, for its debugger and Instruments. Xcode builds from the executables linked then; run the task again after changing the game. When one is missing, Xcode's issue list names the Gradle command that links it. |
| `generateIosProject` | Writes the Xcode project alone. The other tasks run it. |

The tasks exist in a project whose build file has an `ios { }` block. The phone tasks start with two
helpers, whose names show up in their output: `selectIosDevice` picks the phone, and `checkIosRun`
checks the run properties before anything links.

The phone builds pick the paired iPhone or iPad, one on a cable before one on Wi-Fi, print which
they chose and which unpaired phone they left out, and stop when two are equally close;
`-Pklyph.ios.device=<name or UDID>` picks one. A phone with Developer Mode off stops the build
with where to turn it on (Settings, Privacy & Security, Developer Mode; the phone restarts).

Everything goes to `build/klyph/ios/`: `<project>.xcodeproj`, `Info.plist`, `Assets.xcassets`
with the icon, a copy of `assets/` (less `assetExcludes`), Xcode's build folder `derived/` and
the `xcodebuild` output in `logs/<task>.log`. Each task prints where the `.app` and the log are,
and a failed build prints Xcode's `error:` lines. Every build starts from a new `.app`, so files
of an earlier build, such as a removed icon's images, do not linger, and the builds of one Gradle
run take turns, since two `xcodebuild`s in one `derived/` folder fail. The project is written
again whenever a setting changes, so change the build file, not the project. The app's version
is the leading numbers of the project's `version` (`1.6.0-alpha01` gives `1.6.0`, no version gives `1.0`), with build number 1.
The app runs in the orientations `orientation` allows, fills the screen with a generated launch
screen, hides the status bar from the launch on, and asks for 120 Hz where the phone has it.
Every system swipe from an edge takes two: leaving the app, Control Center and the notifications.
So a thumb on an on-screen control near an edge does not leave the game.
Low Power Mode holds the display at 60 Hz, so a game that runs at half its usual frame rate on a
phone is most often a phone in that mode.

Off a Mac, or on a Mac with only the Command Line Tools, the block is accepted, the desktop
tasks work as before, and the iOS tasks stop with a sentence that says what to install.

### First run on an iPhone

Xcode cannot do the first steps for you, and its own errors, such as "Your team has no devices
from which to generate a provisioning profile", do not say which step is missing.
`./gradlew checkIosSetup` checks them in this order and prints one line each:

1. Xcode 26.0 or newer from the App Store, selected with
   `sudo xcode-select -s /Applications/Xcode.app/Contents/Developer`. A `DEVELOPER_DIR` in the
   shell wins over `xcode-select`, and the Command Line Tools alone have no iPhone SDK.
2. An Apple Development certificate. Sign in to Xcode with your Apple ID under Xcode, Settings,
   Accounts, then press Manage Certificates there and add an Apple Development certificate.
3. The team id. `checkIosSetup` prints the line to add to `~/.gradle/gradle.properties` for each
   team that has a certificate, such as `klyph.ios.teamId=ABCDE12345`, with the team's name, so
   you can tell two teams apart.
4. The phone. With Xcode open, plug the phone into this Mac with a cable, unlock it and tap Trust.
5. Developer Mode, on the phone under Settings, Privacy & Security, Developer Mode. The switch
   appears there only after the phone was connected to a Mac running Xcode. The phone restarts,
   then asks once more to turn Developer Mode on, with the passcode; dismissing that leaves it off.
6. `./gradlew runIosDevice`. The phone refuses the first launch until it trusts the developer: on
   the phone, Settings, General, VPN & Device Management, the Apple Development entry, Trust. The
   phone must be online for that. Run the task again; the app is already installed.

```
What running the game on an iPhone needs, in the order to set it up:
ok      Mac: macOS 27.2 on Apple silicon.
ok      Xcode selected: /Applications/Xcode.app/Contents/Developer.
ok      Xcode version: 27.1; klyph's iOS build is tested with 26.0 and newer.
ok      iPhone SDK: 27.1.
ok      Signing certificate: team ABCDE12345 (Jane Doe), valid until 2027-12-09.
FAIL    Team id: not set. Add this line to ~/.gradle/gradle.properties for the team of your certificate, team ABCDE12345 (Jane Doe), valid until 2027-12-09:
            klyph.ios.teamId=ABCDE12345
ok      iPhone: Jane's iPhone (iPhone 17 Pro, iOS 27.2.1, wired), paired with this Mac.
ok      Developer Mode: on.
note    Phone lock: the phone reports itself locked; runIosDevice asks for the unlock if it still is.
ok      Provisioning profile: no phone app built yet; runIosDevice signs one with a new profile.
```

Once an app is built, the last line is the end of its provisioning profile; the line says so a
day ahead, and `FAIL` once it has ended. `UNKNOWN` marks a line whose tool could not answer, such
as the phone lines when `devicectl` cannot list the devices, or the lock line when this Mac could
not reach the phone twice in a row; it counts as not met. A `note`, such as whether the phone
reports itself locked, counts as nothing; that report can lag behind the phone by a second or
two, so the launch decides. With a team id set, the team id line names where it came from, as in
`ok      Team id: ABCDE12345, from the Gradle property klyph.ios.teamId.`, since that property
wins over `ios { teamId }`, and the certificate line
fails when the keychain holds certificates of other teams only, as a mistyped id would, and
names the `klyph.ios.teamId` line of each team it has. With no certificate at all it stays `ok`
and says so, since `assembleIosDevice` makes one when Xcode is signed in to that team. A build that cannot make an
app at all, such as one without a bundle id or with `-Pklyph.targets=host`, adds a `FAIL` line
named `Build` with its stop. The task reads the keychain and asks the phone only when it runs,
and changes nothing. It does not look for an iOS Simulator runtime, as games do not run in the
simulator yet.

A free team, an Apple ID without the paid Apple Developer Program, has limits: at most 3 of its
apps on a phone at a time, at most 10 new app ids in 7 days (every bundle id is one), and
profiles that last 7 days. When the profile ends, the installed game no longer opens from its
icon; `runIosDevice` signs it again with a new profile. In the klyph repository, `games:flipper`, `games:roller`, `games:shooter`, `games:squish`, `games:topple` and
`sandbox` have bundle ids under the project's own prefix, which only its team can sign. To run them, put a prefix of
your own in `~/.gradle/gradle.properties`:

```
klyph.ios.bundleIdPrefix=com.example.yourname
```

`assembleIosDevice` and `runIosDevice` make the checks that apply to them first and print only
what fails, in the same words: an Xcode older than 26.0, no phone, an unpaired one and one with
Developer Mode off stop them before anything links. A missing certificate is only a warning
there, in the same words as `checkIosSetup`, since `xcodebuild` makes one when Xcode is signed
in to the team's Apple ID. Without a
team id they stop with the lines `checkIosSetup` prints.

### Running on a phone

```
./gradlew runIosDevice                                   # the release build on the paired iPhone
./gradlew runIosDevice -Pklyph.autopilot=1 -Pklyph.seconds=10
./gradlew runIosDevice -Pklyph.frames=300 -Pklyph.screenshot=120:build/phone.png
```

`runIosDevice` prints the phone it installs on and the bundle id it launches, ends a copy of the
game that still runs there, then streams the game's standard output and error to the terminal
line by line until it exits. The task reports the game's exit code and fails unless it is 0, so
an autopilot's failed `check` fails it as on the desktop. Runs take turns: two run tasks in one
command, or a root `runIosDevice` in a build of several games, run one after the other. It also fails when iOS ends the game
before it ends by itself. A game closed from the app switcher while it is on screen exits with
code 2, and the task says it was closed; signal 9 is what a game gets that iOS ends while it is
suspended in the background, that a new install replaces or that uses too much memory. Either way
no SHUTDOWN system runs, so an autopilot's check at exit does not run either; let it end by
itself with `klyph.frames` or `klyph.seconds`. Ctrl-C, or cancelling the build in the IDE, asks the game to quit as Ctrl-C in a
terminal would, and ends `devicectl` within about 6 seconds whatever it does; the next run is
never blocked by a copy left running. `devicectl`'s output goes to `build/klyph/ios/logs/`, the
game's console in `runIosDevice.console` (`runIosDeviceDebug.console` for the debug task).

A locked phone refuses the launch. The task then prints `Unlock <phone> to start the game;
waiting up to a minute.` and launches again as soon as the phone is unlocked, and every 10 seconds
in case the phone does not say. After a minute it stops; the app is installed, so the next run is
quick. Ctrl-C ends the wait at once.

A phone left idle for a while sometimes cannot be reached at first (`devicectl`'s
CoreDeviceError 4000, "A connection to this device could not be established."), and answers a
few seconds later. When the install or the launch meets that, the task prints `Could not reach
<phone>; trying once more.`, waits 3 seconds and tries again; a second failure stops it with
what to do: wake and unlock the phone, keep it on the same Wi-Fi as the Mac or use the cable.

The first launch of an app signed by a personal team is refused until the phone trusts the
developer. The task then stops and says where: on the phone, Settings, General, VPN & Device
Management, the Apple Development entry, Trust. Run the task again; the app is already
installed. The phone gives the same reason for an app whose profile has ended, but the task
signs the app moments before it launches it, so there trust is the cause to look at.

The `-Pklyph.<name>` run properties of the [Gradle properties](#gradle-properties) table, and
every `KLYPH_*` variable of the shell, reach the game on the phone as they are, a property winning
over the variable of the same name. A path in them is a path on the phone, so an absolute one,
which names a place on the Mac, stops the run before anything links, and so does a
`klyph.screenshot` not of the form `<frame>:<path>` with the frame counted from 1, which the game
would ignore. A relative `klyph.screenshot` path, such as `120:build/phone.png`, is saved in the
game's save folder on the phone (`app.storage`), which prints
`klyph: frame capture build/phone.png saved to <full path>`; the task copies the file back to
that path under the root project folder and prints where it went. When the game ends before that
frame, or was built with a klyph older than 1.6, the task says no screenshot came back and still
reports the game's exit code. A relative `klyph.music`
path is read from inside the app, where `assets/` is, as in `-Pklyph.music=assets/music.ogg`.

## Building the plugin

```
./gradlew -p klyph-gradle-plugin check                  # from the repository root: unit and TestKit tests
./gradlew -p klyph-gradle-plugin publishToMavenLocal
./gradlew -p klyph-gradle-plugin publishToMavenLocal -Pklyph.version=0.2.0-SNAPSHOT
```

The plugin's version is `1.5.0` unless `-Pklyph.version` overrides it, like the engine's. The
root `publishToMavenLocal` does not publish the plugin, which is a separate included build; run
it with `-p klyph-gradle-plugin` as above, or as `:klyph-gradle-plugin:publishToMavenLocal` from
the root. Command-line `-P` properties reach the included build, so `-Pklyph.version` sets the
same version for the engine and the plugin either way.

Publishing to Maven Central goes through `com.vanniktech.maven.publish`
(`publishToMavenCentral`) with the credentials and signing key in `~/.gradle/gradle.properties`.
