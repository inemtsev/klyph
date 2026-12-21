<!-- Snippets: samples/src/nativeTest/kotlin/samples/guide/TextCanvasAndOverlay.kt -->
# Text, canvas and overlay

Text in klyph is a bitmap font drawn as one quad per glyph, sorted with the sprites. It reaches
the screen two ways: a `Text` component on an entity, which lives in the world and moves with the
camera, or `app.canvas`, which draws quads, rectangles and text for one frame without entities.
The canvas is also where the debug overlay draws.

The snippets on this page are code for the setup block of `runApp`.

## The built-in font

`assets.defaultFont` is an 8 by 8 pixel font of the printable ASCII characters, built into the
engine, so a game can show text before it has any font file. It is sampled with nearest filtering,
so draw it at whole scales: 2, 3 or 4.

<!-- snippet: built-in -->
```kotlin
addSystem(Phase.RENDER) { app ->
    app.canvas.drawText(app.assets.defaultFont, "Hello, klyph", x = 16f, y = 16f, scale = 3f)
}
```

## BMFont fonts

Other fonts come from BMFont text files, which tools such as AngelCode's BMFont, Hiero and
msdf-bmfont export. A `.fnt` file names one or more page images that sit next to it; the loader
reads them too. Only the text format of BMFont is read; export that rather than the binary one.

<!-- snippet: bmfont -->
```kotlin
// A BMFont text file; its page images sit next to it and load with it.
val title = assets.font("fonts/title.fnt")
// A pixel font drawn at whole scales stays crisp with nearest sampling.
val pixel = assets.font("fonts/pixel.fnt", SamplerFilter.NEAREST)
println("Line heights: ${title.lineHeight} and ${pixel.lineHeight}")
```

`assets.font` throws `FileException` for a missing file and `FontException` for a malformed one;
`fontOrNull` returns `null` for either. Kerning pairs in the file apply. A character the font has
no glyph for is drawn as its `?` glyph if it has one, and skipped otherwise. Line breaks are `\n`.

## Text in the world

A `Text` component draws text at its entity's transform, in world units through the camera. The
entity's position is the text's anchor: with `TextAlign.LEFT` it is the top-left corner of the
block, with `CENTER` each line is centered on it, with `RIGHT` each line ends at it. The entity's
rotation turns the block and its scale multiplies `scale`.

<!-- snippet: text-component -->
```kotlin
commands.spawn {
    add(Transform, Transform(x = 300f, y = 200f))
    add(
        Text,
        Text(
            assets.defaultFont,
            "Shop\nopen",
            color = Color(1f, 0.9f, 0.5f),
            scale = 2f,
            align = TextAlign.CENTER,
            layer = 5,
            shadow = TextShadow(offsetX = 2f, offsetY = 2f),
        ),
    )
}
```

`text` is a `CharSequence` read every frame, so it may be a `StringBuilder` you refill in place.
A score that changes every frame then allocates no new `String`. `layer` is shared with sprites,
so text can sit in front of or behind them.

## Shadows

A `TextShadow` draws a copy of every glyph under the text, moved by `offsetX` and `offsetY` and
tinted by `color`, black at 70% alpha by default. It keeps text readable on a busy background.
Pass it as `Text(shadow = ...)` or `drawText(shadow = ...)`. The shadow's alpha follows the text's,
so a fading text takes its shadow with it. Each shadowed glyph costs a second quad.

## The canvas

`app.canvas` queues sprites, rectangles and text for the current frame only. Call it from RENDER
systems; anywhere else it throws `IllegalStateException`. The engine draws what was queued with the
world's sprites at the end of RENDER and empties it. It suits a HUD, menus, debug shapes and
anything else that changes every frame.

