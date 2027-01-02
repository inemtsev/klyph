# Changelog

All notable changes to klyph are recorded here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- `klyph`, `klyph-platform` and `klyph-physics` build for `iosArm64` and `iosSimulatorArm64`, and their tests run in the iOS Simulator.
- `runApp` runs on iOS from the same `main` as on the desktop, and ends the app there after SHUTDOWN.
- On iOS a frame capture prints `klyph: frame capture <path> saved to <full path>` once its file is written.
- `app.storage` reads and writes a game's saved files, such as a best score, in a folder of its own on every system.
- `AppConfig.storageName` names that folder, and `AppConfig.storageRoot` puts it somewhere else.
- `Files.writeText` and `Files.delete`.
- `app.onSave { }`: the one place to save, run as an iPhone or iPad sends the app to the background and after the last frame of a run on every system.
- `app.isActive`: `false` while Control Center, the notification list, the app switcher or the lock screen covers the game on an iPhone or iPad, so it can pause; always `true` on a desktop.
- `app.onSuspend { }`: runs as an iPhone or iPad sends the app to the background, for work only a phone needs.
  In the background the engine draws nothing and pauses the sound, and the return brings no jump in time.
- `MemoryWarningReceived`: published when an iPhone or iPad runs low on memory.
- On iOS a game closed from the app switcher while on screen runs its `onSave` and `onSuspend` actions, prints that no SHUTDOWN system ran and exits with status 2.
- Gradle plugin: `iosArm64` and `iosSimulatorArm64` targets on a Mac, and the target name `ios`, which selects both where Xcode can build them and nothing elsewhere: `klyph { targets = listOf("host", "ios") }` gives a game's library module its iOS code.
- Gradle plugin: `-Psdl3.xcframework=<path>` links the iOS targets against an `SDL3.xcframework` you name; without it the build fetches one.
- Gradle plugin: `klyph.allTargets` lists the targets `all` selects on this machine, and `klyph.sdl3FrameworkDirOf(target)` gives the folder of an iOS target's `SDL3.framework`.
- Gradle plugin: `klyph { ios { bundleId = "..." } }` builds the game as an iPhone app, with `displayName`, `icon` and `teamId` optional; see the [Run on your iPhone guide](https://inemtsev.github.io/klyph/guide/iphone.html).
- Gradle plugin: `runIosDevice` runs the game on the paired iPhone with its output in the terminal and fails unless it exits with code 0.
- Gradle plugin: `runIosDevice` passes `-Pklyph.<name>` to the phone and copies a relative `-Pklyph.screenshot` back.
- Gradle plugin: `assembleIosDevice` builds and signs the release app for the paired phone, `assembleIosSimulator` an unsigned simulator app, each with a `Debug` variant.
- Gradle plugin: `openIosProject` opens the generated Xcode project for its debugger and Instruments, and `generateIosProject` writes it alone.
- Gradle plugin: `klyph.ios.teamId`, which wins over `ios { teamId }`, and `-Pklyph.ios.device=<name or UDID>` set the team and the phone outside the build file, and `-Pklyph.ios.bundleId` replaces a game's bundle id for one run.
- Gradle plugin: `checkIosSetup` checks Xcode, the signing certificate, the team id, the phone, Developer Mode and the app's profile, one line each with the fix.
- Gradle plugin: without a team id, the phone tasks print the `klyph.ios.teamId` line for each team with a certificate in the keychain.
- Gradle plugin: `runIosDevice` waits up to a minute for a locked phone to be unlocked, then starts the game.
- `app.input.fingers`: every finger on a touch screen, each a `Finger` with its position, movement, edges and `isCancelled`.
- `FingerPressed`, `FingerMoved` and `FingerReleased` events.
- `AppConfig.mouseEmulation` and `app.input.mouseEmulation`: whether the first finger also drives the mouse, which it does by default; `app.input.mouse.fingerOrNull` tells which finger does.
- `app.input.lastUsedDevice`: keyboard and mouse, gamepad or touch, for showing the right prompt.
- `AppConfig.touchSimulation` and `KLYPH_TOUCH=1`: the mouse acts as one finger, to try touch controls on a desktop.
- Gradle plugin: `-Pklyph.touch=1` passes `KLYPH_TOUCH` to `run`, `runRelease` and `runIosDevice`.
- `app.window.safeArea`: the part of the window no camera housing, rounded corner or home indicator covers, for placing a HUD; the whole window on a desktop.
- `WindowSafeAreaChanged`: published when the safe area changes, as when a phone turns between portrait and landscape.
- Gradle plugin: `ios { orientation = landscape }` sets which way the app is held, `landscape` (the default), `portrait` or `any`, on iPhone and iPad.
- On iOS the status bar is hidden and every system swipe from an edge takes two: leaving the game, Control Center and the notifications.
- The debug overlay is drawn inside the safe area, with its two columns one under the other on a narrow screen.
- `AppConfig.designSize`: draw for one screen size, such as `DesignSize(640, 360)`, and klyph scales it to fit the safe area at full resolution; `safeArea` is then in design units and never reaches into a bar.
- `ScaleMode`: `EXPAND` shows more of the world on a screen of another shape, `FIT` adds black bars, `INTEGER` keeps pixel art at whole pixels and `STRETCH` fills the window.
- `app.window.visibleArea`: the part of the screen the player sees, in design units, for a pause dimmer or edge art.
- `DesignSize.visibleAreaOf`: the visible area for a window of a given pixel size with nothing covering it, for layout tests.
- `AudioConfig.category`: `AudioCategory.AMBIENT`, the default, lets an iPhone's Silent mode mute the game and plays over the player's own music; `PLAYBACK` keeps the game heard.
- `app.haptics.play(strength)`: a short tap in what the player holds, the iPhone after a touch and the gamepads after a pad; `AppConfig.haptics`, `app.haptics.isEnabled` and `KLYPH_HAPTICS=0` turn it off.
- `addTouchGamepad { }` on the app or a scene: sticks and buttons drawn on a touch screen that read as a gamepad in `app.input.gamepads`, shown while the player uses touch, with a light haptic tap on each button press.
- `Finger.isOnTouchGamepad`: `true` for a finger on a touch gamepad stick or button, so a game that reads its fingers can skip it.
- Gradle plugin: `klyph.sdl3LibraryDir` and `klyph.sdl3AndroidAar()` give native code of your own the host's SDL3 library folder and SDL's Android package; `-Psdl3.android` names a package to use offline.

### Changed

- `-Pklyph.targets=all` on a Mac includes the two iOS targets, and on Linux and Windows stays the four desktop ones.
- `-Pklyph.sdl3.download=false` covers the desktop SDL3 only; the iOS targets still fetch their xcframework unless you pass `-Psdl3.xcframework`.
- On a Mac with Xcode, a game with an `ios { }` bundle id adds the two iOS targets without `-Pklyph.targets`.
- iOS executables carry the installed iPhone SDK's version, so new phones run them full screen.
- Gradle plugin: `run` and `runRelease` stop on a malformed `-Pklyph.screenshot` or `KLYPH_SCREENSHOT`, which the game would ignore, before anything links.
- On a touch screen klyph turns the first finger into the mouse itself, in place of SDL, with SDL's events, window bounds and click counts.
- Bug Squish draws at a design size of 1280 by 720, so its HUD keeps clear of the picnic in a small window.
- Bug Squish plays on an iPhone with touch: every finger swats, and a button at the top right pauses.
- Topple plays on an iPhone with touch, and keeps its best score and the level reached between runs.
- The Last Orbit plays on an iPhone, with touch flippers and plunger, and keeps its high score between runs.
- The shooter runs on an iPhone, pauses there when covered, keeps its best score between runs and scales with its window.
- Rooftop Roller plays on an iPhone with touch, and keeps its best score between runs.
- On an iPhone or iPad Silent mode now mutes the game, which `1.6.0-alpha01` did not.
- The API reference is in the javadoc jar of `klyph`, `klyph-platform` and `klyph-physics` only; the per-target artifacts' javadoc jars hold a note saying where it is.
- The API reference no longer lists the `name` and `ordinal` of every enum, or the `message` and `cause` of every exception, inherited from Kotlin.

### Fixed

- The sprite shader's uniform block follows Vulkan 1.0's layout rules; the Vulkan validation layer reported the old one as an error.

## [1.5.0] - 2026-12-09

Physics in action: scene-scoped physics worlds, impulses, impact speeds, rolling resistance and
safe handles proved in two new physics games, plus SDL3 3.4.22 and a performance pass across
rendering, physics and the platform layer.

### Added

- `SceneBuilder.addPhysics`: a physics world per scene, new each time it enters, frozen under a
  pushed scene, and what `app.physics` returns while the scene is the topmost with one.
- `SceneBuilder.onPrepare`: an action that runs as a scene enters, before all of its `onEnter` actions.
- `Scancode.SLASH`, `COMMA`, `PERIOD` and the other punctuation keys.
- `CollisionLayers.minus`: `CollisionLayers.ALL - WALLS` for every layer but one.
- Physics handles know their world and when their thing was removed: `isAlive` is `false` for a
  removed body's handle, even once a new body has its slot.
- `PhysicsBody.of(body)` links to a body of any world, the app's or a scene's, and only that world moves the entity.
- `RigidBodies.applyImpulse`, `applyAngularImpulse` and `addVelocity`: strike a body, at a point if you like, and wake it.
- `Physics.entityOrNull(body)`: the entity linked to a body, so a contact leads to the piece it hit.
- `RigidBodies.originXOf` and `originYOf`: where a body's shapes' origin is, the point a linked entity follows, as `xOf` and `yOf` give the centre of mass.
- `Touch.otherThan`: the other side of a touch, whichever slot your thing is in.
- `Events.isTouching(body)`: whether a rigid body touched anything in the last step, asleep or not, for "can it jump?" and "is it airborne?".
- `Touch.approachSpeed`: how fast two things were closing when they began to touch, for hit sounds and screen shake.
- `RigidBodies.setLinearDamping` and `setAngularDamping`: slow one body on top of the world's damping, for a balloon or a leaf.
- `Material.rollingResistance`: a rolling ball slows to a stop and rests on gentle slopes.
- `RigidBodies.disable` and `enable`: take a body out of the world and put it back, keeping its handle.
- `RigidBodies.setKind`: hold a body still as kinematic or static, and let it go again as dynamic.
- `games/topple`: a slingshot destruction game built on `klyph-physics`.
- `games/flipper`: The Last Orbit, a pinball table built on `klyph-physics`.

### Changed

- A scene's builder takes several `onEnter` and `onExit` actions and runs them in order; a second one used to throw.
- Physics store calls throw `IllegalArgumentException` for a removed handle or one of another world;
  they used to act on whatever had taken the slot, and removing twice did nothing.
- A `PhysicsBody` link puts its entity on the body when it is linked, not after the first step, so a table built while paused is drawn in place.
- `Touch` is a class whose objects each `Touches` list reuses every step: keep its sides, not the touch.
- Default downloaded SDL3 release bumped from `3.4.18` to `3.4.22`.
- Performance pass across SDL3 GPU/event/audio plumbing, ECS/transform propagation, sprite/tile/particle extraction and `klyph-physics` (rigid solver, narrowphase, particles and coupling).

### Fixed

- SDL3 swapchain frame capture, minimized-window spin, Ogg Vorbis buffer pinning, and physics pool and allocation bugs.

### Deprecated

- `PhysicsBody.of(body, world)`: the world is not needed, as `PhysicsBody.of(body)` finds it from the handle.

## [1.4.0] - 2026-11-29

Let's get physical: `klyph-physics`, an optional module where crates stack and tumble, blobs
squash, ropes tear and sand pours.

### Added

- `klyph-physics`, a new module: a 2D physics engine with rigid and soft bodies, particles and sand,
  ropes and cloth that tear, joints and motors, a level of solid tiles with slopes, contact and
  sensor events, raycasts and queries; see the [Physics guide](https://inemtsev.github.io/klyph/guide/physics.html).
- `App.addPhysics` steps it in the fixed step, `PhysicsBody` moves an entity with its body, and
  `PhysicsWorld.rigidBody(collider, transform)` builds a body from a klyph `Collider`.
- `games/physics`: a playground of eighteen physics scenes, from a blob garden to a 5 000-grain stress test.

## [1.3.0] - 2026-11-21

Levels that move: maps painted in Tiled and loaded in one call, platforms that carry the
hero, and sprites packed into shared atlas pages behind the scenes.

### Added

- `assets.tileMap(path)` and `tileMapOrNull`: load a level saved from the Tiled map editor as JSON.
- `TileLayer`, `Tile` and `TileSet`: draw a grid of tiles, only the cells in view, and change cells as the game runs.
- `Commands.spawnTileLayer` and `spawnSolids`: draw a map layer, and make its tiles marked `solid` or `oneWay` into solids.
- `TileGrid.tileAt` and `solidRectangles`: ask which tile is under a point, or get a layer's walls as merged boxes.
- Moving platforms: a `Solid` with a `Velocity`, an error before, carries the bodies on it and pushes those in its way.
- `KinematicBody.floorVelocityX` and `floorVelocityY`: the moving floor's speed, for a jump that keeps its momentum.
- `KinematicBody.wasCarried` and `isCrushed`: say when the floor carried the body, or a moving solid crushed it.
- `Assets.region` packs its files into shared atlas pages: sprites of different files in one layer draw in one call.
- `AppConfig.atlas` and `KLYPH_ATLAS=0`: give every file its own texture again, to compare while debugging.
- `ParallaxLayer.anchorX` and `anchorY`: place a layer where it should be when the camera starts, with no arithmetic.
- `Sprite.tiled(region, width, height, scale)`: a sprite that repeats its region at the region's own size.
- `SceneStack.current`: the top scene without a null check, so a scene system reaches its own clock.
- `Assets.region(path)` and `regionOrNull`: load an image as a `TextureRegion` in one call, for a `Sprite`.
- `Image.drawLine` and a source rectangle on `Image.draw`: paint a one-pixel line, or cut one picture out of a sheet image.
- `KinematicBody.wasPushedOut` and `isStuck`: say when a move pushed the body out of a solid, or found no way out.
- `AppConfig.frameDelta` and `KLYPH_FRAME_DELTA`: every frame lasts the same game time, so runs and screenshots repeat.
- `Assets.readText` and `readBytes`: read a file under the asset root, for a loader of your own format.

### Changed

- Tiled sprites and `drawTiled` on a clamped texture: the error names the fix, loading with `SamplerAddress.REPEAT`.
- `Camera.offsetX` and `offsetY` reset to 0 when a scene changes: a pause pushed over a shake is drawn centered.
- `Image.fill`, `fillRect`, `fillCircle` and `draw` are extensions now: import them, as in `import klyph.platform.fill`.

### Fixed

- A `KinematicBody` that starts a move inside a solid is pushed out of it instead of passing through.
- `drawnPositionOf` on a child: counts a parent moved earlier in the frame instead of lagging a frame behind.

## [1.2.0] - 2026-11-15

Scrolling worlds: layers that move at their own speed, textures that repeat, a sky under the
world, and a camera that follows what is drawn.

### Added

- `ParallaxLayer`: a sprite that follows the camera at a fraction of the world's speed and repeats to fill the view;
  see the [Scrolling worlds guide](https://inemtsev.github.io/klyph/guide/scrolling.html).
- `DrawSpace.BACKGROUND`: canvas quads in points drawn under the whole world, such as a one-call sky.
- Repeating textures: `SamplerAddress.REPEAT` on `Assets.texture`, `textureOrNull` and `createTexture`, then
  `Sprite.tileWidth` and `tileHeight` or `Canvas.drawTiled` to repeat the texture across a larger area instead of stretching it.
- `Sprite.originX` and `originY`: anchor a sprite to its `Transform` at any point, such as a character's feet, instead of the center.
- `Camera.offsetX` and `offsetY`: shift the view after `follow` and the bounds clamp, such as for a screen shake.
- `drawnPositionOf` on `World` and `App`: where an `Interpolated` entity is drawn this frame, for a camera to follow.
- `World.snapInterpolation(entity)`: draws a teleported or respawned `Interpolated` entity at its new place, with no sweep from the old one.
- `Scene.elapsed` and `elapsedSeconds`: how long a scene has been on top, standing still while another scene covers it.
- `AppConfig.textureFilter` and `Assets.textureFilter`: the filter that textures, sprite sheets and fonts load with
  unless the call passes one, so a pixel-art game sets `NEAREST` once.
- `Image.fillRect` and `Image.draw`: paint a rectangle, or lay one image over another with alpha blending, before `createTexture`.
- `Overlap.otherOrNull(entity)`: the other entity of a pair, or `null` for an entity in neither slot.
- `Time.fixedDeltaSeconds` and `elapsedSeconds`: the fixed step's length and the game time as `Float` seconds, beside `deltaSeconds`.
- `TextureRegion.aspectRatio`: a region's width over its height, to size a sprite by one side without distorting it.

### Changed

- `DrawSpace.BACKGROUND` is the enum's first entry, before `WORLD` and `SCREEN`: an exhaustive `when` over
  the two needs a branch for it, and the ordinals moved.

## [1.1.0] - 2026-11-10

Movement, jumps and floors: the engine moves your entities and stops them at walls and floors,
so a platformer takes as little code as a shooter.

### Added

- `Solid`: makes a box `Collider` a wall or floor, or a one-way ledge with `Passable.FROM_BELOW`.
- `KinematicBody(dx, dy)`: moved by the engine each fixed step and stopped at solids, reporting
  `isOnFloor`, `isOnWall`, `isOnCeiling`, `floorOrNull` and `hasLanded`, with `dropThrough()` for
  ledges. Gravity and jumps stay game code; see the
  [Platformers guide](https://inemtsev.github.io/klyph/guide/platformers.html).
- Sweeps against solids: `Collisions.sweepBox`, `sweepBoxTo`, `sweepCollider` and `floorBelowOrNull`.
- Planning a move without a body: `Collisions.slideBox` and `slideCollider`, into a reusable `BoxSlide`.
- `Velocity(dx, dy)`: applied to the entity's `Transform` each fixed step.
- `ParticleEmitter.burst(region, count, ...)` and `Commands.spawnBurst(x, y, emitter)` for one-shot effects.
- `Animation.speed` and `SpriteAnimation.speed`: a playback rate multiplier.
- `Collider.scalesWithTransform`: set to `false` to keep the hitbox at scale 1 while the sprite squashes or spins.
- `Time.fixedStepCount`.
- Gradle plugin: `com.eventslooped.klyph.library` for a game's shared module, read-only `klyph { }`
  members `hostTarget`, `supportedTargets`, `configuredTargets` and `sdl3IncludeDir`, and
  `klyph.sdl3.download=false` to stop the build instead of downloading SDL3.

### Changed

- `isJustPressed` and `isJustReleased` count fixed steps inside `FIXED_UPDATE`: each press is seen
  by exactly one step. A game that latched presses from `INPUT` for the next step can drop the latch.
- Rooftop Roller runs on `KinematicBody` and `Solid`; its own physics code is gone.
- `Collisions.toString` includes `solids=N`.

## [1.0.0] - 2026-11-04

The first stable release. Code written for 1.0 keeps working in every 1.x release, except the
platform plumbing marked `@KlyphPlatformApi`.

### Added

- `@KlyphPlatformApi`: an opt-in marker on the SDL and GPU plumbing in `klyph.platform` that only
  the engine calls. It is outside the compatibility promise, and games use none of it.
- `AudioOutput` with `DEVICE` and `NONE`, for `AudioConfig.output`.
- `Assets.spriteSheetOrNull` and `Files.readTextOrNull`.
- `Color.BLACK`, `RED`, `GREEN`, `BLUE`, `YELLOW`, `CYAN`, `MAGENTA` and `GRAY`.
- `Keyboard.axis(negative: KeyCode, positive: KeyCode)`, beside the `Scancode` overload.
- The [API reference](https://inemtsev.github.io/klyph/) with inline samples, published on every
  release, and Maven Central publishing from `v*` tags.

### Changed

- `Camera` works in points: zoom 1 is one world unit per point on every display, and
  `viewportWidth`, `viewportHeight`, `worldToScreen` and `screenToWorld` are in points. A game that
  set `zoom = 2 * window.pixelDensity` sets `zoom = 2`.
- `Canvas.drawSprite` and `drawRect` default to `DrawSpace.SCREEN`; pass `space = DrawSpace.WORLD`
  to draw through the camera.
- `ParticleEmitter.lifetime` is a `ClosedRange<Duration>`, such as `0.5.seconds..1.seconds`.
- `World(initialCapacity)` rejects a capacity below 1 with `IllegalArgumentException`.
- `Music.play` throws `IllegalArgumentException` instead of `IllegalStateException` for a stream
  that does not match the track.
- `Files.writeBytes`, `Image.save`, `Window.capture` and `AppConfig.screenshot` create missing
  folders on the way to the file.
- The published javadoc jars hold the Dokka reference instead of being empty.
- The sample games, benchmarks and sandbox read every `KLYPH_*` setting through
  `AppConfig.fromEnvironment`.
- The sample games moved to `games/shooter` and `games/squish` (`:games:shooter`, `:games:squish`).
  The shooter has waves, divers and a boss every fifth wave; Bug Squish hides the cursor and
  toggles fullscreen with F11. Both use the gameplay kit in place of their own copies.
- `AudioConfig(enabled = false)` → `AudioConfig(output = AudioOutput.NONE)`; `AudioConfig.enabled` → `AudioConfig.output`.
- `Assets.texture(image, filter)` → `Assets.createTexture(image, filter)`.
- `Assets.music` → `Assets.musicTrack`, `Assets.musicOrNull` → `Assets.musicTrackOrNull`.
- `CollisionLayers.contains` → `CollisionLayers.intersects`.
- `Collisions.overlaps` → `Collisions.overlapping`.
- `Collisions.overlapsTo` → `Collisions.overlappingTo`.
- `Collisions.firstOverlapOrNull` → `Collisions.firstOverlappingOrNull`.
- `FrameStats.drawCalls` → `FrameStats.drawCallCount`.
- `FrameStats.collisionPairs` → `FrameStats.collisionPairCount`.
- `FrameStats.fixedSteps` → `FrameStats.fixedStepCount`.
- `AudioStats.activeVoices` → `AudioStats.activeVoiceCount`.
- `AudioStats.stolenVoices` → `AudioStats.stolenVoiceCount`.
- `AudioStats.droppedCommands` → `AudioStats.droppedCommandCount`.
- `AudioStats.closedStreams` → `AudioStats.closedStreamCount`.
- `Time.frame` → `Time.frameCount`.
- `Canvas.count` → `Canvas.quadCount`.
- `ParticleEmitter.count` → `ParticleEmitter.particleCount`.
- `ParticleEmitter(region, maxParticles)` → `ParticleEmitter(region, capacity)`.
- `Input.axis(negative, positive)` → `Keyboard.axis(negative, positive)`, called as `input.keyboard.axis(...)`.
- `MouseWheel` → `MouseWheelScrolled`, in `klyph.event` and as `PlatformEvent.MouseWheelScrolled`.
- `EntityBuilder.parent(parent)` → `EntityBuilder.setParent(parent)`.
- `Commands.spawn(build)` → `Commands.spawn(builder)`.
- `SpriteAnimation.animation` → `SpriteAnimation.playhead`.
- `Animation.elapsed` → `Animation.frameElapsed`.
- `GamepadId.id` → `GamepadId.value`.
- `GpuDevice.release(window)` → `GpuDevice.unclaim(window)`.
- `Commands.isEmpty` and `SceneStack.isEmpty` are functions: `isEmpty()`.
- `PcmStream` extends `AutoCloseable`.

### Removed

- The `Animation` component key; `SpriteAnimation` is the animation component.
- `SpriteRenderer`, the public `Texture` constructor, `Entity.raw` and `TextureRegion.u0`, `v0`,
  `u1` and `v1` are internal.

## [0.1.0] - 2026-11-03

First release, on Maven Central as `com.eventslooped.klyph:klyph` and
`com.eventslooped.klyph:klyph-platform`, with the Gradle plugin `com.eventslooped.klyph`.

### Added

- Framework core: `runApp` owns the loop and runs systems in startup, input, fixed update,
  update, late update, render and shutdown phases, with a fixed timestep, a typed event bus fed
  from the platform, and an entity hierarchy whose world transforms propagate each frame.
- Entity world with sparse-set component storage and typed queries over two or three
  components, a command queue and shared resources keyed by class.
- Sprite renderer that pulls per-sprite records from a storage buffer in one draw call; image
  loading, sprite sheets, animation, several textures, a camera and interpolated transforms.
- HLSL shaders compiled ahead of time through SDL_shadercross to Metal, Vulkan and Direct3D 12.
- Keyboard, mouse and gamepad state.
- Audio: WAV and Ogg Vorbis sound effects with volume, pitch and pan, and streamed Ogg Vorbis
  music with fades, mixed by klyph on SDL's audio thread. A game runs silently without an audio
  device.
- Scenes: a stack of scenes with their own systems and enter and exit actions; entities a scene
  spawns are destroyed when it leaves the stack.
- Collisions: box and circle colliders with layers and masks on a uniform grid, `Overlap` events
  and shape queries.
- Particles: emitters with bursts, a continuous rate, ranges for speed, lifetime and rotation,
  gravity, and color and scale blended over each particle's life.
- Text: BMFont fonts with kerning and a built-in 8x8 font, drawn through a `Text` component or
  `app.canvas` in world or screen space; linear or nearest sampling per texture.
- Debug overlay on F3 with frame rate, frame and phase times, entity, sprite and draw call
  counts, audio voices and a frame-time graph.
- Gradle plugin `com.eventslooped.klyph`: host or cross targets, SDL3 lookup and download, asset
  copying, `run`, `runRelease` and `distribute`.
- macOS, Linux and Windows builds, tested in CI.
- Sample games: a top-down shooter and a bug-squishing game for young children.
- Benchmarks: `sprites`, `hierarchy`, `collisions`, `particles` and `mixer`.

[Unreleased]: https://github.com/inemtsev/klyph/compare/v1.5.0...HEAD
[1.5.0]: https://github.com/inemtsev/klyph/compare/v1.4.0...v1.5.0
[1.4.0]: https://github.com/inemtsev/klyph/compare/v1.3.0...v1.4.0
[1.3.0]: https://github.com/inemtsev/klyph/compare/v1.2.0...v1.3.0
[1.2.0]: https://github.com/inemtsev/klyph/compare/v1.1.0...v1.2.0
[1.1.0]: https://github.com/inemtsev/klyph/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/inemtsev/klyph/compare/v0.1.0...v1.0.0
[0.1.0]: https://github.com/inemtsev/klyph/releases/tag/v0.1.0
