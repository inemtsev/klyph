<!-- Snippets: samples/src/nativeTest/kotlin/samples/guide/Input.kt -->
# Input

`app.input` holds the state of the keyboard, the mouse, the fingers on a touch screen and every
connected gamepad as of this frame, so a system asks "is this key down?" instead of following key events. The engine updates
it at the start of each frame's INPUT phase, before any system runs, and it stays the same for
the rest of the frame.

Every device answers three questions per button:

| Call | `true` when |
|---|---|
| `isDown(button)` | The button is held now. |
| `isJustPressed(button)` | The button went down this frame, or since the last step in FIXED_UPDATE. |
| `isJustReleased(button)` | The button went up this frame, or since the last step in FIXED_UPDATE. |

"Just pressed" and "just released" last one frame, or one step in FIXED_UPDATE. A tap shorter
than a frame reads as both in the same frame, so no press is lost. Key repeat does not count as a
press. When the window loses focus every held key and button is released, and reads as just
released that frame, so nothing stays stuck while the game is in the background.

Held state reads the same in every phase. Edges, the "just" calls, follow the phase that reads
them. In INPUT, UPDATE and the other phases that run once a frame, "just" means this frame.
FIXED_UPDATE runs zero, one or several steps a frame, so there it means since the previous step:
the first step after a press sees it and no other step does. A press in a frame that runs no step
waits for the next frame's first step, and a frame's second step does not see it again. A tap
shorter than a step reads as both just pressed and just released in that step, with the key
already up. Read a jump where the physics runs:

<!-- snippet: jump -->
```kotlin
var velocityY = 0f
addSystem(Phase.FIXED_UPDATE) { app ->
    val transform = app.world.get(player, Transform)
    val ground = 500f
    // One step sees each press, however many steps this frame runs.
    val jump = app.input.keyboard.isJustPressed(Scancode.SPACE) || app.input.gamepads.isJustPressed(GamepadButton.SOUTH)
    if (jump && transform.y >= ground) velocityY = -600f
    velocityY += 1800f * app.time.deltaSeconds
    transform.y += velocityY * app.time.deltaSeconds
    if (transform.y >= ground) {
        transform.y = ground
        velocityY = 0f
    }
}
```

Each press reaches one step; a jump buffer or coyote time, which remember it for a few steps, is
game logic, as in Rooftop Roller. A press that a menu reads in INPUT to start the game can also
reach the first step of the scene it starts, when its frame ran no step. The snippets on this page
are code for the setup block of `runApp`.

## Keyboard

A key has two names. A `Scancode` is the key's position, named after the key in that place on a
US keyboard. A `KeyCode` is the label the user's layout gives it. Use scancodes for controls that
depend on where keys sit, such as movement on W, A, S and D, so they work on every layout. Use key
codes when the letter matters, such as M for the map: on a French layout `KeyCode.A` is the key
where Q sits on a US keyboard. Punctuation has scancodes too, such as `Scancode.SLASH` for the key
right of the period.

<!-- snippet: keyboard -->
```kotlin
addSystem(Phase.INPUT) { app ->
    val keyboard = app.input.keyboard
    // By position: the key where W sits on a US keyboard, whatever the layout prints on it.
    if (keyboard.isDown(Scancode.W)) println("Forward")
    // By label: the key that types "m" on the user's layout.
    if (keyboard.isJustPressed(KeyCode.M)) println("Map")
    if (keyboard.isJustReleased(Scancode.SPACE)) println("Jump released")
}
```

The `KeyCode` calls look the key up through the current layout on every call, so a layout switch
takes effect at once. A key code that no key on the layout produces is never down.

`keyboard.axis(negative, positive)` turns a pair of keys, two scancodes or two key codes, into a
direction: -1 while only the negative key is down, 1 while only the positive one is, and 0 while
both or neither are.

