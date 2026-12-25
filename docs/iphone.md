<!-- Snippets: samples/src/nativeTest/kotlin/samples/guide/Iphone.kt -->
# Run on your iPhone

This page takes a klyph game that runs on your Mac and puts it on your own iPhone, with a free Apple
ID and no knowledge of iOS development. You set up the Mac and the phone once, and a Gradle task
says at each step what is still missing. After that, `./gradlew runIosDevice` builds the game,
installs it and starts it.

Running on an iPhone is new in klyph 1.6, whose pre-release `1.6.0-alpha01` is on Maven Central. The
pre-release does everything up to [What differs on a phone](#what-differs-on-a-phone), except the
`orientation` setting. Of that last part it has `app.storage`, `onSuspend` and the rule about code
after `runApp`; the rest comes with the 1.6 release.

## What you need

- **A game that runs on this Mac** with `./gradlew run`, such as the one from
  [Getting started](getting-started.md).
- **An Apple silicon Mac with Xcode 26.0 or newer**, from the App Store. The Command Line Tools alone
  are not enough, because the iPhone SDK comes with Xcode.
- **An iPhone with iOS 15 or newer, and a cable.** The cable pairs the phone with the Mac. Once they
  are paired, the tasks also find the phone on the same Wi-Fi and use the cable when both are there.
- **An Apple ID.** A free one works; the paid Apple Developer Program is not needed.

Apple limits a free Apple ID in three ways:

- At most 3 apps signed with it can be on a phone at a time.
- It can register at most 10 new app ids in 7 days. Every bundle id you try is one, so pick one and
  keep it.
- The provisioning profile, Apple's permission for the app to run on your phone, lasts 7 days. See
  [After seven days](#after-seven-days).

## Set up once

First tell the build about the app. In `build.gradle.kts`, move the plugin and every klyph
dependency to the pre-release and add an `ios { }` block with a bundle id, the name Apple knows
your app by:

```kotlin
plugins { id("com.eventslooped.klyph") version "1.6.0-alpha01" }
klyph {
    entryPoint = "mygame.main"
    ios {
        bundleId = "com.example.mygame"
    }
}
kotlin { sourceSets.nativeMain.dependencies { implementation("com.eventslooped.klyph:klyph:1.6.0-alpha01") } }
```

Replace `com.example` with a domain or a name of your own. A bundle id belongs to the first Apple
team that signs it, so an id somebody else has used does not work for you. The iOS tasks exist only
in a project with an `ios { }` block. Then run:

```
./gradlew checkIosSetup
```

It prints one line for each thing the phone needs, in the order to set them up, and changes nothing.
`ok` is done, `FAIL` is missing and says what to do, `UNKNOWN` means a tool could not answer, and
`note` is for your information. Fix the first line that fails, run it again, and go on until the
last line says `All 9 requirements are met`. The steps below go through the lines in that order.

### Xcode

Install Xcode from the App Store and open it. If the `Xcode selected` line fails, the Mac still uses
the Command Line Tools. This command switches it to Xcode and asks for your Mac password:

```
sudo xcode-select -s /Applications/Xcode.app/Contents/Developer
```

### Your Apple ID in Xcode

In Xcode, open Settings from the Xcode menu, go to Apple Accounts (Accounts in older versions of
Xcode) and sign in with your Apple ID. Then press Manage Certificates there and add an Apple
Development certificate. The next `checkIosSetup` shows it with your team, which for a free Apple ID
is a team of one with your name:

```
ok      Signing certificate: team ABCDE12345 (Jane Doe), valid until 2027-12-09.
```

### The team id

The build signs the game with your team and needs the team's id, ten capital letters and digits.
`checkIosSetup` finds it in the certificate and prints the line to copy:

```
FAIL    Team id: not set. Add this line to ~/.gradle/gradle.properties for the team of your certificate, team ABCDE12345 (Jane Doe), valid until 2027-12-09:
            klyph.ios.teamId=ABCDE12345
```

Put that line in `gradle.properties` in the `.gradle` folder of your home folder, and create the
file if there is none. The project has a `gradle.properties` too. Leave the id out of that one, so
it does not end up in your repository. The line serves every klyph game on this Mac.

### The phone

With Xcode open, plug the phone into the Mac, unlock it and tap Trust when it asks about this
computer. The `iPhone` line then names the phone and ends with `paired with this Mac`.

### Developer Mode

An iPhone runs an app you built yourself only in Developer Mode. On the phone, open Settings,
Privacy & Security, Developer Mode, and turn it on. The switch appears there only after the phone
was connected to a Mac running Xcode. The phone restarts and then asks once more whether to turn
Developer Mode on. Agree and enter your passcode; dismissing the question leaves it off.

### The first launch

Keep the phone unlocked and run:

```
./gradlew runIosDevice
```

The task builds the game, installs it and tries to start it. The first build also downloads SDL
for iOS, once. The phone refuses the first time, because it does not trust you as a developer yet,
and the task stops with a message that begins
`The phone refused to start com.example.mygame for its signature, entitlements or profile.` The icon
is on the home screen by then. On the phone, open Settings, General, VPN & Device Management, tap the
Apple Development entry and tap Trust. The phone must be online for that. Run the task again, and
the game starts.

## The build file

The `ios { }` block has four more settings, all optional:

```kotlin
klyph {
    entryPoint = "mygame.main"
    ios {
        bundleId = "com.example.mygame"
        displayName = "My Game"                         // under the icon; the project's name by default
        icon = layout.projectDirectory.file("icon.png") // a PNG of 1024 by 1024 pixels
        orientation = landscape                         // the default; or portrait, or any
    }
}
```

Without an `icon` the app has the system's blank one. `orientation` needs the 1.6 release: leave
the line out with `1.6.0-alpha01`, where the app turns with the phone. The fourth, `teamId`, sets
the team in the build file. The `klyph.ios.teamId` line from the setup wins over it and stays out of
the repository, so prefer the line.

The block does not get in the way on Windows and Linux, where the game builds for the desktop as
before and only the iOS tasks stop. A game split into modules needs one more line in each library
module; see Libraries in the
[plugin's README](https://github.com/inemtsev/klyph/blob/main/klyph-gradle-plugin/README.md#libraries),
which is also the reference for every iOS setting and task.

## Run the game

| Command | What it does |
|---|---|
| `./gradlew checkIosSetup` | Checks the Mac and the phone and prints what is missing. |
| `./gradlew runIosDevice` | Builds the release version, installs it and runs it. |
| `./gradlew runIosDeviceDebug` | The same with the debug version, which runs too slowly on a phone to judge a game by. |
| `./gradlew openIosProject` | Opens the game as a project in Xcode, for its debugger and Instruments. Run it again after changing the game. |

`runIosDevice` prints what the game prints, line by line, until the game ends. A game that quits by
itself exits with code 0 and the task passes. Ctrl-C in the terminal asks the game on the phone to
quit. When you close the game from the app switcher instead, the task fails and says so, which does
no harm. The game stays installed, and its icon starts it without the Mac.

With several phones paired, the task takes one on a cable before one on Wi-Fi. To choose yourself,
give the phone's name, or its UDID, which the task prints:

```
./gradlew runIosDevice "-Pklyph.ios.device=My iPhone"
```

The settings that `-Pklyph.` properties give a desktop run reach the phone too, as long as `main`
builds its config with `AppConfig.fromEnvironment`; [Getting started](getting-started.md) lists them
under Settings from the environment. This run ends by itself after ten seconds and shows the debug
overlay, which F3 shows on a desktop:

```
./gradlew runIosDevice -Pklyph.seconds=10 -Pklyph.overlay=1
```

A screenshot comes back to the Mac. This one is frame 120, saved as `build/phone.png` in the
project folder:

```
./gradlew runIosDevice -Pklyph.frames=300 -Pklyph.screenshot=120:build/phone.png
```

The path must be a relative one, and the run must last longer than the frame you ask for.

## After seven days

A free Apple ID's profile ends seven days after it was made. From then on the installed game no
longer opens from its icon. Nothing is broken: connect the phone and run `./gradlew runIosDevice`
again, which signs the game with a new profile and installs it. If the phone then refuses to start
the game, trust the developer once more, as in [The first launch](#the-first-launch).
`checkIosSetup` shows when the profile ends, and in the last 24 hours the line says how many hours
are left.

## When something goes wrong

Search this list for the message you see. Where a message names your phone, your bundle id or a path,
the list shows an example or `…`. The task usually says the same fix after the part quoted here, and
`./gradlew checkIosSetup` tells you which step of the setup is missing.

### Xcode and signing

- `iOS apps build only on a Mac with Xcode, and this machine builds linuxX64.`: Run the iOS tasks on a
  Mac. The desktop tasks work here as before.
- `This Mac has no iPhone SDK: xcrun --sdk iphoneos --show-sdk-version failed`, or
  `xcode-select picks /Library/Developer/CommandLineTools, the Command Line Tools, which hold no iPhone SDK.`,
  or `tool 'xcodebuild' requires Xcode, but active developer directory` … `is a command line tools instance`.
  Install Xcode and select it, as in [Xcode](#xcode) above.
- `DEVELOPER_DIR=… in the shell picks …, and it wins over xcode-select.`: Your shell sets
  `DEVELOPER_DIR`. Run `unset DEVELOPER_DIR` and take it out of your shell's startup file.
- `Xcode … is older than 26.0`: Update Xcode from the App Store.
- `The keychain holds no Apple Development certificate.`, or
  `Every Apple Development certificate in the keychain has ended`, or
  `No Apple Development certificate in the keychain can sign`. Add a certificate in Xcode, as in
  [Your Apple ID in Xcode](#your-apple-id-in-xcode).
- `runIosDevice signs the app with your Apple team, and no team id is set.`: Copy the
  `klyph.ios.teamId` line the message ends with into `~/.gradle/gradle.properties`.
- `The team id "…" from … is not ten capital letters and digits`: The value is a team's name or has a
  typo. `checkIosSetup` lists the ids of your certificates.
- `and the keychain holds no certificate of that team`: The team id has a typo, or it belongs to a
  second team that has no certificate on this Mac yet. The message lists the ids that have one.
- `The keychain holds no certificate of team ABCDE12345 yet.`: The build goes on after this warning,
  and Xcode makes the certificate if it is signed in to that team's Apple ID.
- `Your team has no devices from which to generate a provisioning profile`: This one is Xcode's own
  and does not say what is missing. Run `checkIosSetup`, which does.
- `xcodebuild failed with exit code …`: Xcode's own error lines follow, and the path of the whole log.

### The phone

- `No iPhone or iPad is connected.`: Plug the phone in with a cable, unlock it and tap Trust.
- `… is not paired with this Mac.`: The same: cable, unlock, Trust.
- `… has Developer Mode off, so it runs no app built here.`: Turn it on, as in
  [Developer Mode](#developer-mode).
- `Several iPhones or iPads are equally close`: Pick one with `-Pklyph.ios.device=<name>`.
- `No iPhone or iPad matches -Pklyph.ios.device=…`: The message lists the phones the Mac knows. Copy
  the name from there.
- `devicectl took too long to list the devices, as it can once after an Xcode update`: Run the task
  again.
- `Could not reach …; trying once more.`: The Mac could not connect to the phone, as happens with one
  left idle for a while. If the second try fails too, the task stops with
  `This Mac could not reach the phone, twice in a row.` Wake and unlock the phone, use the cable or
  the same Wi-Fi as the Mac, and run the task again.

### Starting the game

- `Unlock … to start the game; waiting up to a minute.`: Unlock the phone, and the game starts. After a
  minute the task stops with `The phone stayed locked, so it did not start com.example.mygame.` The
  game is installed, so unlock the phone and run the task again.
- `The phone refused to start com.example.mygame for its signature, entitlements or profile.`, or, from
  Apple's tool, `its profile has not been explicitly trusted by the user`. Trust the developer on the
  phone, as in [The first launch](#the-first-launch).
- `The provisioning profile of my-game.app (Release) ended …, so the phone no longer opens the game.`:
  Run `runIosDevice` again; see [After seven days](#after-seven-days).
- `com.example.mygame was closed on the phone or ended by iOS before it ended by itself`: You closed the
  game from the app switcher. For a run that must pass, let the game end by itself with
  `-Pklyph.seconds` or `-Pklyph.frames`.
- `com.example.mygame was ended by signal 9 (SIGKILL)`: iOS ended the game while it was in the
  background, a new install replaced it, or it used too much memory.
- `com.example.mygame exited with code 1.`: The game threw an exception, which is printed above the
  message.
- `The screenshot … was not written`: The run ended before that frame, or `main` does not use
  `AppConfig.fromEnvironment`.

### The build file

- `Building an iOS app needs a bundle id.`: Add `bundleId` to the `ios { }` block.
- `The bundle id "…" from klyph { ios { bundleId } } may hold only letters, digits, hyphens and periods`:
  Use at least two parts with a period between them, such as `com.example.mygame`.
- `The icon … from klyph { ios { icon } } is 512 by 512 pixels.`: Export the icon as a PNG of 1024 by
  1024 pixels. The messages for a missing file and for one that is not a PNG begin the same way.
- `leaves out iosArm64 or iosSimulatorArm64, which the iOS app tasks link`: Drop `-Pklyph.targets` or
  `-Pklyph.target` from the command, or pass `-Pklyph.targets=host,ios`.
- `No matching variant of project ':core' was found.`: The library module `core` does not build for iOS.
  Add `klyph { targets = listOf("host", "ios") }` to its build file.
- `saves to a path on this Mac, which an app on a phone cannot write to`: Give `-Pklyph.screenshot` a
  relative path, such as `120:build/phone.png`.
- `is not of the form <frame>:<path>, with the frame counted from 1`: The screenshot setting needs both
  parts, as in `-Pklyph.screenshot=20:shot.png`.

## What differs on a phone

The same `main` runs on the phone, and the game fills the screen. These are the things a desktop game
has to change or know about.

### Fingers

A phone has no keys, so everything the player does with a key needs a touch. A tap already works
where the game reads a click: the first finger moves the mouse and holds its left button. For more
than one finger, read `app.input.fingers`. [Input](input.md#fingers) explains both, and how to try
touch on the Mac with `./gradlew run -Pklyph.touch=1`.

### Sticks and buttons

A game that reads a gamepad plays on the phone once you declare the sticks and buttons it uses. klyph
draws them on the screen and lists them as a gamepad in `app.input.gamepads`. The ship of
[Getting started](getting-started.md) has its stick already. If your own game reads a gamepad's left
stick and has no stick on the screen yet, add this line to its setup block:

<!-- snippet: touch-gamepad -->
```kotlin
addTouchGamepad { leftStick() }
```

Each button press gives the player a light tap in the hand. For the game's own moments, such as a
hit, call `app.haptics.play()`. See Touch gamepad and Haptics in [Input](input.md#touch-gamepad).

### A design size

A phone's screen is small in points: an iPhone 17 Pro held sideways is 874 by 402. A game laid out
for a 1280 by 720 window shows only a part of itself there. With a design size, klyph scales what
you draw to fit any screen. The ship of [Getting started](getting-started.md) has one already. In a
game of your own without one, add `designSize` to the `AppConfig` and place things in the design's
units, as the ship does here:

<!-- snippet: design-size -->
```kotlin
val config = AppConfig.fromEnvironment(
    AppConfig(title = "My game", width = 1280, height = 720, designSize = DesignSize(1280, 720)),
)
runApp(config) {
    // The middle of the design on every screen. window.width and window.height stay in points.
    val ship = world.create()
    world.add(ship, Transform, Transform(x = 640f, y = 360f))
    world.add(ship, Sprite, Sprite(assets.region("ship.png")))
}
```

[Text, canvas and overlay](text-canvas-and-overlay.md#a-design-size) describes the modes for screens
of another shape.

### The camera housing and the corners

The camera housing, the rounded corners and the home indicator cover parts of the screen. With a
design size, a HUD drawn inside the design rectangle is clear of them. Without one, place it inside
`app.window.safeArea`. What should cover everything the player sees, such as the dimmer of a pause
screen, uses `app.window.visibleArea`. See Placing a HUD in
[Text, canvas and overlay](text-canvas-and-overlay.md#placing-a-hud).

### Saving

A phone suspends a game when the player leaves it and may end it later without telling it. Save in
an `app.onSave { }` action with `app.storage`. The action runs as the game goes to the background, and
after the last frame of a run on a desktop, so one place serves both. `app.onSuspend { }` runs on a
phone only, right after `onSave`, for work a desktop does not need. See Saving in
[Shipping](shipping.md#saving).

### Pausing

`app.isActive` turns `false` when Control Center, the notification list, the app switcher or the lock
screen covers the game. Push a pause scene then, and let the player end the pause with a tap. Do not
resume when `app.isActive` turns `true` again, because a phone being locked makes the game active for
a moment on the way. [Shipping](shipping.md#saving) has the code.

### Sound

The game goes quiet in Silent mode, and music the player has on from another app keeps playing under
the game's sound. A game that is about its sound can ask to be heard in Silent mode with
`AppConfig(audio = AudioConfig(category = AudioCategory.PLAYBACK))`. A call or an alarm stops the
sound, and klyph brings it back afterwards. See On an iPhone in [Audio](audio.md#on-an-iphone).

### The end of main

On an iPhone nothing after `runApp` in `main` runs, because the app ends there. Put code for the end
of a run in a SHUTDOWN system, which runs on every system:

<!-- snippet: shutdown -->
```kotlin
runApp(config) {
    addSystem(Phase.SHUTDOWN) { app -> println("Played for ${app.time.elapsed}") }
}
// On a desktop this line is reached. On an iPhone it is not.
```

SHUTDOWN runs when the game quits by itself. On an iPhone it does not run when the player closes the
game or iOS ends it, so save in `onSave` and not there.

## What is not there yet

- **The iOS Simulator.** Games do not run in it yet, because SDL's GPU API does not start there
  ([libsdl-org/SDL#16930](https://github.com/libsdl-org/SDL/issues/16930)). `assembleIosSimulator`
  builds an app for it, which is good for checking that the game builds, but the app shows no
  picture. Use a real phone.
- **iPad layouts.** The tasks accept an iPad, but nothing in klyph is laid out for one, and the iPhone
  support has been tried on an iPhone 17 Pro only.
- **The App Store.** klyph does not upload to the App Store or TestFlight; that is
  [issue #116](https://github.com/inemtsev/klyph/issues/116). A paid Apple Developer team has not been
  tried either; everything here was run with a free Apple ID.
- **Android.** It is planned for a later release.

## See also

- The Gradle plugin's
  [README](https://github.com/inemtsev/klyph/blob/main/klyph-gradle-plugin/README.md#ios-apps), the
  reference for the `ios { }` block and the iOS tasks
- [App](../klyph/klyph.app/-app/index.html), for `isActive`, `onSave` and `onSuspend`
- [App.addTouchGamepad](../klyph/klyph.app/add-touch-gamepad.html) and
  [Haptics](../klyph/klyph.app/-haptics/index.html)
- [DesignSize](../klyph/klyph.render/-design-size/index.html)
- [AudioCategory](../klyph-platform/klyph.platform/-audio-category/index.html)
- Next: [Performance](performance.md)
