# klyph

A Kotlin library written in the style of the Kotlin standard library.

Every public declaration must follow the API style spec. Read it before adding
or changing public API, and run its review checklist before finishing a change.

@API_STYLE.md

## Build and run

Kotlin/Native, plus a JVM target that only `klyph-platform`, `klyph`, `klyph-physics` and `samples`
have, not published yet, which Android will run on. By default the build configures the host's own target
(macosArm64, linuxX64, linuxArm64, mingwX64); `-Pklyph.targets` picks others, `iosArm64` and
`iosSimulatorArm64` among them on a Mac (see Publishing below). The target name `ios` selects
both iOS targets on a Mac with the iPhone SDK (`xcrun --sdk iphoneos --show-sdk-version`
answers; the plugin's `IosSdkVersionSource`, run once per build and only when `ios` is named or
a bundle id set, kept in the root project's extra properties) and nothing anywhere else, with no
Apple tool run off a Mac; `ios` alone where it selects nothing stops with "No klyph target is
selected: …" saying why. A library builds for the host alone unless its `targets` name more; the
engine modules opt in through `klyph.native` (`targets = listOf("host", "ios")`), so on such a
Mac every build of them compiles iOS and the first one on a fresh machine fetches
`SDL3.xcframework` (the opt-in is the only reason). A game with an `ios { }` bundle id adds both
iOS targets itself when neither `klyph.targets` nor `klyph.target` is given
(`KlyphTargets.resolve(addIos = …)`); a library it depends on without them fails the game's iOS
compile with Gradle's "No matching variant of project" error, which the plugin README's Libraries
section quotes with the fix. SDL3 is located automatically
(Homebrew, /usr/local, /usr); override with
`-Psdl3.prefix=<path>`. The library is taken from the prefix's `lib/` or, on Linux, the first of
`lib/`, `lib64/` (Fedora), `lib/x86_64-linux-gnu/` and `lib/aarch64-linux-gnu/` (Debian, Ubuntu)
that holds it (`Sdl3Locator.libraryDir` in the klyph plugin, which every module applies). The
root `gradle.properties` sets `klyph.sdl3.download=false`, so the engine build never downloads
the desktop SDL3: without an install it stops and names the folders it searched. `sdl3.prefix` is
for the desktop targets only. The iOS targets link the frameworks in `SDL3.xcframework`
(`ios-arm64`, `ios-arm64_x86_64-simulator`), which no package manager installs:
`-Psdl3.xcframework=<path>` names one, and without it the root task `fetchSdl3Xcframework` copies
it out of SDL's release `.dmg` into `<Gradle user home>/caches/klyph/sdl3/<version>/ios/`.
`klyph.sdl3.download=false` does not stop that fetch; pass `-Psdl3.xcframework` to build iOS
offline.

Modules: `klyph-platform` (SDL3 cinterop and the thin Kotlin API over it; the only module allowed
to import `kotlinx.cinterop`, `sdl3`, `stb`, `vorbis`, `cnames` or `platform.*`, and inside it
only the native source sets do (`nativeMain`, the per-target ones such as `iosMain`, and
`nativeTest`), while `commonMain`, `commonTest` and `jvmMain` cannot, since they also compile for
the JVM; its types are
written once in `commonMain`, which also builds for the JVM. Where one needs native work it calls an
internal `expect fun`, whose actual is in `<Name>.native.kt` in `nativeMain` and in `<Name>.jvm.kt`
in `jvmMain`. The JVM actuals reach SDL through JNI (see "The JNI library" below) and none is a
stub; what an Android game still lacks is listed there. A shared type holds a native handle as a `Long`, the GPU handle value
classes too, and default arguments and KDoc are on the shared declaration. `MappedFloats` is the
exception: `set` runs once per float of every sprite record, and holding its pointer as a `Long`
made sprite `extract` four times slower on native, so it holds a `MappedMemory`, an internal
`expect class` that is a pointer (`NativePtr`) in `nativeMain` and a `FloatArray` in `jvmMain`,
which `GpuDevice.unmap(buffer, floatCount)` copies to the mapped GPU memory in one JNI call. The
internal `TransferArrays` keeps one array for each transfer buffer's life, so a frame's mapping
allocates nothing, and `floatCount`, all by default, leaves the unused end of a staging buffer out
of the copy (the sprite pass gives it; native ignores it). `klyph-platform` alone builds with `-Xexpect-actual-classes`, for
this one internal type. `AudioDevice`'s audio thread is each platform's own: the callback SDL calls, the
buffer it fills and the call into `AudioRenderer.render` are in `AudioDevice.native.kt`, and on the
JVM in `audio.c` and `AudioDevice.jvm.kt` (see Audio), sharing
with the class only the `AtomicReference` that holds the renderer's first failure. `EventPump`
translates in `commonMain` over an internal `EventRecord`, one preallocated object of primitive
fields that a poll fills from one SDL event, and asks the platform for the rest through an internal
`EventSource`: the queue, the touch emulation hints, the gamepads, a window's pixel density and safe
area, the lifecycle watch and its wake-up event. `SdlEventSource` in `EventSource.native.kt` answers
from SDL and `JniEventSource` in `EventSource.jvm.kt` through `events.c`, which copies an event's
fields into two arrays the source owns, `SdlTouchScreens` and `JniTouchScreens` are the two
`TouchScreens`, and the tests in
`commonTest` give the pump a fake source and hand-filled records, or have SDL queue real events
(`pushEvent` and the other `expect`s of `SdlTesting.kt`; on the JVM they are in
`src/jvmTest/c`, a library of its own that `compileJniTestLibrary` builds and nothing ships). `MainRunner` is still wholly in
`nativeMain`. Shared code
reads SDL's constants from `klyph.platform.sdl`, a checked-in file that
`python3 tools/gen-sdl-constants.py [SDL include folder]` (Homebrew's by default) writes together
with the native test that holds each constant to cinterop's and `src/jvmMain/c/sdlconstants.c`,
C assertions that hold it to the headers `libklyphjni` is compiled against, so add a name to the
script and run it; for an enum shared code prints by name, `TextureFormat`'s, the script reads every name from
the header into a table, which the test holds to cinterop's entries; its engine-only
plumbing, the GPU wrappers, `EventPump`, `AudioDevice`, `AudioRenderer`, `Sdl.init`/`quit`, `Sdl.isTouchFirst`, the
`Window` factory, `CompiledShader`, `FrameCapture`, `printError`, `LifecycleSignal` and `HapticDevice`, is marked
`@KlyphPlatformApi`, an opt-in that is an error without it, outside the 1.0 promise; `klyph`,
`sandbox` and `benchmarks` opt in in their build files, the games never do; `HapticDevice.tapPhone(strength)`,
0 to 1 by `require`, 0 doing nothing, taps the phone through the internal `expect fun phoneMotorOrNull():
PhoneMotor?`, the module's one code that differs between native targets: its actual in `src/iosMain` returns `null` unless
`UIDevice.currentDevice.userInterfaceIdiom` is the phone's and otherwise holds a heavy
`UIImpactFeedbackGenerator` (`impactOccurredWithIntensity`, not prepared when made, prepared after each
tap; SDL has no haptic device for the phone), and `src/macosMain`, `src/linuxMain`, `src/mingwMain` and
`src/jvmMain` each return `null`; `EventPump.rumbleGamepads(strength)`, the same range, runs `SDL_RumbleGamepad` with both motors
at the strength for 100 ms on the open gamepads whose `SDL_PROP_GAMEPAD_CAP_RUMBLE_BOOLEAN` was true when
they opened, which the pump keeps with the open ones in arrays walked by index (`OpenGamepads`); these are the default hierarchy template's source sets, so no build script names them, a build
without the iOS targets never sees `iosMain`, and a new target without an actual fails to compile), `klyph` (the engine, no interop and no per-target code: all of it is in `commonMain`;
its `klyph.app` package owns the frame loop, which games and executables enter through `runApp`;
systems get `app.assets`, which loads from `assets/` next to the executable unless
`AppConfig.assetRoot` overrides it, `app.camera`, which sprites are drawn through, in screen units at zoom 1 on every display
(points, or with `AppConfig.designSize = DesignSize(w, h, ScaleMode)` design units: one design size per game, scaled through
the projections at full resolution with no render texture by the internal `ScreenMapping`, which fits an internal `DesignFit`
(pure, pixel-based, the origin on whole pixels except in STRETCH, INTEGER in physical pixels and FIT's scale below 1) into the
area `ScreenMapping.update` takes in window points, kept as insets for `refit` and always cut to the window, which every
caller gives as the safe area read live (`Window.areaToFitInto` at startup, then the internal `WindowState` through a
`SafeAreaSource`), on a resize, a density change and a safe area change alike;
the public `DesignSize.visibleAreaOf(pixelWidth, pixelHeight)` returns a whole
window's visible area without one, with no insets and no density, which the visible area does not depend on; (0, 0) is the design rectangle's corner, the camera starts on its center, its viewport
(`Camera.viewportX`/`Y`, internal) is exactly `app.window.visibleArea` and `Camera.centerShiftX`/`Y` (internal) put its center
at the design center, so conversions, `visibleWidth`, the bounds clamp (each side's own reach) and the parallax and tile culling
(around `Camera.viewCenterX`/`Y`) use the uneven view; the visible rectangle in design units is kept in the `@KlyphPlatformApi`
`Window.visibleX`/`Y`/`Width`/`Height`; mouse and finger positions, events and the emulated mouse's clamp are converted at the
intake, and `Input` converts the held positions again, with no event, when `ScreenMapping.version` moves; the sprite pass refits
when the swapchain it acquired is not the size the last resize gave, so a frame draws with one size; FIT and INTEGER clear to
black and draw the clear color as a `VisibleFill` quad under a scissor, so nothing reaches the bars; `Window.width`/`height` stay
points and the debug overlay stays point-sized at the safe area's corner, moved inside the visible area out of any bar, its
counts under its timings when the safe area, cut to the visible area, is too narrow for both side by side), `app.input`, the
keyboard, mouse, finger and gamepad state updated at the start of INPUT (`input.fingers`, a
read-only `List<Finger>` oldest touch first, one new `Finger` object per touch, safe to keep,
with `position`, `worldPosition`, `delta`, `isDown`, `isJustPressed`, `isJustReleased`, counting
fixed steps as keys do, `isCancelled` and `isOnTouchGamepad`; a lifted finger stays listed until a frame and a fixed
step have both seen its lift, at most ten are down and an eleventh is ignored, a focus loss
cancels them all, and the internal `Fingers` keeps them; `FingerPressed`, `FingerMoved` and
`FingerReleased` carry the finger and their own `x`/`y`, and `Input` itself publishes them and
every mouse event, the `FrameLoop` only the key, gamepad and window ones; klyph does SDL's mouse
emulation itself, `EventPump` turning `SDL_TOUCH_MOUSE_EVENTS` and `SDL_MOUSE_TOUCH_EVENTS` off
and skipping trackpad touches (`TouchScreens`, a direct device is a screen), the touches SDL makes
from the mouse or a pen and the mouse events it makes from touches, and reporting `FINGER_*` kinds
with `FingerId` and positions in points (screen units once `Input` converts them): with `AppConfig.mouseEmulation`/`input.mouseEmulation`
`FIRST_FINGER`, the default, the first finger down holds `MouseButton.LEFT` and moves the mouse
with the usual mouse events until it lifts, no other takes over and the next to touch drives it
(`mouse.fingerOrNull`, which keeps naming a lifted finger until a frame and a fixed step have seen
its release, a new driver replacing it and a real left press clearing it), as SDL did: a zero `MouseMoved` placing the mouse inside
the window (`ScreenMapping.windowLeft` to `windowRight`, the window less a point in screen units) before the press, the release where the mouse is,
and click counts within 500 ms and 32 points of the previous touch, timed by `EventPump.timestamp`;
a finger in a window whose size SDL cannot give is skipped on press and move and lifts where it
was (NaN from the pump); a change applying from the next touch, and the internal
`Input.keepsFromMouse`, asked as a finger touches, keeps one away (a generic seam; the touch gamepad
keeps its own fingers through `TouchGamepad.take`);
`input.lastUsedDevice`, an `InputDevice`, changes on a key press, a real mouse button or wheel, a
gamepad button or a stick crossing `deadZone`, and a finger press, never on mouse movement, and
starts as `TOUCH` where the `@KlyphPlatformApi` `Sdl.isTouchFirst` is `true`, on iOS and in the JVM
actual, which is Android's, or under touch simulation; `AppConfig.touchSimulation =
TouchSimulation.MOUSE`, `KLYPH_TOUCH=1`, makes the mouse's left button one finger that drives the
mouse as on a phone, with other buttons, the wheel and hovering ignored; `addTouchGamepad { leftStick();
rightStick(); button(GamepadButton.SOUTH, label = "JUMP") }` on `App` or `SceneBuilder` (one each, a
`require`; the top scene's wins, else the app's, `FrameIntake` handing `Scene.touchGamepad`, a
`TouchGamepadSpec`, to the internal `TouchGamepad` inside `Input` through `declare`, which applies
it before the events, so a new scene's first frame of touches meets its controls) declares an
on-screen gamepad: shown, listed first in `input.gamepads` as a new `Gamepad` named `klyph touch
gamepad` (ids counting down from `UInt.MAX_VALUE`, with `GamepadConnected`/`GamepadDisconnected`)
and fed through the same `ButtonStates` edges while `lastUsedDevice` is `TOUCH`; a key press or a
controller's button or stick hides it, releasing what it held, a controller that only connects
changes nothing, and the next finger, which stays the game's, brings it back; a button press gives a
haptic tap (see `app.haptics`); `TouchGamepad.take`
claims a finger as it touches (buttons first, on hit circles 8 points, or 10 for the small ones,
wider than drawn and never under 22 radius, nearest centre wins; then a declared stick by the half
of the area, the right stick's half less the buttons, its base moved in until the ring is inside
the area; a control whose finger lifted earlier in the same events is let go first, so a lift and
a landing in one frame read as a release and a press), such a finger never drives the mouse and stays in `input.fingers`, and once
a frame in `Input.endFrame` `update` follows held fingers (a button releases when its finger lifts or
leaves the hit circle, sliding on presses nothing; a stick's knob follows up to `STICK_TRAVEL`, 48
points, axis = offset / travel, with the radial dead zone) and releases everything when the
declaration or the laid-out area changes; `TouchGamepadLayout` places SOUTH/EAST/WEST/NORTH in a
diamond bottom right, START top right and BACK top left as small buttons, the shoulders above the
sticks or the diamond, the right stick beside the diamond or stacked above it on a narrow area,
inside the safe area (and the visible area under a design size) in window points at thumb sizes
(stick 64 radius, face 30, small 20, margin 24), shrinking in 0.05 steps to 0.5 until every circle
fits and clears the others; other buttons fail a `require` naming them; `TouchGamepadPainter`
draws it after RENDER and under the overlay in `DrawSpace.SCREEN` from a 260 by 130 disc-and-ring
texture made at the first show, labels in the default font, START unlabelled as a pause sign;
`TouchGamepad.onButtonPressed` is the haptic seam `App` wires, see `app.haptics`), `app.commands`, the world command
queue applied after every system, `app.resources`, shared state keyed by class (through `typeKeyOf`, as `app.events` is), `app.audio`,
sound effects and music, with sounds and tracks loaded through `app.assets.sound` and
`app.assets.musicTrack`, `app.storage`, the files a game saves between runs (`Storage`: `readText`,
`readTextOrNull`, `readBytes`, `readBytesOrNull`, `writeText`, `writeBytes` and `delete`, by relative
path only, a `require` refusing an absolute path, a `\`, a `.` or `..` part and a name ending in
`.tmp` in any letter case; a write goes to `<file>.tmp` and is moved over the file through the `@KlyphPlatformApi`
`Files.move`, so a game stopped mid-write keeps the old file; the folder is
`Files.userDirectoryOf(name)`, SDL's `SDL_GetPrefPath` with no organization, asked for at the first
read, write or delete (a `FileException` when the system has none, `null` from the two `OrNull` reads), its name `AppConfig.storageName` or the title with the characters a folder name
cannot hold replaced, and `AppConfig.storageRoot` or the public `Storage(root)` puts it elsewhere
for tests, samples and games that carry their saves), `app.onSave { app -> }`, the one place a
game saves, actions run in the order added, commands applied after each, when an iPhone or iPad
sends the app to the background (and at `SDL_EVENT_TERMINATING`), just before the `onSuspend`
actions and under their once-since-active rule, and on every system after the last frame of a run
that ended by itself, frame and time limits included (so autopilots skip their own saving),
before the scenes leave and SHUTDOWN (not when they ran and no frame has run its systems since, as
after a quit in the background or one that comes with the return, and not at all after a system
threw), `app.onSuspend { app -> }`, actions run in the
same way when an iPhone or iPad sends the app to the background (and at `SDL_EVENT_TERMINATING`
unless they ran since the app was last active, after which the process ends with status 2), never
on a desktop, for phone-only work, `app.isActive`, `false` while the internal `AppLifecycle` is
not ACTIVE (Control Center, the notification list, the app switcher, the lock screen, the
background) and in the first frame whose systems run after a departure from ACTIVE that no such
frame saw, `true` otherwise, so always on a desktop, following the signals with no debounce (a
lock reads `false`, `true` for about a second, then the background), and the event `MemoryWarningReceived`, published in the next frame
after a low memory warning (the engine frees nothing), `app.haptics` (`Haptics`), short taps the player
feels in what they are holding, `play(strength = 0.5f)` clamped into 0..1 and a `require` against NaN,
routed by `input.lastUsedDevice` (`TOUCH` the phone's motor, `GAMEPAD` every rumbling pad, on an iPhone
too, `KEYBOARD_MOUSE` nothing) through the internal `HapticOutput` seam (`tapPhone`, `rumbleGamepads`)
to the loop's `DeviceHaptics`, which holds the `HapticDevice` `runApp` makes on the main thread and the
`EventPump` once it exists, so taps in `setup` and STARTUP rumble no pad, and `isEnabled`, the
switch, starting as `AppConfig.haptics` (`HapticsStart.ENABLED` or `DISABLED`, `KLYPH_HAPTICS`) says
(every press of a touch gamepad button also plays one tap at `PAD_TAP_STRENGTH`, 0.3, sticks and releases
none: `App` sets `TouchGamepad.onButtonPressed` once, through the internal `Haptics.tapOnPressesOf`, to `play`,
which goes to the phone because `Input` sets `lastUsedDevice` to `TOUCH` before the pad takes the finger),
`app.scenes`, a scene stack whose top scene (`current`, or `currentOrNull` when it may be empty) runs its systems
(a scene's `onEnter` and `onExit` actions, several of each, run in the order added, commands applied after each, with `onPrepare`
actions run before every `onEnter`) and whose scenes own
the entities they spawn and each keep a clock, `Scene.elapsed` (`elapsedSeconds` as a `Float`), that
counts only the time the scene is on top (`Time.elapsed` runs whatever scene is on top, and `Time.elapsedSeconds` and
`fixedDeltaSeconds` are the `Float` seconds of `elapsed` and `fixedDelta`, as `deltaSeconds` is of `delta`), `app.collisions`,
overlap detection after FIXED_UPDATE that publishes `Overlap` events (`entity in overlap` asks whether an entity is in the
pair, `otherThan` returns the other one and `otherOrNull` returns `null` for an entity in neither slot)
and answers shape queries (overlap only for ordinary colliders; on the JVM the internal `OverlapCache` publishes the
same `Overlap` again for a pair that still overlaps), plus solid
response: a `Solid` next to a box `Collider` is a wall or floor (`Passable.FROM_BELOW` a one-way
ledge) kept in a second grid inside `Collisions` (`SolidGrid`, rescanned at every body move and
detection, or before a sweep when the `Solid` or `Collider` store's version moved; each rescan finds
every solid's box of the last one by entity, in the same world only, and adds the move of its
top-left corner to the solid's shift unless its size changed, which the body move uses and then
clears; still solids sit in cells rebuilt only when one is added, removed or changed, or starts or
stops moving, and moving solids, those with a `Velocity` or whose box changed in the last 120
rescans, in a second `SolidCells` rebuilt at a rescan where one moved, its shift was cleared or the
set changed, over the box each covered while moving), a solid moves like any root entity, by a
`Velocity` or a system setting its `Transform`, and is never shortened, a `KinematicBody(dx, dy)` on a root entity with a
box collider is moved by the engine in every fixed step and stopped `Collisions.CONTACT_GAP` short
of solids, reporting `isOnFloor` (contact from the last move and `dy >= 0`), `isOnWall`/`wallNormalX`,
`isOnCeiling`, `floorOrNull`, `hasLanded` and `landingSpeed`, and `wasPushedOut` and `isStuck` for a
body that starts a move overlapping a solid (pushed out the shortest way in at most four pushes,
else left in place), `wasCarried`, `floorVelocityX`/`floorVelocityY` (the floor's shift over the
step, which the engine never adds to `dx`/`dy`; a jump adds it) and `isCrushed` (a moving solid's
push that another solid stopped, the body left where it stopped and nothing destroyed; a one-way
carrier lets its rider drop through instead, and a body that jumped is neither carried nor pushed
by the floor it left), with a
`FLOOR_SNAP_DISTANCE` floor snap and
`dropThrough()`, `sweepBox`/`sweepBoxTo`/`sweepCollider` sweep a box against the solids as they
are now (a thick-ray Amanatides and Woo walk shared with the body move), `floorBelowOrNull` probes
for a floor under a line, and `slideBox`/`slideCollider` make the body's move into a reusable
`BoxSlide` through the same internal `SolidGrid.slide` the body uses (gravity, coyote time and
jump buffers stay game code), `app.canvas`, immediate quads and text in `BACKGROUND` (screen units, drawn under the
whole world, for a sky), `WORLD` or `SCREEN` space queued during RENDER, and `app.overlay`, the debug overlay toggled with F3 and drawn at the safe area's top-left corner; the
`Text` and `ParticleEmitter` components draw with the sprites, fonts load through
`app.assets.font` or come built in as `app.assets.defaultFont`, a texture's `SamplerFilter`,
chosen when it loads (`AppConfig.textureFilter`, LINEAR unless set and read back as `Assets.textureFilter`, is what every
texture, sprite sheet and font gets when its call passes none), picks linear or nearest sampling, its `SamplerAddress`, chosen the same way, picks
clamped (the default) or repeating addressing, `Assets` caches a texture by path, filter and address, `app.assets.region(path)` returns the whole of a file as a
`TextureRegion` packed into a shared 2048 by 2048 atlas page, one list of pages per filter (the internal `AtlasPages`
places each file with a `SkylinePacker`, rings it with its own edge texels and writes it through `Texture.write`, the
`@KlyphPlatformApi` `GpuDevice.uploadToTexture(texture, image, x, y)`; a REPEAT request, a file over 2046 texels on a side
and `AppConfig.atlas = TextureAtlas.NONE` (`KLYPH_ATLAS=0`) give the file its own texture, and `region` caches by path and
filter apart from `texture`, which is for tiling and hand-cut regions),
and a `Sprite` with `tileWidth` or `tileHeight` (world units before the entity's scale, 0 stretches
that axis; `Sprite.tiled(region, width, height, scale)` sets both to the region's size times `scale`) or `Canvas.drawTiled` repeats a texture loaded with `address = SamplerAddress.REPEAT`
across a larger area, the region having to cover the whole texture (a `check` naming the entity when
the sprite is drawn, a `require` in `drawTiled`), with the sprite renderer holding one sampler for
each filter and address pair, a `Sprite`'s `originX` and `originY` (fractions of the quad's size from its
top-left corner, 0.5 by default, as `Canvas.drawSprite`'s) set where its `Transform` lies on the quad and
are what rotation, scale and flips pivot about, carried in the last two floats of the record's size row
(particle and plain `QuadBuffer.add` quads write 0.5, a `Text` glyph is written at the text's
position with that point as its origin, in the glyph's own fractions and so mostly outside 0 to 1, so
the vertex shader turns it about the text's position and nothing is rotated on the CPU, a flipped axis records `1 - origin` so the
picture mirrors about the origin, and a non-finite origin is a `check` failure naming the entity when the
sprite is drawn), and `app.window` has `cursor` (`CursorMode`,
hidden only while over the window), `setCursor(image, hotspotX, hotspotY)`, `mode` (`WindowMode`,
fullscreen is borderless desktop fullscreen; `AppConfig.windowMode` and `AppConfig.cursor` set
both at startup), `capture(path)`, which reads the next drawn frame back and writes it as a PNG
through the vendored `stb_image_write.h`, offscreen too, and `safeArea` (a `Rect` in screen units,
points or design units, the `klyph.app` extension `Window.safeArea` over the `@KlyphPlatformApi`
`safeAreaX`/`Y`/`Width`/`Height` that read `SDL_GetWindowSafeArea`, mapped through the
`@KlyphPlatformApi` `Window.screenScaleX`/`Y` and `screenOffsetX`/`Y` that `ScreenMapping.applyTo` sets, 1 and 0
without a design size, and with one cut to the visible area (`Window.isSafeAreaClipped`, the internal `mapSafeArea`
that the getter and the event share), so in FIT, INTEGER and STRETCH it is the design rectangle and only in EXPAND does it reach past it; the whole window on a desktop, `DrawSpace.SCREEN` unchanged, so a HUD without a
design size adds it itself; the event `WindowSafeAreaChanged`, published by `FrameLoop` at most once a
frame, right after the intake and so after every window event of the frame in whatever order SDL sent
them (`WINDOW_SAFE_AREA_CHANGED` refits, as a resize and a density change do), through the internal
`WindowState.safeAreaChangeOrNull`, which maps the live safe area as `Window.safeArea` does and returns it
only when it differs from the one last published (`SafeAreaState`), so with a design size a resize that
changes the scale publishes it too, and so does the sprite pass's refit, in the next frame; a desktop
resize changes the area; a turn publishes `WindowResized` and `WindowSafeAreaChanged` when the size or
the area changes, as between portrait and landscape, and may publish nothing between the two
landscapes); on iOS the `Window` factory always adds `SDL_WINDOW_BORDERLESS`, which SDL
reads as hiding the status bar and deferring the system's edge gestures (every system swipe from
an edge takes two: leaving the app, Control Center, notifications), with
no setting; the gameplay kit: `Velocity(dx, dy)`
moves its entity's `Transform` in units per second, applied by the engine in every fixed step
after the FIXED_UPDATE systems; `Lifetime` destroys its
entity when its time runs out and `Fade` blends the alpha of its `Sprite` and `Text` to a target
(`FadeEnd.DESTROY` destroys after), both counted down by the engine after UPDATE; a ONCE
`SpriteAnimation` publishes `AnimationFinished` and with `AnimationEnd.DESTROY` destroys its entity,
and its `speed` (the playhead's `Animation.speed`) scales its playback rate;
a `ParticleEmitter` with `whenEmpty = EmitterEnd.DESTROY` destroys its entity once it has nothing
left, `ParticleEmitter.burst(region, count, …)` makes such a one-shot emitter and
`Commands.spawnBurst(x, y, emitter)` spawns the entity carrying it, and
`space = EmitterSpace.LOCAL` turns its direction with the entity; `Camera.follow` eases
toward a point, `Camera.bounds` keeps the view inside a `Rect`, and `Camera.offsetX`/`offsetY` shift
the view on top of both for a shake (`worldToScreen`, `screenToWorld` and the projection add them;
`follow`, `lookAt` and `clampToBounds` never read or change them, so the view can show past the
bounds by the offset; both keep their value until the game changes them or a scene transition
applies, which zeroes them, so a scene pushed over a shake is drawn centered); a `ParallaxLayer(factorX, factorY = factorX, repeatX = 0f, repeatY = 0f, anchorX = 0f,
anchorY = 0f)` on a root entity with a `Transform` and a `Sprite` is drawn at its transform plus `1 - factor` times
the view less the anchor (the view at which it sits at its transform; the view is the camera after
its bounds clamp plus `offsetX`/`offsetY`, so a factor-0 sky does not shake), and with a repeat once for each
period the bounding box of the view touches, at most `ParallaxLayer.MAX_COPIES`; the internal `ParallaxPlan`
plans the copies at the start of `SpriteRenderer.extract`, which also sizes the record buffers, layer sprites
are written before the ordinary sprites of their group, and a `check` naming the entity rejects a layer on a
child, with a negative or non-finite factor or repeat or with a non-finite anchor; tile maps live in
`klyph.tiles`: a `TileLayer` component (a mutable grid of `Tile`s, a value class over Tiled's 32-bit id with its
three flip bits, drawing from a `TileSet` of a `SpriteSheet`, a tile size and `solidIds`/`oneWayIds`) on a root,
unrotated entity with a positive scale is drawn by the internal `TilePlan`, which after the parallax plan maps the
same view into each layer's cells, sizes the record buffers for them and writes one sprite record per non-empty
cell in view (a diagonal flip is a quarter turn clockwise with the quad's x flip the tile's y flip and its y flip
the opposite of its x flip) before the ordinary sprites; `TileGrid` is the read-only interface both `TileLayer` and
the immutable `TileMapLayer` implement, with `tileAt`, `solidRectangles` (row runs merged down equal columns),
`toTileLayer`, and `Commands.spawnTileLayer`/`spawnSolids` (one `Solid` box per rectangle, `Passable.FROM_BELOW`
for one-way tiles); `app.assets.tileMap(path)` reads orthogonal finite Tiled JSON maps (`.tmj`, CSV or uncompressed
base64 layers, one tileset embedded or as `.tsj`, bool tile properties `solid` and `oneWay`) through the internal
`readTiledMap` and the internal recursive-descent JSON reader `klyph.json.parseJson` (errors name line and column;
`JsonObject` gives typed reads whose messages name the field and file), rejecting everything else with a
`TileMapException` naming the file, layer and the fix in Tiled, and `Assets.readText`/`readBytes` are the seam for
other loaders; `app.drawnPositionOf(entity)` (`World.drawnPositionOf(entity, alpha)`) returns
where the renderer draws an entity this frame, through the internal `drawnTransform` that the sprite
pass and the text pass share (a child's world transform is composed on the call from its chain's
current transforms by the internal `composeWorldTransform`, so a parent moved since the last
propagation counts), so a camera that follows an `Interpolated` entity moves with its picture, and
`World.snapInterpolation(entity)`, called after moving the `Transform`, copies it over
the saved previous transform so a respawn is drawn at the new place at once; `TextShadow` draws under text
through `Text.shadow` or `drawText(shadow = …)`; `app.assets.whitePixel` and `app.assets.disc(d)`
are ready-made regions, and a region's `aspectRatio`, its width over its height, sizes a `Sprite` by one side
without distorting it; `AppConfig.fromEnvironment()` reads the `KLYPH_*` limits and switches,
including `KLYPH_SCREENSHOT`, `KLYPH_FULLSCREEN`, `KLYPH_ATLAS`, `KLYPH_TOUCH`, `KLYPH_HAPTICS` and `KLYPH_FRAME_DELTA` (`AppConfig.frameDelta`,
which replaces the measured frame delta so that runs repeat);
every angle is in radians, with `90f.degrees` and `toDegrees()` in `klyph.math` beside `Vec2` and
`Rect`),
`klyph-physics` (the physics engine, depending on `klyph`, package `klyph.physics`, all in `commonMain` as `klyph` is: one
`PhysicsWorld` stepped by a `Duration` in substeps, XPBD, its stores (`particles`, `rigidBodies`,
`softBodies`, `constraints`, `joints`, `attachments`) handing out value-class handles (`Particle`,
`RigidBody`, `SoftBody`, `Link`, `Pin`, `Area`, `Bend`, `Joint`, `Attachment`) over plain arrays, so a
step allocates nothing (`AllocationTest` checks that with the GC's statistics); a handle is a `Long` of
slot, the slot's generation and the world's number (the internal `HandleBits`, `Generations` and
`WorldNumbers`), which every public store call checks through its store's internal `slotOf`, throwing
for a removed handle or another world's; the old `Int`-slot functions stay `internal` for the solver
and its tests; `SolidGrid` is the level, `Events` what the
last step did, `addPhysics` and `PhysicsBody` the bridge to `App` and the entity world (a linked
entity follows its rigid body's shapes' origin, the point given to `rigidBody`, which `originXOf`/`originYOf`
return while `xOf`/`yOf` stay the centre of mass, and is placed on its body, an `Interpolated` one snapped there, the first
time it is seen, by `follow` after a step, by `Physics.place` in the fixed-step system's place while paused, and by a LATE_UPDATE system `addPhysics` adds (at its call's place among that phase's systems, a scene's after the app's); `PhysicsBody.of(body)` is moved only by the
world whose number its handle carries, the app's or a scene's, and the deprecated `of(body, world)` drops
the world; `Physics.entityOrNull(body)` reads the slot table, the internal `LinkedEntities`, that each
`follow` fills as it moves the entities), `SceneBuilder.addPhysics { }`
giving a scene its own world, made by an `onPrepare` action (`SceneBuilder.onPrepare` runs before every `onEnter`)
and kept on an entity the scene owns, stepped by a FIXED_UPDATE scene system where it was added, so a
pushed scene freezes it, and tracked by the internal `SceneWorlds` resource; `app.physics` is the topmost
scene's world, then the app's from `App.addPhysics`, `rigidBody(collider, transform)`
building a body from a klyph `Collider` (its offset, its layers and, once, the transform's scale, as
`Collisions` reads them; the body's mask is its own parameter), and
`DebugDraw` draws it; collision filters are `klyph.collision.CollisionLayers`, read with a
both-sides rule, and each thing's `SolidCollision` (`setSolidCollision`), not a layer, keeps it in the
level; `docs/physics.md` is its guide page and `docs/physics/` the explainers, read on GitHub),
`sandbox` (executable; a smoke test that opens a window and clears it each frame, drawing a dot under
every finger and printing a line per finger press, release and cancel, outlining the safe area
in green with its screen text inside it and printing a line for every safe-area change, for every
change of `app.isActive` and for the `onSave` actions, writing `suspended.txt` in an `onSuspend`
action, and playing a haptic tap per
finger press whose strength grows from 0 at the window's left edge to 1 at its right, and per gamepad
button press with the left stick from 0 fully left to 1 fully right; `KLYPH_DESIGN=expand|fit|integer|stretch` runs its
scale-mode scene instead, a 320 by 180 design size in that mode with the visible area outlined in magenta, the safe area in
green and the design rectangle in yellow, each thinner than the one around it and labelled, and `KLYPH_WINDOW=<w>x<h>` sets the window size in points,
both read by the sandbox itself and passed like the engine's variables, as shell variables or `-Pklyph.design`/`-Pklyph.window`,
to `run` and to the phone (`./gradlew :sandbox:runIosDevice -Pklyph.design=fit` starts the scene there; the phone keeps its
own window size); `KLYPH_PAD=1` (`-Pklyph.pad=1`) runs its touch gamepad scene, two sticks, SOUTH as `JUMP` and START
moving, coloring and counting on a square with the sticks' values on screen and a line per pad event, seen on a desktop
with `-Pklyph.touch=1`; its `ios { }` block takes `orientation = any`, so a phone check can turn it, and, like squish's, takes the
bundle id `<klyph.ios.bundleIdPrefix>.sandbox`, prefix
`com.eventslooped.klyph` by default, since an id belongs to the first team that signs it), `games:shooter`
(executable in `games/shooter`; the reference game sample, keyboard with mouse aim or gamepad, a touch gamepad of two
sticks and Start in play (aiming with the right stick fires while touch is the device in use) and Start alone on the other screens, its art and sounds in
`games/shooter/assets/` synced next to the binary after every link; enemies come in waves kept in a
`Wave` resource and shown in the HUD, drifters and divers that swoop at the ship, and every fifth
wave is a boss with 12 hit points, a health bar drawn in world space and bullets on the
`ENEMY_BULLET` layer; a hit on the ship plays a haptic tap, 1 on the last life; `KLYPH_AUTOPILOT=1` plays itself with haptics off and 4 enemies a wave so a 90 second run
reaches the boss, and `KLYPH_FRAMES` or `KLYPH_SECONDS` bounds a run; its iPhone app is "Klyph Shooter" in landscape
with the 1024 by 1024 `games/shooter/icon.png`, bundle id `<klyph.ios.bundleIdPrefix>.shooter`; its design size is 1280 by 720 in `EXPAND`,
the screens' text laid out in it and the pause shade over `window.visibleArea`; it pauses when `app.isActive` is `false`
and resumes only on Escape, Start or a finger's touch, never by a click; the best score is kept in `best.txt` through
`app.storage`, which the autopilot neither reads nor writes), `games:squish` (executable in `games/squish`; a bug-squishing game for young children, same layout and variables as the shooter; its iPhone app is "Bug Squish" with the 1024 by 1024 `games/squish/icon.png`; the world is its design size, `DesignSize(1280, 720)` in EXPAND, with its HUD inside the design rectangle, the pause and end shade over `app.window.visibleArea`, bugs appearing and leaving outside it and the swatter reaching all of it; on a touch screen it reads `input.fingers` with mouse emulation off, every finger swatting where it lands, and the play and pause scenes declare a START-only touch gamepad; the system cursor is hidden because the swatter is the pointer, F11 toggles fullscreen, and the best score of a finished round is kept in `best.txt` through `app.storage`, which the autopilot neither reads nor writes; a swat plays a haptic tap, firmer when it squishes, which the autopilot, as in the shooter, does not), `games:roller` (executable in `games/roller`; Rooftop Roller, a side-scrolling platformer of one level, a ninja on rollerblades with momentum, variable jumps, coyote time and a jump buffer, rings, hearts, stompable blobs and helicopters, same layout and variables as squish; a touch gamepad of a left stick, a `JUMP` SOUTH and Start in play, Start alone on the pause screen, and `JUMP` and Start on the other screens, with the HUD along the top edge between the corners and the score at the bottom in the middle, clear of it on every device; the level is Kotlin data (`Level.kt`) whose roofs and ledges become invisible `Solid`s, and whose `Shuttle`, a girder over the widest gap, is a play-scene `Solid` with a `Velocity` and its own tiled `Sprite`, marked `Interpolated` and turned at the ends of its track by `moveShuttles`, which the hero rides and jumps off with `floorVelocityX` added, the hero is a `KinematicBody` whose acceleration, gravity, jumps, coyote time and jump buffer are the game's own (`Systems.kt`), the blobs and helicopters walk and fly their patrols by their `Transform`s, the brick, cap, window and girder tiles and the one-off art are painted into `Image`s at startup with `Image.fillRect`, `fillCircle` and `set`; the one-off art (air conditioner, skyline, clouds, pylon, star) is then drawn into one sheet image with `Image.draw` (alpha blending, clipped like the shapes) and uploaded as one texture, a `SheetLayout` setting the pieces in a row with their edge texels repeated one texel outwards, each building being `Sprite`s that repeat the tiles (`SamplerAddress.REPEAT` textures, one each because a tiled sprite repeats a whole texture, `Sprite.tiled`) with props standing on `originY = 1f`, the sky is one `DrawSpace.BACKGROUND` quad, the clouds and skyline are `ParallaxLayer` sprites anchored at the camera's start, the camera follows `app.drawnPositionOf(hero)` and shakes through `Camera.offsetX`, a respawn calls `snapInterpolation`, and the title's hero, the pickups and the end screens read their scene's `elapsed`; its iPhone app is "Rooftop Roller", landscape, with `games/roller/icon.png`; it draws at a design size of 960 by 540, its window's own size, with the camera at zoom 1, the sky and the screen shades filling `window.visibleArea` and the camera bounds reaching `Tuning.SKY_HEADROOM` above the level, so a taller screen shows more sky; while `app.isActive` is `false` it pushes its pause screen, which only Escape, P, Start or a finger's tap pops, once the app is active; while `input.lastUsedDevice` is `TOUCH` the screens name what to touch instead of keys; the best score of a finished run is kept in `best.txt` through `app.storage`, which the autopilot neither reads nor writes; the autopilot plans again every fixed step, probing for the roof's end with `floorBelowOrNull` and for walls ahead with `sweepCollider` and following jump arcs with `slideCollider`, and fails at exit if it took no ring and stomped no enemy), `games:physics` (executable in `games/physics`, package `klyph.physics.demo`; the physics playground of eighteen scenes, from a blob garden to a stress test of 1 000 crates, 5 000 grains and 50 blobs, drawn with `DebugDraw`; keys switch scenes and debug views, the mouse grabs and spawns; its scene tests, `HeadlessTest`, `MouseTest` and `SceneTest`, take about ten minutes on the debug build, so `check` skips them unless `-Pklyph.physics.sceneTests=1` is set), `games:topple` (executable in `games/topple`, depending on `klyph` and `klyph-physics`; Topple, a pixel-art slingshot game of three levels, a knight's sling against goblins on towers of stone blocks and planks, same layout and variables as the roller; the levels are Kotlin data (`Level.kt`, a `LevelBuilder`), the play scene owns a `PhysicsWorld` from `addPhysics` (gravity 700, damping 0.05), new for every try, whose `SolidGrid` holds the ground and the stone walls, and every piece and goblin is a body built with `rigidBody(collider, transform)` and linked by `PhysicsBody` and `Interpolated`, the bolts are welds with a `breakForce` of 30 long planks' weight (a standing tower pulls them at most about 36 000 of its 430 000, as `joints.forceOf` logs) watched through `events.brokenJointAt`, the thrown stone is a `Motion.BULLET` given its speed with `setVelocity` and brought to rest after it lands by its material's `rollingResistance`, a goblin is down when `contactsBegun` pairs it with the stone, when its angle passes 70 degrees or when it touches `TouchSide.SOLIDS` below where it stood, and a screen pushed over play freezes that world with the scene; the sling is dragged with the mouse or aimed with the keys or a stick, with a dotted arc of the first second, the camera follows `app.drawnPositionOf(stone)` and shakes through `Camera.offsetX`, the sprites are generated pixel art loaded with `assets.region(path, filter = SamplerFilter.NEAREST)` at one texel per world unit in a 360-unit-high world, and `tools/synth.py` writes the sounds and the march (through SoX); the autopilot makes each level's planned throws, straying a little on retries, and fails at exit if it knocked no goblin down; its iPhone app is "Topple", bundle id `<klyph.ios.bundleIdPrefix>.topple`, landscape, with no icon; it draws at a design size of 1280 by 720 with the camera's zoom fixed at 2 and its bounds reaching far above the world, so a screen of another shape shows more sky and keeps the ground at its bottom edge; a finger drags the sling and taps through every screen as the emulated mouse, the play and pause scenes declare a touch gamepad with only START (a pause button at the top right, whose finger never drives the mouse, so it takes no hold of the sling), the HUD's score and goblins ending `Tuning.HUD_PAUSE_BUTTON_MARGIN` short of the right edge while the last used device is touch, a pull that is cancelled or cut off by `app.isActive`, `WindowFocusLost` or a pause puts the stone back, the pause screen, pushed also while the app is inactive, resumes on the pause keys or a finger's tap but not a click, texts say to tap while the last used device is touch, and through `app.storage` `best.txt` keeps the best campaign score (the fewest stones), written as the last level falls, and `progress.txt` the scores of the levels cleared, written in `app.onSave` and removed at once when the last level falls or N starts over, from which the title, after a new start or Esc from an end screen, continues (`Saving.kt`; the autopilot neither reads nor writes either)), `games:flipper` (executable in `games/flipper`, package `klyph.flipper`, depending on `klyph` and `klyph-physics`; The Last Orbit, a pinball table in a neon cantina at 1280 by 720, same layout and variables as the roller; its iPhone app is "The Last Orbit" under `<klyph.ios.bundleIdPrefix>.flipper`, landscape, with no icon; the table and panels are its design size, `DesignSize(1280, 720)` in EXPAND, so it has no fitting of its own and never moves the camera; `tools/synth.py` also writing the music loop and converting it to OGG through SoX; the title and play scenes each own a `PhysicsWorld` from `addPhysics` (gravity 900 for a table leaning 6.5 degrees, 8 substeps, nothing sleeps) and build the table in it, so a screen pushed over play freezes it; its outline and rounded top are static boxes along lines (`Shape.box` turned with `atan2`), the flippers convex 16-point polygons on `joints.hinge(…, JointEnd.WORLD, …)` held between `setLimits` and swung by a strong motor whose sign flips with the button, on a layer whose mask leaves the walls out, the plunger a kinematic body moved with `moveKinematic`, the lane's one-way gate a light flap on a limited hinge, the ball a `Motion.BULLET` circle, the top lanes, orbit, saucer and drain `ContactResponse.SENSE` sensors read from `events.sensorsEntered`, and the bumpers and slingshots kick with `setVelocity` from `events.contactsBegun`; the saucer holds the ball by making it `KINEMATIC` with `setKind` and lets it go as `DYNAMIC` with the kick's `setVelocity`, a drop target falls by disabling its body and stands up again by enabling it, and multiball serves a second bullet ball; the play scene's FIXED_UPDATE systems added before `addPhysics` (the autopilot, then `driveTable`, which runs `Match.beforeStep`) move the machine, and its rules, added after, run after the step; the score display is a 128 by 32 `DotMatrix` with its own 5 by 7 font, drawn with `app.canvas` in screen space (`Cabinet.kt`), its unlit dots one `drawTiled` quad of a repeating dot cell and only the lit ones drawn one by one; the art is generated and loaded with `assets.region` into the atlas, with two glows painted in code; on a touch screen the match's `TouchControls` reads `app.input.fingers` in a play-scene INPUT system and adds to the keys: a finger in the screen's left half holds the left flipper, one in the right half the right ones, and one put down in the lower right quarter while the ball awaits launch pulls the plunger until it lifts (a cancelled finger, or a pause, lets the plunger down without a launch); the play and pause scenes declare a touch gamepad with only START, a pause button at the top right, and a finger with `Finger.isOnTouchGamepad` neither flips, plunges nor counts as a tap; a tap also starts, resumes and plays again, the key names on screen give way to touch wordings while `input.lastUsedDevice` is `TOUCH`, the game pauses when `app.isActive` is `false` and stays paused until a tap or key, and the high score of finished games is kept in `best.txt` through `app.storage`, which the autopilot neither reads nor writes; the autopilot flips when a falling ball is within reach, misses one chance in five, and fails at exit if it scored nothing), `benchmarks`
(executable; named benchmarks, run from the release build), `samples` (the `@sample` functions from
API_STYLE.md section 8, run as tests; `@Sample` is a typealias of `kotlin.test.Test` and
`assertPrints` lives in `samples/src/commonTest/kotlin/samples/Harness.kt`), and
`klyph-gradle-plugin` (the `com.eventslooped.klyph` Gradle plugin games apply, with its own
reference in `klyph-gradle-plugin/README.md`; an included build through `pluginManagement` in
`settings.gradle.kts`, so `sandbox`, `games:shooter`, `games:squish`, `games:roller`, `games:physics`, `games:topple`, `games:flipper` and `benchmarks` apply it by id and take
their targets, SDL3 link flags, asset sync, `run`, `runRelease` and `distribute` from it; its
library mode, `com.eventslooped.klyph.library`, does the same without executables or their tasks
for the engine modules; it is a separate Gradle build, so its unit and TestKit tests run with
`./gradlew -p klyph-gradle-plugin check`, not with the root `check`), `tools/detekt-rules`
(klyph's own detekt rules, the `api-style` rule set: `FunctionKDocStartsWithVerb`,
`BooleanBehaviorParameter` and `StatefulClassWithoutToString`, the API_STYLE rules stock detekt
cannot express, written against the PSI alone; a separate JVM build the root settings include with
`includeBuild`, so the `detektPlugins` dependency `klyph.lint` declares resolves to its jar; its
tests run with `./gradlew -p tools/detekt-rules check`, not with the root `check`), and
`tools/dokka-plugin` (klyph's own Dokka plugin, whose `InheritedKotlinMembersFilter` drops the
members a type inherits from the package `kotlin` without overriding them; a separate JVM build
included in the same way, so the `dokkaPlugin` dependency `klyph.docs` declares resolves to its
jar; its test runs Dokka over a few lines of Kotlin, with `./gradlew -p tools/dokka-plugin check`,
not with the root `check`). `./gradlew check`
runs every module's tests and samples plus the interop-import rule; a single module's tests run
with `:<module>:macosArm64Test` (`:<module>:iosSimulatorArm64Test -Pklyph.targets=host,iosSimulatorArm64`
for the iOS Simulator: a library's simulator test binary links only when a targets setting names
the target or is `all`, never for `ios` alone. On a Mac with Xcode a plain root `check` compiles
the iOS main and test sources of `klyph-platform`, `klyph`, `klyph-physics` and `samples` for both
iOS targets, their iOS cinterops and the shared metadata, about 10 s when those tasks run cold
and nothing when warm, and runs no simulator test; CI's `macos` job runs them in a step of its
own, naming the simulator target). `klyph-platform`, `klyph`, `klyph-physics` and `samples` also run
their `commonTest` on the JVM, `:<module>:jvmTest`, part of `check`; the tests there that reach
`klyph-platform`'s JNI library are listed in `klyphJniTests(…)` in each module's build file, which
builds the library for the machine first and, where it cannot, leaves those tests out and prints
why (below). The tests of `klyph` and
`klyph-physics` are in `commonTest` except those that need Kotlin/Native (allocation counts, and in
`klyph` a `Worker`), in `nativeTest`. All the samples are in `commonTest`. New engine code goes in
`commonMain` and may call only what the common standard library has: a call that Kotlin/Native and
the JVM both have and common lacks, as `Float.nextDown()` was, compiles for every target and fails
only in the shared metadata compile (`compileCommonMainKotlinMetadata`), which `check` runs on
every host for a module with a JVM target. A test that counts allocations
with the garbage collector or starts a `Worker` goes in `nativeTest` as `<Name>AllocationTest` or
`<Name>ThreadTest`, and what it shares with the module's other tests in a file in `commonTest`.
GPU, window, event and
audio device functions, `runApp`, `App`,
`Assets`, `Haptics` and `HapticDevice` have no samples because they need a display or a device; `Audio` has samples because it
also mixes without a device. `buildSrc` serves the engine modules (`klyph-platform`, `klyph`, `klyph-physics`,
`samples`) and depends on the plugin's classes through `buildSrc/settings.gradle.kts`, which
includes `klyph-gradle-plugin` too (Gradle builds it once for both): `klyph.native` applies
the plugin's library mode, which configures their targets, finds SDL3 (`klyph.sdl3IncludeDir`
feeds the `sdl3` cinterop) and adds the SDL3 link flags their test binaries need, and keeps only
the engine's extras (host-only tests, `check` compiling the other targets and the shared
metadata, the JVM target left unpublished), `klyph.publish` their Maven publications, `CompileShadersTask` the shaders, and
`klyph.lint` registers the interop-import rule (`checkNoInteropImports`, part of `check`), which
`klyph.native` applies and the executables apply next to the plugin; it also applies detekt
(`dev.detekt`, whose version is in `gradle/libs.versions.toml` with every other third-party
version), whose `detekt` task, part of `check`, reads `config/detekt/detekt.yml` and the module's
`detekt-baseline.xml` (`./gradlew detektBaseline` rewrites them) and runs without type resolution
on Kotlin/Native, with the `api-style` rules of `tools/detekt-rules` on for `klyph` and
`klyph-platform` only (excluded by path in `detekt.yml`, whose `config.excludes` keeps their
section out of validation because the plugin build, which reads the same file, does not load them). `klyph.docs`, applied through
`klyph.publish`, configures Dokka for the three published modules: `@sample` bodies from
`samples/src/commonTest/kotlin` for `commonMain`, where every declaration with a `@sample` is,
module documentation from `docs/klyph.md`,
`docs/klyph-platform.md` and `docs/klyph-physics.md`, source links to GitHub, and the plugin of
`tools/dokka-plugin`, which keeps `name` and `ordinal` off enum pages and `message` and `cause`
off exception pages. `./gradlew dokkaGenerate` writes the
aggregated site to `build/dokka/html`, with `docs/index.md` as its landing page; it is not part of
`check`. The guide pages under `docs/` (`docs/iphone.md` is the walkthrough for a phone) are rendered by the root `renderGuide` task into
`build/guide/` and copied by `installGuide` into `build/dokka/html/guide/`; their Kotlin snippets
are checked against `samples/src/commonTest/kotlin/samples/guide/` by `:samples:checkGuideSnippets`,
part of `check`. Of a module's published
javadoc jars only the root artifact's (`klyph`, not `klyph-macosarm64`) holds its Dokka HTML; each
target's holds `config/javadoc-jar/README.md`, which says where to find it, because Maven Central
wants a javadoc jar on every artifact and limits the bytes released in a month
(`klyph.publish`). `.github/workflows/docs.yml` deploys the site to GitHub Pages and
`.github/workflows/release.yml` publishes to Maven Central, both on `v*` tags; a pre-release tag
(one with a `-`, such as `v1.6.0-alpha01`) publishes and leaves the site as it is.

`tools/consumer-test.sh local|central [version]` builds the shooter as a game outside the
repository would: a fresh project under `$TMPDIR` holding `games/shooter/src`, `games/shooter/assets`, the
wrapper and the three-line build file from the plugin README, resolved from `mavenLocal()` and
Maven Central (`local`) or Maven Central alone (`central`). It runs the autopilot for five
seconds, runs `distribute` and checks that the zip holds the executable, `assets/ship.png` and
the SDL3 library. `local` needs `./gradlew publishToMavenLocal -Pklyph.targets=all` and
`./gradlew -p klyph-gradle-plugin publishToMavenLocal` first. `SDL3_PREFIX` in the environment
becomes `sdl3.prefix`, and `KLYPH_CONSUMER_RUN=0` links instead of running, which is how every
CI job (no display, no GPU) uses it; the Windows job runs it in bash like its other steps.
`tools/consumer-test.sh ios local|central [version]`, on a Mac with Xcode, gives that project an
`ios { }` bundle id, runs `assembleIosSimulator` and checks that the `.app` holds the executable,
`assets/ship.png`, `SDL3.framework` and the bundle id; CI's `macos` job runs it from `mavenLocal` and `release.yml`
against Central.

```
./gradlew :sandbox:run -Pklyph.frames=120
./gradlew :games:shooter:run                                    # WASD/arrows/stick, mouse aim, Space/click/south
./gradlew :games:shooter:run -Pklyph.autopilot=1 -Pklyph.seconds=10   # plays itself, fails if no kill
./gradlew :games:squish:run                                     # click or arrows/stick + Space/south; autopilot fails if no squish
./gradlew :games:roller:run                                     # A/D/arrows/stick + Space/W/south; autopilot finishes the level in ~20 s
./gradlew :games:topple:run                                     # drag the sling with the mouse, or arrows + hold Space/south; autopilot clears all three levels in ~45 s
./gradlew :games:flipper:run                                    # LShift/Z and RShift// flip, hold Space/Down to plunge; autopilot fails if it scores nothing
./gradlew :games:shooter:distribute                             # zip in games/shooter/build/distributions/, runs without SDL3 installed
./gradlew :games:squish:runIosDevice -Pklyph.autopilot=1 -Pklyph.seconds=10   # release app on the paired iPhone; needs klyph.ios.teamId
./gradlew :sandbox:runIosDevice -Pklyph.frames=300 -Pklyph.screenshot=120:build/phone.png   # the PNG comes back to build/phone.png
./gradlew :games:squish:checkIosSetup                       # one line per iOS requirement, with the fix; fails if one is missing
./gradlew :benchmarks:benchmarkSpritesOffscreen -Pklyph.sprites=100000
./gradlew :benchmarks:benchmarkSprites -Pklyph.sprites=50000     # in a window
./gradlew :benchmarks:benchmarkHierarchy -Pklyph.sprites=5000 -Pklyph.children=8
./gradlew :benchmarks:benchmarkCollisionsOffscreen -Pklyph.sprites=10000 -Pklyph.cell=64
./gradlew :benchmarks:benchmarkParticlesOffscreen -Pklyph.sprites=100000   # 100 emitters of 1000
./gradlew :benchmarks:benchmarkDrawnOffscreen -Pklyph.sprites=10000   # drawnPositionOf for each of 10000 interpolated sprites
./gradlew :benchmarks:benchmarkTilesOffscreen                   # eight full-screen layers of 16-point tiles, camera moving
./gradlew :benchmarks:benchmarkOverlapsOffscreen -Pklyph.sprites=10000   # Overlap.otherOrNull against contains plus otherThan
./gradlew :benchmarks:benchmarkParentsOffscreen -Pklyph.sprites=10000   # World.parentOrNull for every child of the hierarchy tree
./gradlew :benchmarks:benchmarkMixer                            # headless, no window or device
./gradlew :benchmarks:benchmarkMixer -Pklyph.music=games/shooter/assets/music.ogg
./gradlew :benchmarks:benchmarkPhysics                          # the physics stress world, headless
./gradlew :benchmarks:benchmarkList
```

`:sandbox:run` runs the debug smoke test and `:games:shooter:run` the debug game; the `benchmark*`
tasks run the release build. Every `KLYPH_*` variable below can be given as a Gradle property
instead (`-Pklyph.sprites=…`, `-Pklyph.frames=…`, `-Pklyph.offscreen=1`, `-Pklyph.vsync=1`,
`-Pklyph.validation=1`, `-Pklyph.autopilot=1`, `-Pklyph.music=…`, and `-Pklyph.frameDelta=0.016` for
`KLYPH_FRAME_DELTA`, a name of several words being camelCase), which is how the IntelliJ run configurations in
`.run/` pass them. `sprites`, `hierarchy`, `collisions`, `particles`, `drawn`, `overlaps`, `parents` and `tiles` each have a
`benchmark<Name>` task in a window and a `benchmark<Name>Offscreen` task, which sets
`KLYPH_OFFSCREEN=1` and 2000 frames; a run's summary skips a warm-up of one second or a quarter
of the frame limit, whichever is shorter;
`-Pklyph.benchmark=<name>` picks the benchmark for the generic `benchmark` task. The binaries
are also runnable directly: `benchmarks/build/bin/macosArm64/releaseExecutable/benchmarks.kexe
sprites`.

`KLYPH_SPRITES=<n>` sprite count (default 10000), `KLYPH_CHILDREN=<n>` children per parent in the
`hierarchy` benchmark (default 8), `KLYPH_FRAMES=<n>` exits after `n` frames, `KLYPH_SECONDS=<s>`
exits once `Time.elapsed` reaches `s` seconds, `KLYPH_VSYNC=1` caps at the display rate,
`KLYPH_VALIDATION=1` turns on the GPU validation layer (slow; use it after touching the platform
module), `KLYPH_OFFSCREEN=1` draws into a texture and waits for the GPU each frame so the display
is out of the loop. The last five of these, `KLYPH_FRAMES` to `KLYPH_OFFSCREEN`, and seven more,
`KLYPH_OVERLAY`, `KLYPH_SCREENSHOT`, `KLYPH_FULLSCREEN`, `KLYPH_ATLAS`, `KLYPH_TOUCH` (the mouse acts
as one finger, `AppConfig.touchSimulation`), `KLYPH_HAPTICS` (`0` turns `app.haptics` off,
`AppConfig.haptics`) and `KLYPH_FRAME_DELTA`, twelve in all, are
read by `AppConfig.fromEnvironment`, which
the sandbox, benchmarks and both games call, and the engine quits by itself at `AppConfig.frameLimit` or
`timeLimit`. `KLYPH_AUTOPILOT=1` makes the
shooter play itself and fail at exit if it destroyed no enemy. `KLYPH_MUSIC=<path to an .ogg>` makes
the `mixer` benchmark stream that file instead of its synthetic music, to measure Vorbis decoding;
a relative path resolves against the executable's directory, or the repository root through
Gradle. `KLYPH_CELL=<units>` sets the collision grid's cell size in the `collisions` benchmark
(default 64), `KLYPH_MOVING=<share>` (0 to 1) adds a platformer level to it, a 64 by 16 `Solid` per
ten circles with a falling `KinematicBody` on each, and gives that share of the solids a `Velocity`, and `KLYPH_OVERLAY=1` starts the sandbox with the debug overlay shown.
`KLYPH_SCREENSHOT=<frame>:<path>` (`AppConfig.screenshot`) saves frame `<frame>`, counted from 1
like `KLYPH_FRAMES`, as a PNG at `<path>`; through Gradle a relative path resolves against the
repository root; the engine ignores a malformed value, and the plugin's `run` and `runRelease`, and
the `benchmark*` tasks that pass it, stop on one through `checkRun`, before the link. `KLYPH_FULLSCREEN=1` (`AppConfig.windowMode`)
starts in fullscreen. `KLYPH_ATLAS=0` (`AppConfig.atlas`) gives every file `assets.region` loads its own
texture, to compare a frame with the atlas off. `KLYPH_FRAME_DELTA=<seconds>` (`AppConfig.frameDelta`, above 0, at most 0.25 so no
`Time` clamp changes it, and at most `maxFixedStepsPerFrame` steps of `1.seconds / fixedRate` so the
`FixedStepper` drops no step, which is 4 steps of 16.666666 ms by default) replaces the measured frame
delta in `FrameLoop`, so every frame advances `Time` by exactly that and the fixed steps fall in the
same frames on every run; the clamp, the accumulator, rendering and presenting work as before, and a
game's random sources, `ParticleEmitter.random` included, stay its own business. Two sandbox runs
with `-Pklyph.frameDelta=0.016` and the same
`-Pklyph.screenshot` give PNGs that `cmp` finds equal, so use it to compare the picture of two builds.
In the sandbox F11 toggles fullscreen and C cycles the cursor. macOS has no
`timeout`, so bound
runs with `KLYPH_FRAMES`. Do not pipe `./gradlew` output into
another command: the daemon inherits the pipe and the shell never sees EOF. Redirect to a file.

On Windows the host target is `mingwX64`, built with the MinGW toolchain Kotlin/Native downloads
into `~/.konan`; no Visual Studio is needed. Use SDL's own MinGW package,
`SDL3-devel-<version>-mingw.zip` from the SDL GitHub releases, and pass its `x86_64-w64-mingw32`
folder with forward slashes, for example `-Psdl3.prefix=C:/SDL3-3.4.22/x86_64-w64-mingw32`, or
set `sdl3.prefix` in `gradle.properties`; nothing is found automatically on Windows. Binaries link
against the import library `lib/libSDL3.dll.a`, and every link copies `<prefix>/bin/SDL3.dll`
next to its `.exe`, so tests and executables run without `PATH` changes. MSYS2's
`mingw-w64-x86_64-sdl3` also builds (prefix `C:/msys64/mingw64`), but its `SDL3.dll` needs
`libiconv-2.dll`, which is not copied, so put `C:\msys64\mingw64\bin` on `PATH` to run anything.
The `windows` CI job builds this target and runs the tests; it never opens a window, so the D3D12
rendering path is only checked by running the sandbox on a real machine. Frame capture is only
verified on Metal; on D3D12 SDL pads texture download rows to 256 bytes and copies them into the
tightly packed transfer buffer when the fence signals, which the capture's fence wait covers, so
check `-Pklyph.screenshot=20:shot.png` on Windows after touching it. The same build
cross-compiles from macOS or Linux with `-Pklyph.target=mingwX64 -Psdl3.prefix=<that folder>`
(compile, and link the executables; the tests need Windows to run).

Publishing. `-Pklyph.targets` takes `host` (the default), `all` (the four targets above plus `iosArm64` and
`iosSimulatorArm64` on a macOS host, because Kotlin/Native builds the iOS targets only there; on
Linux and Windows `all` is the four desktop targets) or a
comma-separated list such as `macosArm64,mingwX64` or `host,ios`; `-Pklyph.target=<name>` is a
one-element list (`-Pklyph.target=ios` gives both iOS targets). Naming an iOS target by its own
name on Linux or Windows stops the build; `ios` there selects nothing. Every configured desktop target
gets the cinterops from the one SDL3 prefix's headers and each iOS target the ones from its
framework (`-F<framework folder>`), and
`kotlin.mpp.enableCInteropCommonization` lets the shared `nativeMain` see them. Tests and `run`
tasks exist for the host target only; `check` compiles the other targets without linking them.
The exception is the engine modules (library mode): with `iosSimulatorArm64` named on a Mac (or
`all`), its test binary links and runs in the iOS Simulator next to the host's tests, while
`iosArm64`, and both iOS targets under `ios`, only compile. `./gradlew check -Pklyph.targets=all` on a Mac therefore needs Xcode with an iOS
Simulator runtime and runs the tests of `klyph-platform`, `klyph`, `klyph-physics` and `samples`
there too (about 70 seconds more). The same holds for the executables, which apply the klyph
plugin: when the host's target is configured, only its binaries link, and the other targets' link
tasks are skipped (so `./gradlew build -Pklyph.targets=all` passes) and get no `distribute<Target>`.
An executable's iOS targets are among those: they compile, and `iosSimulatorArm64Test` is off,
except that a game with an `ios { }` bundle id links its four iOS executables in `assemble`
(about 3 s more on a clean `:games:squish:build`). A build whose
targets leave the host out, such as `-Pklyph.target=mingwX64 -Psdl3.prefix=<MinGW folder>` or
`-Pklyph.target=iosArm64`, is a cross build and links every executable, an iOS one to a `.kexe`
with no `run`, `runRelease`, `distribute` or `prepareDistribution`. Every iOS executable is linked
with `-Xoverride-konan-properties=sdkVersion.ios=<installed iPhone SDK>`, since Kotlin's own stamp
is older and makes new phones letterbox the app (check with `vtool -show-build`).
The iOS app (`klyph { ios { bundleId, displayName, icon, teamId, orientation } }`, `KlyphIosExtension`;
`orientation` is an `IosOrientation`, `landscape` by default, `portrait` or `any` offered as names
inside the block, written as `INFOPLIST_KEY_UISupportedInterfaceOrientations_iPhone`/`_iPad`
(landscape both ways on both; portrait never upside down on an iPhone; `any` everything the device
has) next to `INFOPLIST_KEY_UIStatusBarHidden = YES`, with `INFOPLIST_KEY_UIRequiresFullScreen = YES`
unless it is `any`, since iOS refuses an iPad app that may share the screen without every orientation,
and read by nothing at run time; team
from the `klyph.ios.teamId` property, which wins over `ios { teamId }` as `-P` properties win over
the build file, blank counting as not set, and checked for its ten-character shape, a phone build
printing `Signing with team <id>, from <source>.`; bundle id replaced by a non-blank
`-Pklyph.ios.bundleId` only where the block sets one, the id and its source decided once,
`iosBundleIdOf` returning an `IosSetting`; the iOS executables link only when the build has no
stop, so a malformed bundle id links nothing, while a missing team id, which stops only the
phone builds, does not; values holding `//` are quoted in the `.pbxproj`; no value that becomes
a build setting may hold a `$`, `IosApp.projectProblem`) is
an Xcode project the plugin writes into `<project>/build/klyph/ios/` (`generateIosProject`,
`XcodeProject.pbxproj` through the `Pbxproj` writer: one target whose script phase copies the
linked `.kexe` picked by `KLYPH_KEXE[sdk=…]` and, when it is missing, names the link task in
`KLYPH_LINK[sdk=…]`, a resources phase with the copied `assets/` and the
`Assets.xcassets` icon, an embed phase for `SDL3.xcframework`, `GENERATE_INFOPLIST_FILE` plus an
`Info.plist` with `CADisableMinimumFrameDurationOnPhone`; checked against golden files in
`klyph-gradle-plugin/src/test/resources/ios/`, rewritten with `-Pklyph.updateGolden=true`; its outputs are the
files it writes, not the `.xcodeproj` folder Xcode adds to), built by `xcodebuild` into `derived/`
with its output in `logs/`, one at a time through the `XcodebuildService` build service
(`maxParallelUsages = 1`) and from a deleted `.app`, since Xcode leaves a removed icon's PNGs
behind: `assembleIosSimulator[Debug]`
unsigned, `assembleIosDevice[Debug]` signed with `-allowProvisioningUpdates` for the phone
`selectIosDevice` picks from `devicectl list devices` (`IosDevices`, `-Pklyph.ios.device`), and
`openIosProject` for Xcode, and `runIosDevice[Debug]` (`RunIosApp`, `IosDeviceRun`), which
installs the phone app with `devicectl device install app`, launches it with `devicectl device
process launch --console --terminate-existing --environment-variables <json> --json-output
<file>` through its own `ToolProcess` (lines streamed as they come; Gradle's cancel interrupts the
task, which sends `devicectl` SIGINT, where Gradle's `exec` would kill it, then SIGTERM after 4 s
and a kill after 1 s more, inside the 10 s after which Gradle force-stops a busy daemon), one run
at a time through the `DeviceRunService` build service, reads how the app ended
from the JSON's `terminationResult` (`exitCode`, `terminatingSignal`, or none for a refused
launch; the console's last "The app terminated…" line when the JSON is missing; `LaunchResult` in
`Devicectl.kt`, tested against scrubbed recordings in `src/test/resources/ios/devicectl/`) and
fails unless the code is 0, with a sentence of its own when the console holds the engine's
`klyph: iOS ended the app` line (`TerminatedLines`) and the code is not 0 (a game closed from the
app switcher while on screen, recorded in `launch-closed.*`), and copies a relative screenshot back with `devicectl device copy
from --domain-type appDataContainer` into `logs/` and then over the destination, after reading
the engine's capture line (`CaptureLines`); every `KLYPH_*` shell variable and the
`-Pklyph.<name>` properties go to the phone as they are (`RunEnvironment.forDevice`), and a
malformed `klyph.screenshot` or a path on the Mac stops `checkIosRun` before anything links. Without a Mac with the iPhone SDK, a bundle id,
both iOS targets or (for the device tasks) a team id, those tasks stay registered and stop with
the reason (`IosStops`, `IosStop`) before anything links; a chosen phone with Developer Mode off
stops too. The setup stops (no Xcode, no team id, no paired phone, Developer Mode, a phone that
stayed locked, the untrusted developer, an ended profile) are the sentences of `IosSetup`, and
`IosFailures` maps recorded tool output to them (the untrusted developer, which an ended profile
reads exactly like, the locked launch and the unreachable phone, CoreDeviceError 4000, which
`IosDeviceRun` meets at the install or the launch and `checkIosSetup` and the lock wait at
`lockState`, and which each tries once more, the run after `PhoneWaits.reachRetryMillis`, 3 s);
output it does not know is shown as it is with the log's path. A failed `xcodebuild` in
`BuildIosApp` goes through `Xcodebuild.failure`, which asks `IosFailures.explainOrNull` first, so
a matcher added there applies to the build, the install and the launch alike. `checkIosSetup` (`CheckIosSetup`,
`IosSetupCheck`, registered on a Mac even when the other iOS tasks are stops, a stop with
`IosSetup.notAMac` elsewhere) prints one `SetupLine` per requirement at the quiet log level,
`ok`, `FAIL` or `UNKNOWN` (a tool that could not answer, which does not pass), and `note` lines
that count as nothing, and fails after the last: the Mac, `xcode-select -p` (the Command Line
Tools or a missing folder fail, with a `DEVELOPER_DIR` fix when the variable is set; an empty
one counts as unset), `xcodebuild -version` against `IosSetup.MINIMUM_XCODE` (26.0), the iPhone
SDK, an Apple Development certificate (`security find-certificate -a -c "Apple Development" -p`,
read with the JDK's X.509 classes for `OU`, `O`, the end and the SHA-1, which must be among the
valid identities of `security find-identity -v -p codesigning`, `IosSigning`; named by team id,
team name and end, never by its common name, which holds the developer's Apple ID or name; one
per team; `FAIL` without a team id and a certificate, `FAIL` naming the keychain's teams when the
set team has none but others have, which the phone tasks only warn of, and a note when there is
none at all), the
team id, the `IosSetting` that `IosAppTasks.teamId` decides, named with where it came from (`ok
Team id: <id>, from the Gradle property klyph.ios.teamId.`, as the certificate failure names it;
without one, a `klyph.ios.teamId=<id>` line per team, `IosSetup.teamIdHint`), the phone
(`IosDevices.findPhone`, with a 120 s limit, as `devicectl` may run `xcodebuild -runFirstLaunch`
first after an Xcode update), Developer Mode, a `note` on the lock (`devicectl device info
lockState`, `result.passcodeRequired`, which follows the lock a second or two late), the `embedded.mobileprovision`
end of each phone app built (`security cms -D -i`, `FAIL` once ended, named a day ahead), and a
`FAIL` line `Build` with the build's own stop (`IosStops`) unless that is the missing SDK.
`devicectl` writes its JSON into files in the task's temporary folder. Each check is a pure
function in `IosChecks` or `IosSigningChecks` over a `ToolResult`, tested against outputs
recorded on this Mac in `src/test/resources/ios/setup/` and certificates `keytool` makes in the
test; the tools run through `ProcessTools`, with standard input closed so nothing can ask, a
time limit and a bounded wait for the output reader, and only in task actions. The phone tasks
check first and print only what fails: `selectIosDevice` stops for an Xcode older than 26.0 next
to the phone stops and warns when the team has no certificate, which `xcodebuild
-allowProvisioningUpdates` makes itself. Nothing about the lock stops a run before the build:
when the launch is refused as locked (`IosFailures.LOCKED`), `IosDeviceRun` prints
`IosSetup.waitingForUnlock`, asks `lockState` about every second and launches again once it
reads unlocked, and every 10 s whatever it reads (only that when it cannot be asked), giving up
after 60 s with `IosSetup.launchLocked` (`PhoneWaits` holds the durations, short in the
tests); a refused launch's error block, held back because its first line is `ERROR:`, goes to
the console file only, and Ctrl-C ends the wait at once. Without a team id the phone tasks are
`IosTeamIdStop`s, which read the keychain when they run for the same hint; the plugin never uses
an id nobody set. No simulator runtime is checked: games do not run in the simulator yet.
iOS binaries link with `-F<framework folder> -Wl,-rpath,@executable_path/Frameworks`,
and a simulator test binary also with an rpath to the framework folder. `Sdl.init` calls
`SDL_SetMainReady` first, so it works in a test binary that SDL's entry point did not start;
`runApp` does start through it on iOS (`Sdl.runMain`, see Frame order).
`all` counts only as the whole value; an unknown name or
both properties at once stops the build, and targets are configured in the order `macosArm64`,
`linuxX64`, `linuxArm64`, `mingwX64`, `iosArm64`, `iosSimulatorArm64` whatever
the order given (the rules and their error texts live once, in the plugin's `KlyphTargets.kt`;
`klyph.native`, `klyph.publish` and `benchmarks` read the result through `klyph.hostTarget`,
`klyph.configuredTargets`, `klyph.supportedTargets` and `klyph.allTargets`, the targets `all`
selects on this machine).
A value class in `commonMain` carries `@JvmInline`, which the JVM needs; one in a native source
set carries none, because the shared native metadata compilation rejects it there. `klyph`, `klyph-platform` and `klyph-physics` publish as `com.eventslooped.klyph:<module>:<version>`, the
root build file's default (`-Pklyph.version=<v>` overrides), through `com.vanniktech.maven.publish`, configured in
`buildSrc/src/main/kotlin/klyph.publish.gradle.kts`. The plugin publishes as
`com.eventslooped.klyph:klyph-gradle-plugin` with the same version and override; the root
`publishToMavenLocal` leaves it out, so publish it with `./gradlew -p klyph-gradle-plugin
publishToMavenLocal` or `./gradlew :klyph-gradle-plugin:publishToMavenLocal` (command-line `-P`
properties, `-Pklyph.version` included, reach the included build). `./gradlew publishToMavenLocal
-Pklyph.targets=all` writes them to `~/.m2`; `publishToMavenCentral -Pklyph.targets=all` uploads
to the Central Portal and needs a macOS host, the only one that builds every target (Linux and
Windows leave macosArm64 and the two iOS targets out and publish what `all` selects there), so
every publication from a Mac also carries the iOS targets. Any publish task fails fast without
all of `klyph.allTargets`. Credentials are
the Gradle properties `mavenCentralUsername`, `mavenCentralPassword`, `signingInMemoryKey` and
`signingInMemoryKeyPassword`, in `~/.gradle/gradle.properties` or as `ORG_GRADLE_PROJECT_*`
environment variables; without `signingInMemoryKey` nothing is signed, which is how CI publishes
to `mavenLocal`.

## The JNI library

The JVM target, which Android will run on, calls SDL and stb through `libklyphjni`, C in
`klyph-platform/src/jvmMain/c/` built over SDL3 and the vendored stb libraries. The Kotlin
side is one internal object, `Jni`, with an `external fun` per native call; `methods.h` lists them
all once, and `JNI_OnLoad` binds them with `RegisterNatives`, so a line there with no `external
fun` fails when the library loads, and `JniRegistrationTest` fails for an `external fun` with no
line. A new native call is a line in `methods.h`, a C function in the file of its topic and the
`external fun`; the build takes every `.c` file of the folder. A handle is a `Long`, no Kotlin code
lays out an SDL struct, and text crosses as UTF-8 in a `ByteArray` (`cString` for an argument),
never as JNI's modified UTF-8. Only `JNI_OnLoad` is exported (`-fvisibility=hidden`), and on
Android `SDL_main`. An enum crosses as SDL's own value from `SdlConstants.kt`. Java calls
must exist on Android API 24, the oldest the engine will run on. C that SDL calls on a thread of its
own gets its environment from `klyph_thread_env` (`threads.c`): SDL has attached its threads on
Android already, and elsewhere the first call attaches one, as a daemon, and SDL's thread-local
storage detaches it as its function returns (a `pthread_key_create` destructor runs too late on
macOS, where the JDK has forgotten the thread by then and its `Thread` never ends). Such a thread
never returns to Java, so C makes no local reference on it, and class and method ids are looked up
on the thread that registers the callback, since a thread attached from C does not find an app's
classes on Android.

On Android SDL's `SDLActivity` starts the game: once it has a surface it calls `SDL_main`
(`main.c`) on its own thread, which runs the static `main(String[])` of the class named by the first
of the activity's `getArguments()`, such as `game.MainKt`, with the rest. It returns 0, or 1 after an
exception, whose stack trace goes to logcat as `System.err`. `Sdl.runMain` just calls its body there.
`SDL_main` takes its Java environment from SDL (`SDL_GetAndroidJNIEnv`), so it also runs when the
activity leaves `klyphjni` out of `getLibraries()` and SDL opens it with `dlopen` as the main shared
object: `JNI_OnLoad` then runs when the game first reaches `Jni`, whose `init` loads the library.
`src/jvmMain/resources/META-INF/proguard/klyph-platform.pro` in the jar tells an app's R8 to keep
what C looks up by name: `Jni`'s functions, `AudioCallback.render` and `LifecycleWatch.deliver`
(`KeepRulesTest` holds it to the code). A new Kotlin method called from C needs a line there. It is
not in `META-INF/com.android.tools/r8/`, which only R8 reads and which would hide the other folder.

Still to come for Android: the frame loop and lifecycle, with the Back gesture and how an
exception ends the process (issue 162), assets and saves (163), audio's settings (164), the `X::class` allocations (165), the plugin's
Android builds (166) and the phone kit, density, system bars and haptics included (167). Until 163 a game's relative asset paths do not open there: SDL's base path is `./`,
which the engine puts before a relative path twice and SDL takes off once.

`./gradlew :klyph-platform:compileJni`, part of `check`, compiles it for Android's `arm64-v8a` and
`x86_64` into `klyph-platform/build/jni/<abi>/libklyphjni.so`, with 16 KB segments, linked against
the `libSDL3.so` of SDL's Android package. It needs an NDK r27 or newer: `-Pklyph.android.ndk=<NDK
folder>`, else `ANDROID_NDK_HOME`, `ANDROID_NDK_ROOT`, or the highest version under `ndk/` of the
SDK in `ANDROID_HOME`, `ANDROID_SDK_ROOT` or the system's usual folder (`AndroidNdkLocator` in
`buildSrc`; a set property is the only candidate). Without one those tasks are skipped with one
warning that names the fix, and nothing fails. With one, the first build fetches
`SDL3-<version>.aar` from SDL's Android release archive into `<Gradle user
home>/caches/klyph/sdl3/<version>/android/` (the root task `fetchSdl3Android`, checked against
hashes pinned in `Sdl3Release.kt`); `-Psdl3.android=<path to the .aar>` names one instead, to build
offline, and `klyph.sdl3.download=false` does not stop the fetch.

`compileJniHost` compiles the same sources for the machine running the build, against the host's
SDL3 and the headers of the JDK that runs the tests, with `cc` or `clang`, on macOS and Linux. It
is never published and only the JVM tests load it: `jvmTest` of `klyph-platform`, `klyph` and
`samples` gets it on `java.library.path`, and `klyph.basePath`, a folder under the module's build
directory, which stands in for `Files.basePath` since SDL answers with the JDK's own folder. On
Windows, without SDL3 or a C compiler, or with `-Pklyph.jni.host=false`, it is skipped with a
warning and the tests that need it (`klyphJniTests(…)` in the build files) are left out.

`buildSrc`'s own tests run with `./gradlew -p buildSrc check`, not with the root `check`.

## Frame order

`runApp` runs STARTUP once and applies the scene transitions queued so far. The internal
`FrameDriver` then paces the frames, each with the time since the previous one began or
`AppConfig.frameDelta` when set. Each frame (the internal `FrameIntake` opens it) runs: drop last
frame's events and input edges, hand the top scene's touch gamepad declaration to the input,
translate platform events into `app.input` and `app.events`
(publishing `MemoryWarningReceived` after a warning; the input's `endFrame` then shows, hides and
follows the touch gamepad), start `Time` with the frame's clamped delta
and advance the top scene's `Scene.elapsed` by it (`SceneStack.advanceClock`, never by a fixed
step), refresh audio, toggle the overlay, INPUT, FIXED_UPDATE zero or more times (interpolated transforms
recorded before each step, then every `Velocity` applied to its `Transform` after the step's
systems and their commands, by the fixed step length, then through `app.collisions.moveBodies` every
`KinematicBody` carried by its floor if that solid moved since the last step (both axes, before
anything else, so a descending platform keeps its rider), pushed along the move of every other
solid that moved into it (crushed and left where the push stopped when a solid is in the way; one-way
solids never push), pushed out of the solids it overlaps and moved against the solids), propagate transforms, detect collisions and publish `Overlap` events,
UPDATE, count down `Lifetime` and advance `Fade`, advance particles, advance sprite animations
(publishing `AnimationFinished`), LATE_UPDATE, propagate transforms, RENDER, queue the touch gamepad
when shown and then the overlay on `app.canvas`, clamp `app.camera` to its bounds, plan the `ParallaxLayer` copies and the `TileLayer` cells in view from it, draw tile cells and sprites,
`Text`, particles and `app.canvas` (with a design size that leaves bars, the visible area's fill first; BACKGROUND runs with
the screen projection, WORLD runs with the camera's, then SCREEN runs with the screen projection again) and present, apply scene transitions (zeroing `app.camera`'s `offsetX`/`offsetY` when one applied), quit if `AppConfig.frameLimit`
or `timeLimit` is reached. Inside FIXED_UPDATE, `isJustPressed` and `isJustReleased` count fixed
steps instead of frames: `ButtonStates` stamps each change with the number of the step that will see
it, from the `StepClock` the loop advances through `Input.beginFixedStep`, so the first step after a
press sees it once, even when the frame of the press ran no step. Commands apply after every system,
after each of the lifetime/fade, particle and animation steps (so what they destroy is gone before
the next step) and after the second propagation. Scene systems run after the App-level systems of
the same phase. A pushed scene freezes the one below: its systems do not run, its `Scene.elapsed` stops, its velocities, kinematic bodies, lifetimes, fades,
particle emitters, sprite animations and colliders stand still (its solids stop nothing and do not move, and a moving solid of a scene above neither carries nor pushes its bodies) (the engine steps skip them and
collision detection leaves them out), its entities keep rendering. A frozen body keeps its flags: one
that landed in the last step before the freeze still reads `hasLanded` through it, and its scene's
systems see that landing in their first step back, as `Scene.elapsed` stands still. `SceneStack.enter` sets `elapsed`
to zero for every push and replace and restores the old value if `onEnter` throws; a scene that left
keeps its last value until it enters again. The engine steps ask the internal
`SceneStack.isFrozen(owner)` for an entity's owner id, and entities of no scene are never frozen;
games cannot ask, so a game keeps its game logic in scene systems, which leaves frozen entities
untouched. After the last frame the internal `endRun` runs the `onSave` actions (`AppLifecycle.saveAtEnd`,
skipped when they ran and no frame has run its systems since), then every scene leaves the stack, top first,
and SHUTDOWN runs; an exception from any of the three skips the rest, and a system that threw
reaches none of them.

On the JVM, which Android will run on, the engine's work in a frame allocates nothing once warm, short of the
`Overlap` of a pair that has just started to overlap. `FrameAllocationJvmTest` counts it over `HeadlessFrames`,
which runs `FrameLoop.frame` without the window, the pump and the sprite pass; a step added to the loop belongs
there too. What allocates on the JVM and not visibly in the source: `T::class` and `value::class` (the class-keyed
maps go through `typeKeyOf` and `runtimeTypeKeyOf`, the `java.lang.Class` there and the `KClass` on
Kotlin/Native), a `Duration` or other value class passed through a generic, such as `coerceIn` or a function type
(`FrameStep` is an interface for that), a nullable value class returned (`acquireSwapchainTextureOrElse`) and a
time mark made through `TimeSource.WithComparableMarks`. On Kotlin/Native the same scene makes its `Overlap`s and
a `KClass` for each `value::class` (`FrameAllocationTest` bounds it there).

Lifecycle (iOS sends the signals and a desktop none; Android's wait for issue 162). `EventPump(lifecycleListener)` adds an SDL event
watch (`SDL_AddEventWatch`, a `staticCFunction` in `EventSource.native.kt` with a `StableRef` to the pump's `LifecycleRelay`, and on the JVM `watch_lifecycle` in `events.c`, which calls `LifecycleWatch.deliver`; removed in `close`; SDL holds its watch lock while the listener runs),
because SDL never queues the six lifecycle events and the system may stop the process before the
next poll; the watch sees every event SDL adds, reads the type through the C helper
`klyph_event_type` in `sdl3.def` and compares `Int`s, so it allocates nothing (`LifecycleWatchTest`
counts with the GC on native and in bytes of heap on the JVM), and an exception from the listener is kept and thrown from the poll call that
was running, and the relay has the source queue an `SDL_EVENT_USER` with `SDL_PeepEvents` (no watch call) so a
`waitOrNull` blocked in SDL returns and throws it at once (a stored one throws before any wait). `runApp` gives the signals to the internal `AppLifecycle` (ACTIVE, INACTIVE,
BACKGROUND), which ignores repeats (iOS sends every signal twice): `WILL_ENTER_BACKGROUND` makes it
INACTIVE, where frames run and draw as usual and SDL's own `WindowFocusLost` tells the game (a lock, on iOS 27.2, is will-resign-active, did-become-active about a second later and both background signals within two frames, so a game sees `WindowFocusLost`, `WindowFocusGained` and `WindowFocusLost` again and should not resume on the gain alone);
`DID_ENTER_BACKGROUND` makes it BACKGROUND, runs the `onSave` actions, then the `onSuspend` actions
(one sequence: a save action that throws keeps the suspend actions from running), and pauses the
audio device inside the watch; `App.isActive` reads `AppLifecycle.isActive` through the internal
`App.lifecycle` that `runApp` sets right after making the `App`: `state == ACTIVE` and no departure
unseen, `leaveActive` counting departures and `AppLifecycle.beginFrame`, which `FrameIntake.begin`
calls as a frame goes on to its systems, keeping the count the frame before saw (the engine itself
reads `state` and `isInBackground`), and `saveAtEnd` comparing the frames begun with the count at
the last save; `DID_ENTER_FOREGROUND` ends either and resumes the device. The frame that learns
of the background stops right after its events: no system runs, `Time` and the scene clocks do not
advance and it counts as no frame, and its events and input edges carry over to the first frame
back, which drops nothing first. While in the background `FrameDriver` polls (translating events
into the carried frame) and sleeps 16 ms, with no GPU call, and the first frame back gets the delta
of the last frame before, so nothing jumps and no catch-up step runs (`FrameDriver` compares
`AppLifecycle.backgroundEntryCount` with the count it saw at the last frame, so a trip that begins
and ends inside one frame's intake or systems gives the next frame that delta too); `AppConfig.frameDelta` runs
are untouched. A quit in the cut frame or in the background ends the loop with no further frame
(no system sees `QuitRequested`; the save actions, which ran on the way there, do not run again,
nor after a quit that comes in the poll of the return, and scene exits and SHUTDOWN still run). At most one
`MemoryWarningReceived` reaches a frame, carried or not. `TERMINATING` (iOS's
`applicationWillTerminate`, as when the player closes the app from the app switcher while it is on
screen; UIKit would then `exit(0)` itself) runs the save and suspend actions if they have not run since the app was
last active and then calls `AppLifecycle.endProcess`, `Sdl.exitTerminated` by default, also after
printing an action's exception with its stack trace; a fake that returns sees one call per signal,
so two, and the exception then propagates. Leaving ACTIVE and becoming ACTIVE both forget that the
actions ran, which matters only where the end returns. The watch is added only where the `expect val`
`platformSendsLifecycleSignals` is `true`: its native actual is `true` on iOS alone, and its JVM actual, which is Android's, is `false` until issue 162 runs the loop through an Android background (the watch itself works and is tested;
the internal constructor's `watchesLifecycle` forces it for `LifecycleWatchTest` on the host), so
a desktop event never enters Kotlin. The `onSave` and `onSuspend` actions live in two internal
`ActionList`s. `FrameDriverTest` (over the real `FrameIntake` and `endRun`), `FrameIntakeTest`,
`AppLifecycleTest`, `ActionListTest` and `RunEndTest` (`endRun` over the scene tests'
`SceneHarness`) script the signals over a `TestTimeSource` with no window.

`runApp` runs all of this inside `Sdl.runMain` (`@KlyphPlatformApi`, the internal `MainRunner` in
`klyph-platform`). On a desktop that calls the body, so `runApp` returns after SHUTDOWN and an
exception from `setup` or a system propagates out of it. On iOS it calls `SDL_RunApp` from the
Kotlin `main`, which starts UIKit and calls the body back on the main thread once the app has
launched; the blocking loop runs there unchanged, because SDL's event pump runs the system's run
loop. iOS keeps the process alive after that body, so `MainRunner` ends it with `exit`: status 0
after a normal end, 1 after printing the exception and its stack trace to standard error when one
left the body. So on iOS nothing after `runApp` in a `main` runs, and a game's end-of-run code
belongs in a SHUTDOWN system, where the five games' autopilot checks already are (a failed
`check` there is the exception that gives status 1). A nested `Sdl.runMain` calls its body
directly. `Sdl.exitTerminated` (`@KlyphPlatformApi`, `MainRunner.exitTerminated`) does something
only while a body runs inside SDL's entry point, so in an app on iOS: it prints `TERMINATED_LINE`,
`klyph: iOS ended the app before it ended by itself, so no SHUTDOWN system ran.`, to standard
error and ends the process with `EXIT_STATUS_TERMINATED`, 2, through `fflush(null)` and `_exit`,
because it is called inside SDL's event watch inside `applicationWillTerminate` while the audio
thread may be in a Kotlin callback, where `exit`'s handlers and the runtime's shutdown must not
run; `runIosDevice` matches the line's start, `klyph: iOS ended the app`, a plugin test reading
`MainRunner.kt` to keep the texts equal. `MainRunnerTest` covers the rules with fakes on the host and in the simulator; the real
`SDL_RunApp` path runs only in an app on a device. `Files.writeBytes` with a relative path
resolves into the read-only app bundle on iOS and fails there (`Files.isBasePathReadOnly`), so on
iOS `runApp` sets `Window.captureDirectory` to a function returning the storage folder (so the
folder is still found only at the first capture or save), where a relative
`KLYPH_SCREENSHOT` or `Window.capture` path then lands, and each file saved there prints
`klyph: frame capture <path as asked for> saved to <full path>` to standard output
(`captureSavedLine` in `FrameCapture.kt`, which `runIosDevice` matches exactly by the path it
asked for, a plugin test reading that file to keep the texts equal; nothing is printed without
`captureDirectory`, so desktop output is unchanged); a game's own files go through `app.storage`.

## Audio

klyph mixes its own voices (`klyph.audio`) on SDL's audio thread: `AudioDevice` in
`klyph-platform` calls `Audio.renderer` from its callback, and effects are resampled, panned and
summed there with music decoded a block at a time by stb_vorbis. The main thread talks to the
mixer only through lock-free single-producer single-consumer rings (commands in, finished music
streams back) and atomics, and the mix path allocates nothing. `Audio`, `Music` and `Assets` are
main thread only. Without an audio device `runApp` prints one line to stderr, and with
`AppConfig(audio = AudioConfig(output = AudioOutput.NONE))` it prints nothing; either way every audio call
does nothing, so CI and autopilot runs are quiet. `Audio(config)` without an app mixes through `renderer` (a `@KlyphPlatformApi` member) by hand, which the tests,
samples and the `benchmarkMixer` task use. `SDL_AUDIO_DRIVER=dummy` gives a device that discards
its output; environment variables that are not `KLYPH_*` reach a Gradle run task only with
`--no-configuration-cache`, because the cached task keeps the environment it was configured with.

On the JVM SDL's audio thread calls `fill_stream` in `audio.c`, which calls `AudioCallback.render`
for each block of at most `bufferFrames` frames, copies the block out of the `FloatArray` that lives
as long as the device and gives it to SDL. `AudioCallback` catches what the renderer throws, errors
such as `OutOfMemoryError` too, keeps the first as the device's failure and fills silence from then
on, as the native callback does. `closeAudioStream` relies on SDL: `SDL_DestroyAudioStream` takes
the device's lock, which the audio thread holds through the whole callback, so nothing is freed
under a running renderer, and it waits in C, where a garbage collection does not wait for it; a
renderer must not wait for the thread that closes. A block and a `VorbisStream.read` allocate
nothing, in Kotlin or through JNI, which `AudioDeviceJvmTest` counts in bytes of heap. The tests
that open a device use SDL's dummy driver on every machine, chosen by a hint on native and by
`SDL_AUDIO_DRIVER=dummy`, which `klyph-platform/build.gradle.kts` sets for `jvmTest`.

`AudioConfig.category` (`AudioCategory` in `klyph.platform`, no opt-in, like `SamplerFilter`:
`AMBIENT`, the default, muted by Silent mode with the player's music mixed under it, or
`PLAYBACK`, heard in Silent mode with other apps' audio ducked) reaches `AudioDevice.open`, which
on iOS only sets `SDL_HINT_AUDIO_CATEGORY` to `ambient` or `playback` (the internal pure
`audioCategoryHintOrNull`) next to the buffer-size hint, before `SDL_OpenAudioDeviceStream`. SDL
3.4.22 reads the hint only in `UpdateAudioSession` (`SDL_coreaudio.m`, iOS section), which the
device open calls, and with no hint uses the playback category mixed with others, which Silent
mode does not mute, so klyph always sets it. The JVM actual ignores the category, on Android too,
until what it means there is decided (issue 164). SDL handles the rest itself and klyph adds nothing:
an interruption (a call, an alarm, Siri) pauses SDL's AudioQueue, so the callback and the mixer
stop where they are, and the queue restarts at the interruption's end or, as iOS may send no end,
at `UIApplicationWillEnterForeground` and `DidBecomeActive`; a route change (headphones out) is
followed by the AudioQueue on its own. Frames still run during an interruption while the app is
on screen, so `Audio` commands sent then wait in the ring (256) and apply together on the return,
the overflow dropped and counted in `AudioStats`.

## Shaders

Shaders are written once in HLSL under `klyph/src/shaders/` as `<name>.vert.hlsl` or
`<name>.frag.hlsl`. `./gradlew :klyph:compileShaders` runs SDL_shadercross and regenerates
`klyph/src/commonMain/kotlin/klyph/render/generated/Shaders.kt`, which embeds MSL, SPIR-V and
DXIL plus resource counts as `CompiledShader` values. That file is checked in; commit it together
with the HLSL change. The task runs before every Kotlin compile and is skipped with a warning when
the tool is missing (default path `~/.local/shadercross/bin/shadercross`, override with
`-Pklyph.shadercross=<path>`). Binding conventions for HLSL: vertex storage buffers `space0`,
vertex uniforms `space1`, fragment samplers `space2`. Pad a uniform block with separate `uint`s,
not a `uint3`, which Vulkan 1.0 wants at a multiple of 16 bytes and its validation layer rejects. The MSL entry point is `main0`;
`GpuDevice.createShader(CompiledShader)` handles that.

## CI runners

`.github/workflows/ci.yml` runs the Linux and Windows jobs on GitHub's runners and the macOS job
where its `route` job says: GitHub's `macos-26`, the self-hosted Mac with the label `klyph-mac`
(a Mac mini at home, about 5 minutes a run where GitHub's runner takes about 40), or both. The
repository variable `KLYPH_HOME_RUNNERS` decides: `on` uses the Mac, `trial` runs the job on both,
and anything else, unset included, uses GitHub's runner only, so
`gh variable set KLYPH_HOME_RUNNERS --body off` takes the Mac out of rotation without a commit.
The Mac is used only while GitHub lists it as online, which `route` asks with the secret
`KLYPH_RUNNER_STATUS_TOKEN` (a fine-grained token, repository permission Administration: read;
when it is missing or has expired `route` prints a warning and every run uses GitHub's runner),
and never for a pull request from a fork. The repository is public, so "Require approval for all
external contributors" stays on in the Actions settings: a fork's pull request could otherwise
name the label itself and run its code on the Mac.

`tools/ci-runner/setup-mac.sh` sets such a Mac up from nothing but Xcode, in three commands
(`admin`, `runner`, `service`; its header says who runs which). The runner is the standard,
non-admin account `ci`, started at boot by the launchd daemon `com.eventslooped.klyph.ci-runner`,
so it runs outside any desktop session: SDL finds no display there ("The video driver did not add
any displays"), while the iOS Simulator tests run fine. That is why the `screenshot` job is a job
of its own on `macos-26`: the macOS job uploads `sandbox/build/bin/macosArm64/debugExecutable/`
as the artifact `sandbox-macos-<hosted|home>` and `screenshot` runs that binary, which finds SDL3
in Homebrew's folder on either machine. The Mac keeps its disk between runs: `~/.konan`, the
Gradle user home with its build cache and the iOS frameworks are never cached through
`actions/cache` there (`setup-klyph` skips those steps when `runner.environment` is
`self-hosted`), the checkout deletes every build folder, and the step "Forget earlier runs"
deletes klyph's artifacts from `~/.m2` so that a stale publication cannot pass the consumer tests.
`ci` cannot run `brew`, so a new SDL3 version, a new Xcode or a new simulator runtime is installed
by an admin on the Mac. `release.yml` and `docs.yml` always run on GitHub's runners: the signing
key and the Maven Central credentials never reach a self-hosted machine.