<!-- snippet: axis -->
```kotlin
addSystem(Phase.FIXED_UPDATE) { app ->
    val keyboard = app.input.keyboard
    val dx = keyboard.axis(Scancode.A, Scancode.D) + keyboard.axis(Scancode.LEFT, Scancode.RIGHT)
    val transform = app.world.get(player, Transform)
    transform.x += dx.coerceIn(-1f, 1f) * 300f * app.time.deltaSeconds
    // By label: the keys that type "q" and "e" turn the ship, wherever the layout puts them.
    transform.rotation += keyboard.axis(KeyCode.Q, KeyCode.E) * 3f * app.time.deltaSeconds
}
```

For text entry or a key binding screen, read `KeyPressed` events from `app.events` instead: each
carries the `scancode`, the `key` code and `isRepeat`, and they arrive in order.

## Mouse

`mouse.position` is the cursor in window points, with (0, 0) at the window's top-left corner and
y pointing down, the same unit as `window.width` and the canvas's screen space. With a design size
it is in design units from the design rectangle's corner instead, as the canvas is; see
[A design size](text-canvas-and-overlay.md#a-design-size). It is (0, 0)
until the mouse first moves over the window. `mouse.delta` is how far it moved this frame and
`mouse.wheel` how far the wheel or touchpad scrolled: positive y scrolls up, one notch of a wheel
is usually 1, and touchpads report fractions.

`mouse.worldPosition` is the world point under the cursor, seen through `app.camera`. Aim with
it:

<!-- snippet: mouse -->
```kotlin
addSystem(Phase.UPDATE) { app ->
    val mouse = app.input.mouse
    val ship = app.world.get(player, Transform)
    // The world point under the cursor, through the camera as it stood at the start of INPUT.
    val target = mouse.worldPosition
    ship.rotation = Vec2(target.x - ship.x, target.y - ship.y).angle
    if (mouse.isJustPressed(MouseButton.LEFT)) println("Fire at $target")
    if (mouse.wheel.y != 0f) app.camera.zoom = (app.camera.zoom * (1f + 0.1f * mouse.wheel.y)).coerceIn(0.5f, 4f)
}
```

The engine computes `worldPosition` at the start of INPUT, through the camera as it stood then,
its shake offset included. The offset keeps its value until the game changes it or a scene
transition sets it to 0, so the cursor and the picture agree during a shake.
A camera that follows the player in LATE_UPDATE moves after that, so the value is one frame
behind the picture. When it matters, as for a cursor drawn in the world, convert the position
yourself after the camera has moved:

<!-- snippet: mouse-now -->
```kotlin
addSystem(Phase.RENDER) { app ->
    // After a LATE_UPDATE camera move, worldPosition is a frame behind; this is not.
    val underCursor = app.camera.screenToWorld(app.input.mouse.position)
    app.canvas.drawRect(
        x = underCursor.x - 4f,
        y = underCursor.y - 4f,
        width = 8f,
        height = 8f,
        color = Color.WHITE,
        space = DrawSpace.WORLD,
    )
}
```

Buttons are `MouseButton.LEFT`, `MIDDLE`, `RIGHT`, `X1` and `X2`. `MouseButtonPressed` events
also carry the click count, for double clicks. To hide the system cursor or replace it with an
image, see [Shipping](shipping.md).

## Fingers

`input.fingers` lists the fingers on a touch screen this frame, oldest touch first. Each is a
`Finger` with the same reads as the mouse: `position` in screen units, `worldPosition` through the
camera, `delta`, the movement this frame, and `isDown`, `isJustPressed` and `isJustReleased`, which
count fixed steps in FIXED_UPDATE as keys do. Every touch is a new `Finger` object, so two
references are the same finger when they are the same object, and a game can keep one, such as
the finger that holds a stick:

<!-- snippet: fingers -->
```kotlin
var stick: Finger? = null
var stickStartX = 0f
addSystem(Phase.UPDATE) { app ->
    val half = app.window.width / 2f
    for (finger in app.input.fingers) {
        if (!finger.isJustPressed) continue
        // A touch on the left half takes the stick, one on the right half fires.
        if (finger.position.x < half && stick == null) {
            stick = finger
            stickStartX = finger.position.x
        } else if (finger.position.x >= half) {
            println("Fire at ${finger.worldPosition}")
        }
    }
    // The Finger object is safe to keep; once it lifts it reads as up for good.
    val held = stick ?: return@addSystem
    if (held.isDown) {
        val push = (held.position.x - stickStartX).coerceIn(-60f, 60f) / 60f
        app.world.get(player, Transform).x += push * 300f * app.time.deltaSeconds
    } else {
        stick = null
    }
}
```

A finger that lifts stays in the list, reading as up, until both a frame and a fixed step have
seen its release, so a tap shorter than a frame is seen as a key press is, by UPDATE and by
FIXED_UPDATE. It reads as just released in the frame it lifted in. When frames run no fixed step,
as when the display runs faster than the fixed rate, the finger can stay for several frames
before a step sees the lift. At most ten fingers are down at once; an eleventh is ignored. A
trackpad is no touch screen: its touches are not fingers, and a pen, such as an Apple Pencil, is
no finger either: it moves the mouse, as SDL's own pen emulation does.

When the system takes a touch away, as an iPhone does when Control Center opens or a call comes
in, the finger reads as lifted with `isCancelled` set. The player did not lift it on purpose, so
do not fire the shot it was aiming. Losing focus cancels every finger the same way.

`FingerPressed`, `FingerMoved` and `FingerReleased` report every change in order, each with its
`finger` and the position at that moment as `x` and `y`, as the mouse events give it, since the
`Finger` itself moves on. `FingerReleased` has `isCancelled`.

A finger on a stick or button of the [touch gamepad](#touch-gamepad) is listed too, with
`isOnTouchGamepad` set.

### Fingers and the mouse

On a touch screen the first finger also drives `input.mouse`, so code written for the mouse, a
click or a drag, works on a phone without a change. That finger holds `MouseButton.LEFT` and moves
the mouse, with the usual mouse events, until it lifts. Fingers that touch meanwhile never move
the mouse, and none takes over when the first lifts; the next finger that touches drives it.
The events come as SDL's own emulation sent them: the touch places the mouse at the finger, kept
inside the window, with a `MouseMoved` of no movement, then presses the button; the lift releases
it where the mouse is. Touches count clicks as a mouse does, so a second tap within 500 ms and 32
points of the first gives `MouseButtonPressed` with `clicks = 2`. `mouse.position` keeps its last
value while no finger is down. `mouse.fingerOrNull` is the finger that drives the mouse, and it
still names that finger in the frames and fixed steps that see its release, until a real mouse
clicks, so code that reads `isJustReleased(MouseButton.LEFT)` can ask
`mouse.fingerOrNull?.isCancelled`. A game that reads
its fingers itself turns this off with
`AppConfig(mouseEmulation = MouseEmulation.NONE)`, or at run time:

<!-- snippet: fingers-alone -->
```kotlin
// This game reads its fingers itself, so a tap is not also a click.
input.mouseEmulation = MouseEmulation.NONE
addSystem(Phase.INPUT) { app ->
    app.events.forEach<FingerReleased> { event ->
        // A cancelled touch was taken away by the system, not lifted by the player.
        if (!event.isCancelled) println("Tap ended at (${event.x}, ${event.y}), ${event.finger}")
    }
}
```

To try a phone game on a desktop, run it with `-Pklyph.touch=1`, `KLYPH_TOUCH=1` in the
environment, or `AppConfig(touchSimulation = TouchSimulation.MOUSE)`. The mouse then acts as one
finger: the left button is the touch, a drag with it held moves the finger, and that finger drives
the mouse as on a phone, so the mouse does not follow the pointer while no button is held. Two
fingers at once need a touch screen.

```
./gradlew run -Pklyph.touch=1
```

## Gamepads

`input.gamepads` lists the connected pads in the order they were connected. It is a live view,
so a reference to it stays current as pads come and go. Buttons and axes follow SDL's standard
layout and are named by position, so `GamepadButton.SOUTH` is the bottom face button on every pad:
A on an Xbox pad, cross on a PlayStation pad.

| Read | Range |
|---|---|
| `pad.leftStick`, `pad.rightStick` | x from -1 (left) to 1 (right), y from -1 (up) to 1 (down), dead zone applied. |
| `pad.axis(GamepadAxis.LEFT_TRIGGER)`, `RIGHT_TRIGGER` | 0 released to 1 fully pressed. |
| `pad.axis(GamepadAxis.LEFT_X)` and the other stick axes | -1 to 1, raw, no dead zone. |
| `pad.isDown(GamepadButton.SOUTH)` and the other buttons | As for keys. |

<!-- snippet: gamepad -->
```kotlin
addSystem(Phase.FIXED_UPDATE) { app ->
    val pad = app.input.gamepads.firstOrNull() ?: return@addSystem
    val stick = pad.leftStick
    val transform = app.world.get(player, Transform)
    transform.x += stick.x * 300f * app.time.deltaSeconds
    transform.y += stick.y * 300f * app.time.deltaSeconds
    // Triggers read from 0, released, to 1, fully pressed.
    if (pad.axis(GamepadAxis.RIGHT_TRIGGER) > 0.5f) println("Boost")
    if (pad.rightStick.length > 0.5f) transform.rotation = pad.rightStick.angle
}
```

Sticks rarely rest at exactly zero, so `leftStick` and `rightStick` apply a radial dead zone,
`input.deadZone`, 0.15 by default. Below it a stick reads zero; past it the distance is rescaled
to grow from 0 at the edge of the dead zone to 1 at full tilt, so there is no jump.

A game that lets whichever pad is at hand play can ask the whole list. The `List<Gamepad>`
extensions `isDown`, `isJustPressed` and `isJustReleased` are `true` when any connected pad
matches, and `false` for an empty list:

<!-- snippet: gamepad-list -->
```kotlin
addSystem(Phase.INPUT) { app ->
    val pads = app.input.gamepads
    // True when any connected pad matches, so whichever pad is at hand can play.
    if (pads.isJustPressed(GamepadButton.START)) println("Pause")
    if (pads.isDown(GamepadButton.SOUTH)) println("Jump held")
}
```

A `Gamepad` object lives for one connection. When the pad is unplugged it leaves the list, its
`isConnected` turns `false` and it reads as released, but it stays safe to read. Plugged back in,
the pad gets a new `GamepadId` and a new object. `input.gamepadOrNull(id)` finds a connected pad
by id, and `GamepadConnected` and `GamepadDisconnected` events report the changes:

<!-- snippet: gamepad-events -->
```kotlin
input.deadZone = 0.2f
addSystem(Phase.INPUT) { app ->
    app.events.forEach<GamepadConnected> { event -> println("Connected ${event.name} as ${event.id}") }
    app.events.forEach<GamepadDisconnected> { event ->
        println("Pad ${event.id} left; it is ${app.input.gamepadOrNull(event.id)}")
    }
}
```

## Touch gamepad

A phone has no buttons, so a game made for a gamepad declares one for the screen. `addTouchGamepad`
on a scene's builder, or on the app for every scene without one, names the sticks and buttons the
game reads, and klyph places and draws them:

<!-- snippet: touch-gamepad -->
```kotlin
val play = buildScene("play") {
    addTouchGamepad {
        leftStick()
        button(GamepadButton.SOUTH, label = "JUMP")
        button(GamepadButton.START)
    }
    // Gamepad code as usual: it reads the touch gamepad and a controller alike.
    addSystem(Phase.FIXED_UPDATE) { app ->
        val pads = app.input.gamepads
        for (pad in pads) app.world.get(player, Transform).x += pad.leftStick.x * 300f * app.time.deltaSeconds
        if (pads.isJustPressed(GamepadButton.SOUTH)) println("Jump")
        if (pads.isJustPressed(GamepadButton.START)) println("Pause")
    }
}
scenes.push(play)
```

While it is shown, the touch gamepad is first in `input.gamepads`, named `klyph touch gamepad`, and
reads like a controller: `leftStick` and `rightStick` with the dead zone, the buttons with their
edges, counted in fixed steps in FIXED_UPDATE, and `GamepadConnected` when it appears. Code that
reads any gamepad needs no change, and code that reads `gamepads.firstOrNull()` reads the touch
gamepad even with a controller connected, since it is shown only while touch is what the player
uses. Each time it is shown it is a new `Gamepad` with a new id, as a controller unplugged and
plugged in again is, so read `input.gamepads` each frame rather than keep a `Gamepad`.

| Control | Where it goes |
|---|---|
| `leftStick()` | Rests at the bottom left; jumps under a thumb anywhere in the left half. |
| `rightStick()` | Rests left of the face buttons, or above them on a narrow screen; jumps under a thumb anywhere in the right half outside the buttons. |
| `SOUTH`, `EAST`, `WEST`, `NORTH` | The bottom right, in a controller's diamond. |
| `START` | A small pause button at the top right. |
| `BACK` | A small button at the top left. |
| `LEFT_SHOULDER`, `RIGHT_SHOULDER` | Above the left stick and above the face buttons. |

A stick follows its thumb up to 48 points away, full tilt, and goes home when the thumb lifts; a
thumb that lands near an edge gets the stick's ring moved in until all of it is on screen. A button
goes down when a finger touches it and up when the finger lifts or slides off it; a finger that
slides onto a button does not press it. Each button press gives a light haptic tap on a phone, and a
stick gives none; see [Haptics](#haptics) for the switch. A button's touch target is a little larger
than the drawn circle and never under 44 points across. A label is drawn in the button in the
built-in font; without one a button is a plain circle, and START shows a pause sign. The other
buttons, such as the d-pad, have no place and are rejected.

Everything sits inside the window's safe area and is sized in points, a stick 128 points across and
a face button 60, so a thumb finds it at the same size whatever the design size; on a small screen
the whole pad shrinks to fit, down to half size. It is drawn over the game and under the debug
overlay, and laid out again when the phone turns, which releases whatever was held.

Keep a phone HUD out of the corners the pad uses. At full size, measured from the safe area's
edges and with the touch targets included:

| Corner | Keep clear | Holds |
|---|---|---|
| Top right | 74 by 74 points | `START` |
| Top left | 74 by 74 points | `BACK` |
| Bottom left | 152 by 152 points, 152 by 240 with `LEFT_SHOULDER` | The left stick at rest |
| Bottom right | 192 by 192 points, 192 by 272 with `RIGHT_SHOULDER` | The face buttons |
| Bottom right, with a right stick | 332 wide by 192 tall, or 192 wide by 332 tall on a narrow screen | The face buttons and the right stick at rest |

A held stick's ring follows the thumb anywhere in its half. Rooftop Roller keeps its hearts, rings
and level name along the top edge between the corners and its score at the bottom in the middle,
the same on every device.

The pad is shown while `input.lastUsedDevice` is `TOUCH`, as from the start on an iPhone or iPad. A
key press, or a press or stick push on a controller, hides it and takes it out of the list; a
controller that only connects changes nothing. The next touch brings the pad back, and that touch
is the game's, since the player could not see the pad. A desktop shows it only after a touch on a
touch screen, or under touch simulation. When another scene comes on top, its pad, or the app's, takes the place of
the old one, and whatever the old one held is released. The fingers on the pad's controls stay in
`input.fingers` and send their finger events, but never drive the mouse, so a game that aims with
the mouse is not pulled along by a thumb on a stick; a finger that lands outside every control
reaches the game as before. A game that reads `input.fingers` itself skips those with
`isOnTouchGamepad`, set for the whole touch of a finger that landed on a control, so that a press
of the pause button does nothing else. Try it on a desktop with `-Pklyph.touch=1`, where the
mouse is one finger.

## Combining devices

`input.lastUsedDevice` tells which kind of device the player used last: `InputDevice.KEYBOARD_MOUSE`,
`GAMEPAD` or `TOUCH`. It changes on a key press, a click or scroll of a real mouse, a gamepad
button or a stick pushed past the dead zone, and a finger touching the screen, but not when the
mouse only moves. A click of the mouse a finger drives counts as touch. It starts as `TOUCH` on
an iPhone or iPad. Show the prompt that fits:

<!-- snippet: prompt -->
```kotlin
addSystem(Phase.RENDER) { app ->
    val prompt = when (app.input.lastUsedDevice) {
        InputDevice.TOUCH -> "Tap to start"
        InputDevice.GAMEPAD -> "Press A to start"
        InputDevice.KEYBOARD_MOUSE -> "Press Space to start"
    }
    app.canvas.drawText(app.assets.defaultFont, prompt, x = 20f, y = 20f, scale = 2f)
}
```

The template adds the keyboard and the stick together and clamps the result to length 1, so two
keys at once, or a key and the stick, are no faster than one. See the movement system in
[Getting started](getting-started.md). The shooter in `games/shooter` goes further: it aims with
the mouse until the right stick moves, and back once the mouse moves.

## Haptics

`app.haptics.play(strength)` plays one short tap the player feels, with `strength` from 0 to 1,
0.5 when left out. The player feels it in what they are holding, which `input.lastUsedDevice`
names:

| Last used | The tap |
|---|---|
| `InputDevice.TOUCH` | The phone's own motor. Only an iPhone has one; an iPad or a desktop does nothing. |
| `InputDevice.GAMEPAD` | A rumble of 100 milliseconds on the gamepads, on a desktop and on an iPhone alike. Every connected pad with rumble motors rumbles together. |
| `InputDevice.KEYBOARD_MOUSE` | Nothing. |

So a controller player does not buzz the phone on its stand, and the same code runs on every
system. The engine opens the gamepads as the first frame takes in its events, so a tap in `setup`
or a STARTUP system rumbles none. Tap on a moment, such as a press or a hit, not on every frame a
state lasts:

<!-- snippet: haptics -->
```kotlin
addSystem(Phase.UPDATE) { app ->
    // A light tap for every finger that lands, a firm one for a jump on the pad.
    app.events.forEach<FingerPressed> { app.haptics.play(0.2f) }
    if (app.input.gamepads.isJustPressed(GamepadButton.SOUTH)) app.haptics.play(0.8f)
}
```

The [touch gamepad](#touch-gamepad) already gives a light tap on each button press, so a game adds
none for those.

Some players turn haptics off, so put `app.haptics.isEnabled` in your settings screen; it silences
the touch gamepad's taps too.
`AppConfig(haptics = HapticsStart.DISABLED)` starts with it off, as a game's autopilot or test run
does, and `KLYPH_HAPTICS=0` (`-Pklyph.haptics=0`) turns it off for one run.

## See also

- [Input](../klyph/klyph.input/-input/index.html),
  [Keyboard](../klyph/klyph.input/-keyboard/index.html) and
  [Keyboard.axis](../klyph/klyph.input/axis.html)
- [Mouse](../klyph/klyph.input/-mouse/index.html) and
  [Camera.screenToWorld](../klyph/klyph.render/screen-to-world.html)
- [Finger](../klyph/klyph.input/-finger/index.html),
  [MouseEmulation](../klyph/klyph.input/-mouse-emulation/index.html) and
  [InputDevice](../klyph/klyph.input/-input-device/index.html)
- [Gamepad](../klyph/klyph.input/-gamepad/index.html) and the
  [list queries](../klyph/klyph.input/is-just-pressed.html)
- [TouchGamepadBuilder](../klyph/klyph.input/-touch-gamepad-builder/index.html),
  [App.addTouchGamepad](../klyph/klyph.app/add-touch-gamepad.html) and
  [SceneBuilder.addTouchGamepad](../klyph/klyph.scene/-scene-builder/add-touch-gamepad.html)
- [Scancode](../klyph-platform/klyph.platform/-scancode/index.html),
  [KeyCode](../klyph-platform/klyph.platform/-key-code/index.html) and
  [GamepadButton](../klyph-platform/klyph.platform/-gamepad-button/index.html)
- [Input events](../klyph/klyph.event/index.html)
- [Haptics](../klyph/klyph.app/-haptics/index.html) and
  [HapticsStart](../klyph/klyph.app/-haptics-start/index.html)
- Next: [Audio](audio.md)
