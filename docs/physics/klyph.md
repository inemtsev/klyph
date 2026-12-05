# 🔌 Using it in a klyph game

⚡ **One line runs the physics in your app. One component makes a sprite follow a body.**

<img src="img/add-physics.gif" alt="crates drawn as klyph sprites fall, slide down a plank and pile up on the floor" width="100%">

## 🧠 How it works

- 👉 `addPhysics(world)` steps the world in klyph's **fixed step**, 60 times a second however fast the screen draws ⏱️
- 👉 in a scene's builder, `addPhysics { PhysicsWorld() }` gives the scene **its own world**: new each time it enters, frozen under a pause menu 🎬
- 👉 an entity with a `PhysicsBody` and a `Transform` is **moved to its body** after every step: place and angle 📍
- 👉 add klyph's `Interpolated` and it's drawn **between the last two steps**, so it glides at 144 Hz too 🧈

<details>
<summary>🤓 the details</summary>

```kotlin
fun main() = runApp(AppConfig(title = "crates", fixedRate = 60)) {
    val physics = addPhysics(PhysicsWorld().apply { solids = level })   // level: your SolidGrid

    val box = physics.world.rigidBody(Shape.box(16f, 16f), 100f, 40f)
    val crate = world.create()
    world.add(crate, Transform, Transform())
    world.add(crate, Sprite, Sprite(assets.whitePixel, width = 16f, height = 16f))
    world.add(crate, PhysicsBody, PhysicsBody.of(box))
    world.add(crate, Interpolated, Interpolated)
}
```

**Already have a collider?** 📦 `world.rigidBody(collider, transform)` builds the body from it, so
the crate's size is written once. It takes the collider's layers but not its mask: two bodies touch
only when both masks match, so the body's mask stays `ALL` unless you pass `mask`.

```kotlin
val collider = Collider(klyph.collision.Shape.Box(16f, 16f), layers = CRATE, mask = BULLET)
val transform = Transform(100f, 40f)
val box = physics.world.rigidBody(collider, transform)
world.add(crate, Transform, transform)
world.add(crate, Collider, collider)
world.add(crate, PhysicsBody, PhysicsBody.of(box))
```

**Three kinds of body** 🧩:

| link | the entity goes to | and turns |
|---|---|---|
| `PhysicsBody.of(box)`, a `RigidBody` | its shapes' origin, the point you gave `rigidBody` | with the body |
| `PhysicsBody.of(blob)`, a `SoftBody` | the middle of its ring | as its first ring point goes round the middle |
| `PhysicsBody.of(p)`, a `Particle` | the particle | not at all |

**Where it fits in a step** 🔁: klyph runs a phase's systems in the order they were added. So in
`FIXED_UPDATE`:

```kotlin
addSystem(Phase.FIXED_UPDATE) { app -> /* push the player, start motors, spawn */ }
val physics = addPhysics(world)                            // steps, then moves the linked entities
addSystem(Phase.FIXED_UPDATE) { app -> /* read contacts and sensors: app.physics.world.events */ }
```

**Finding it again** 🔎: any system can say `app.physics.world`. It's the world of the topmost scene
that has one, or else the app's.

**From a body back to its entity** 🔙: `app.physics.entityOrNull(body)` returns the entity a step last
moved to that body. Each step fills a table by slot as it moves the entities, so the lookup is one
array read and allocates nothing. A contact's `touch.a.toRigidBody()` becomes the crate it hit, with
no `HashMap<RigidBody, Crate>` to keep. It's `null` for a removed body, a destroyed entity, another
world's body, and a link added since the last step.

**A world per scene** 🎬: the same three lines go in a scene's builder, with `addPhysics { PhysicsWorld() }`
in the middle. The step is one of the scene's systems, so a pushed pause menu freezes it and a pop
goes on from the same step, with no `isPaused` to toggle. The world is made before any `onEnter`
runs, so the level is built in the new world wherever `onEnter` sits in the builder. Its bodies are
linked with the same `PhysicsBody.of(body)`: a handle carries the number of its world, so each world
moves only the entities linked to its own bodies, and the app's world and a scene's can run side by
side.

**The sandbox runs on it** 🎮: each scene's `beforeStep` is the system before, `afterStep` the one
after. Pause and slow motion set `physics.isPaused`. When it records a GIF, it pauses `Physics` and
steps the scene once a frame, so every recording comes out the same.

</details>

## 🎛️ The knobs

| knob | default | what it does |
|---|---|---|
| `physics.world` | the one you gave | the world that's stepped. Swap it to change levels 🗺️ |
| `physics.isPaused` | `false` | stops the steps, and the entities with them ⏸️ |
| `physics.step(app.world, dt)` | | one step by hand, paused or not, then the entities follow 🐢 |
| `AppConfig.fixedRate` | `60` | steps a second. The physics takes klyph's fixed step as its `dt` |

## 💥 Gotchas

- 💥 **The order you add systems in matters.** A system added after `addPhysics` that pushes a body
  pushes it for the next step, a step late.
- 💥 **Swapping the world doesn't relink entities.** A handle knows its world, so an entity linked to
  a box of the old world stays where it was, even when the new world has a box in the same slot.
  Link it to a body of the new world, or destroy it.
- 💥 **A removed body leaves its entity where it was.** Destroy the entity too.
- 💥 **The link only goes one way.** Moving the `Transform` doesn't move the body: move the body, and
  the entity follows.
- 💥 **One `addPhysics` per app, and one per scene.** A second one fails.
- 💥 **The entity follows the shapes' origin, not the centre of mass.** That is the point you gave
  `rigidBody`. For one box around its middle the two are the same. For a hammer of two boxes, the
  centre of mass is nearer the head, and `rigidBodies.xOf` and `yOf` give that one. Draw the sprite
  around the origin.
- 💥 **A collider does not turn with its body.** `app.collisions` keeps a box upright and its offset
  where it was, so for hits on a body that spins, ask the physics world: `queryBox` or
  `raycast`. The collider's scale is read once, when you build the body, and a later change to the
  `Transform`'s scale leaves the body as it was.

## 🧪 Try it

`SANDBOX_EXAMPLE=1 ./gradlew :games:physics:run` runs the example: 36 crates as klyph sprites, a
plank, and nothing drawn by the physics but the room and the plank. The code is
[`Example.kt`](../../games/physics/src/nativeMain/kotlin/klyph/physics/demo/Example.kt).