Every call draws in `DrawSpace.SCREEN` by default: points from the window's top-left corner, y
down, unaffected by the camera. With a design size these are design units instead; see
[A design size](#a-design-size). A frame draws all `DrawSpace.BACKGROUND` quads first, then all
world-space ones, then all screen-space ones, so a HUD always covers the world and a sky always lies
under it. `BACKGROUND` uses the same points as `SCREEN`. Within a space, quads sort by layer, lowest
first.

<!-- snippet: hud -->
```kotlin
val font = assets.defaultFont
val shadow = TextShadow()
// Refilled every frame, so the changing score allocates no new String.
val line = StringBuilder()
var score = 0
addSystem(Phase.UPDATE) { app -> if (app.input.keyboard.isJustPressed(Scancode.SPACE)) score += 10 }
addSystem(Phase.RENDER) { app ->
    line.clear()
    line.append("Score ").append(score)
    app.canvas.drawRect(x = 8f, y = 8f, width = 220f, height = 40f, color = Color.BLACK.withAlpha(0.5f))
    app.canvas.drawText(font, line, x = 20f, y = 16f, scale = 3f, layer = 1, shadow = shadow)
}
```

The calls anchor differently, each like the thing it resembles:

| Call | (x, y) is |
|---|---|
| `drawSprite(region, x, y, ...)` | The quad's origin, its center by default, like an entity's `Sprite`. `originX` and `originY` move it, as fractions of the size. |
| `drawTiled(region, x, y, width, height, ...)` | The quad's origin, as for `drawSprite`. It repeats the texture instead of stretching it; see [Scrolling worlds](scrolling.md). |
| `drawRect(x, y, width, height, color, ...)` | The top-left corner, like a `Rect`. |
| `drawText(font, text, x, y, ...)` | The top of the first line, aligned on x by `align`, like a `Text` component. |

`font.measure(text, scale)` returns the size of a block of text, the widest line by the height of
all lines, for centering or for a panel behind it:

<!-- snippet: measure -->
```kotlin
addSystem(Phase.RENDER) { app ->
    val font = app.assets.defaultFont
    val size = font.measure("GAME OVER", scale = 6f)
    val x = (app.window.width - size.x) / 2f
    val y = (app.window.height - size.y) / 2f
    app.canvas.drawRect(x = x - 16f, y = y - 16f, width = size.x + 32f, height = size.y + 32f, color = Color(0.1f, 0f, 0f, 0.8f))
    app.canvas.drawText(font, "GAME OVER", x = x, y = y, scale = 6f, layer = 1)
}
```

<!-- snippet: draw-sprite -->
```kotlin
val heart = assets.disc(20)
addSystem(Phase.RENDER) { app ->
    for (i in 0 until 3) {
        // Centered on (x, y) like an entity's sprite.
        app.canvas.drawSprite(heart, x = app.window.width - 24f - 28f * i, y = 24f, color = Color(1f, 0.2f, 0.3f))
    }
}
```

Many parameters share the type `Float`, so pass them by name. Rectangles and the built-in font
are drawn from the same texture, so a panel and its text in one layer share a draw call.

## A sky under the world

`DrawSpace.BACKGROUND` is the space for a sky: one canvas call a frame and no entity, drawn under
everything the world draws. The camera has no effect on it, so the sky stays put as the world
scrolls past. Entity sprites are never in this space.

<!-- snippet: background -->
```kotlin
val sky = Color(red = 0.35f, green = 0.6f, blue = 0.9f)
addSystem(Phase.RENDER) { app ->
    // The whole window, from its top-left corner, under everything the world draws.
    app.canvas.drawRect(
        x = 0f,
        y = 0f,
        width = app.window.width.toFloat(),
        height = app.window.height.toFloat(),
        color = sky,
        space = DrawSpace.BACKGROUND,
    )
}
```

The call runs every frame and reads the window's size, so the sky follows a resize. With a design
size, cover `app.window.visibleArea` instead, which is in design units. Scenery that
moves with the camera, only slower than the world, is a sprite with a `ParallaxLayer`; see
[Scrolling worlds](scrolling.md).

## A design size

By default a screen unit is a point of the window, so a bigger window shows more of the world and a
HUD keeps its size in points. A game drawn for one screen size gives `AppConfig` a design size
instead. The engine then scales the drawing to fit the window's safe area at full resolution: screen units become
design units, the camera at zoom 1 shows the design size, and the mouse and fingers report design
units too. (0, 0) is the top-left corner of the design rectangle.

<!-- snippet: design-size -->
```kotlin
// A game drawn for 640 by 360 design units, scaled to fit the window.
val config = AppConfig(title = "My game", designSize = DesignSize(640, 360, ScaleMode.EXPAND))
runApp(config) {
    addSystem(Phase.RENDER) { app ->
        // The sky covers all the player sees, which in EXPAND reaches past the design rectangle.
        val sky = app.window.visibleArea
        val night = Color(0.1f, 0.1f, 0.2f)
        app.canvas.drawRect(
            x = sky.x, y = sky.y, width = sky.width, height = sky.height,
            color = night, space = DrawSpace.BACKGROUND,
        )
        // The camera starts on the design rectangle's center, so world (320, 180) is its middle.
        app.canvas.drawSprite(app.assets.disc(40), x = 320f, y = 180f, space = DrawSpace.WORLD)
    }
}
```

The `ScaleMode` decides what happens when the window's shape differs from the design size:

| Mode | The window shows | Pick it for |
|---|---|---|
| `EXPAND`, the default | The whole design rectangle, scaled to fit, and more of the world along the axis on which the window is relatively longer than the design. No bars. | Most games. Keep what matters inside the design rectangle and let the edges show extra scenery. |
| `FIT` | The design rectangle, scaled to fit, with black bars on the other sides. | A game whose screen must look the same everywhere, such as a puzzle board. |
| `INTEGER` | The design rectangle at the largest whole number of physical pixels per unit that fits, with black bars. Below one pixel per unit it scales down as `FIT` does. | Pixel art that must stay crisp. |
| `STRETCH` | The design rectangle stretched to fill the window's safe area, each axis on its own, with the world past it. Circles become ovals. | Rarely: when bars and extra space are both unwanted. |

Nothing is drawn in the bars. The window's `width` and `height` stay in points whatever the mode,
and the debug overlay keeps its size in points.

`designSize.visibleAreaOf(width, height)` returns the visible area for a whole window of that
many pixels, without opening one, so a test can check a layout for every window shape the game
should support. It assumes nothing covers the window, as on a desktop; a phone's insets move the
design rectangle, which it does not show.

## Placing a HUD

A phone's screen is not a clean rectangle. The camera housing, the rounded corners and the home
indicator cover parts of it, and which parts depends on how the phone is held. `app.window.safeArea`
is the `Rect` that nothing covers, in the same units as `DrawSpace.SCREEN`. On a desktop it is the
whole window. Where the HUD goes depends on whether the game has a design size.

Without a design size, `SCREEN` starts at the window's corner, so add the safe area's `x` and `y` to
whatever the player must read or touch, and measure from its right and bottom edges for the other
corners:

<!-- snippet: safe-area -->
```kotlin
val font = assets.defaultFont
val button = Color.WHITE.withAlpha(0.3f)
addSystem(Phase.RENDER) { app ->
    // The part of the window that no camera housing, rounded corner or home indicator covers.
    val safe = app.window.safeArea
    // The score keeps to the safe area's top-left corner, a pause button to its top-right one.
    app.canvas.drawText(font, "Score 120", x = safe.x + 12f, y = safe.y + 12f, scale = 3f)
    app.canvas.drawRect(x = safe.x + safe.width - 56f, y = safe.y + 12f, width = 44f, height = 44f, color = button)
}
```

With a design size, the engine fits the design rectangle inside the safe area, so a HUD placed
inside the design rectangle, from (0, 0) to the design size, is clear of every cover in every mode
and needs no safe area code. `safeArea` is then in design units and cut to the visible area, so
it is always a place the game can draw. In `EXPAND` it reaches past the design rectangle wherever
the window leaves room. In `FIT` and `INTEGER` it is the design rectangle, since nothing shows in
the bars, and in `STRETCH` too, since the design rectangle is stretched over the safe area exactly.

What should cover the whole screen, such as a pause dimmer or art along the edges, uses
`app.window.visibleArea`: all the player sees, in screen units. Without a design size it is the
window; with one it is the design rectangle in `FIT` and `INTEGER`, and in `STRETCH` too where
nothing covers the window, as on a desktop. It is larger in `EXPAND`, and in `STRETCH` on a phone,
whose covered strips lie outside the stretched design rectangle, with a negative `x` or `y` where
it reaches past the design rectangle's left or top. It
runs under the camera housing and the rounded corners, so keep text out of it. For a 640 by 360
design, the HUD and a dimmer look like this:

<!-- snippet: visible-area -->
```kotlin
val font = assets.defaultFont
addSystem(Phase.RENDER) { app ->
    // The HUD sits inside the 640 by 360 design rectangle, which every mode keeps on screen.
    app.canvas.drawText(font, "Score 120", x = 8f, y = 8f, scale = 2f)
    app.canvas.drawText(font, "Lives 3", x = 640f - 8f, y = 8f, scale = 2f, align = TextAlign.RIGHT)
    // A pause dimmer covers the whole visible area, out to the window's edges.
    val area = app.window.visibleArea
    val dim = Color(0f, 0f, 0f, 0.5f)
    app.canvas.drawRect(x = area.x, y = area.y, width = area.width, height = area.height, color = dim)
}
```

Reading these in the RENDER system keeps the HUD in place as the phone turns or the window changes
size. A game that lays out its HUD once can wait for `WindowSafeAreaChanged` instead, which carries
the new rectangle, in design units with a design size. Keep the world and the background across the
whole window, so the covered strips show the game rather than an empty band. Which way the phone
may be held is set in the Gradle build with `ios { orientation = landscape }`; see the plugin's
[README](https://github.com/inemtsev/klyph/blob/main/klyph-gradle-plugin/README.md#ios-apps).

## Drawing in the world

Pass `space = DrawSpace.WORLD` to draw through the camera instead, in world units, for debug
drawing such as outlines of every collider:

<!-- snippet: world-space -->
```kotlin
val outline = Color(0f, 1f, 0f, 0.35f)
addSystem(Phase.RENDER) { app ->
    app.world.forEach(Transform, Collider) { _, transform, collider ->
        val box = collider.shape as? Shape.Box ?: return@forEach
        // drawRect takes the top-left corner; a box collider is centered on its entity.
        app.canvas.drawRect(
            x = transform.x + collider.offsetX - box.width / 2f,
            y = transform.y + collider.offsetY - box.height / 2f,
            width = box.width,
            height = box.height,
            color = outline,
            layer = 100,
            space = DrawSpace.WORLD,
        )
    }
}
```

## The debug overlay

F3 shows and hides the debug overlay in the top-left corner of the safe area: the frame rate, the frame
time and the time of each phase and engine step, the counts of entities, sprites, draw calls,
audio voices and fixed steps, and a graph of the last 60 frame times with a line at
the fixed step. On a narrow screen, such as a phone held upright, the counts go under the times. Every number describes the previous frame. It draws on the canvas in screen space
at the highest layer with the built-in font, so it covers the game's own drawing, and drawing it
allocates nothing once its buffers have grown.

`AppConfig.overlayKey` picks another key, or `null` for none. `AppConfig.overlay =
OverlayStart.VISIBLE` shows it from the first frame, as does `KLYPH_OVERLAY=1`, which is how a
run on a phone, with no keyboard, shows it (`-Pklyph.overlay=1`), and `app.overlay.isVisible`
switches it from code:

<!-- snippet: overlay -->
```kotlin
val config = AppConfig(title = "My game", overlayKey = Scancode.F1, overlay = OverlayStart.VISIBLE)
runApp(config) {
    addSystem(Phase.UPDATE) { app ->
        // The same numbers the overlay shows, for the previous frame.
        if (app.stats.total.inWholeMilliseconds > 20) println("Slow frame: ${app.stats.durationOf(Phase.UPDATE)} in UPDATE")
        if (app.input.keyboard.isJustPressed(Scancode.F2)) app.overlay.isVisible = !app.overlay.isVisible
    }
}
```

The numbers come from `app.stats`, a `FrameStats` that systems can read too: `total`,
`durationOf(phase)`, `transformPropagation`, `collisionDetection`, `particleAdvance`,
`spriteExtraction`, `gpuWait`, `spriteCount`, `drawCallCount` and the other counts.
[Performance](performance.md) explains what they measure.

## See also

- [Text](../klyph/klyph.text/-text/index.html),
  [TextAlign](../klyph/klyph.text/-text-align/index.html) and
  [TextShadow](../klyph/klyph.text/-text-shadow/index.html)
- [Font](../klyph/klyph.text/-font/index.html) and
  [measure](../klyph/klyph.text/measure.html)
- [Canvas](../klyph/klyph.render/-canvas/index.html) and
  [DrawSpace](../klyph/klyph.render/-draw-space/index.html)
- [DesignSize](../klyph/klyph.render/-design-size/index.html),
  [ScaleMode](../klyph/klyph.render/-scale-mode/index.html),
  [visibleAreaOf](../klyph/klyph.render/visible-area-of.html) and
  [visibleArea](../klyph/klyph.app/visible-area.html)
- [DebugOverlay](../klyph/klyph.app/-debug-overlay/index.html) and
  [FrameStats](../klyph/klyph.app/-frame-stats/index.html)
- [Window.safeArea](../klyph/klyph.app/safe-area.html) and
  [WindowSafeAreaChanged](../klyph/klyph.event/-window-safe-area-changed/index.html)
- Next: [Shipping](shipping.md)
