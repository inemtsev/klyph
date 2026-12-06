# 🌍 The world and one step

⚡ **One `PhysicsWorld` owns everything that moves. You call `step(dt)` once per tick. That's the whole API for time.**

<img src="img/fountain.gif" alt="a fountain of particles: hundreds added and removed every second" width="100%">

## 🧠 How it works

- 👉 the world keeps every particle in **plain arrays**: x, y, where it was, mass, radius, flags. a particle is just a **`Particle`** handle, an `Int` underneath
- 👉 `step(dt)` cuts the tick into **substeps**. each one moves everything, then fixes the rules and the collisions
- 👉 no objects get made during a step. **zero allocations**, so no garbage collector hiccups 🗑️🚫

<details>
<summary>🤓 the details</summary>

```kotlin
val world = PhysicsWorld(PhysicsConfig(gravity = Vec2(0f, 1500f), substeps = 4))

val p = world.particles.add(x = 100f, y = 50f, mass = 1f, radius = 2f)   // 👈 p is a Particle
world.setVelocity(p, vx = 300f, vy = -600f)

world.step(1.seconds / 60)                                               // ⏱️ once per tick
println(world.particles.xOf(p))
world.particles.remove(p)                                                // 👋 p may come back as a new particle
```

**One step:**

```
step(dt):
  repeat substeps (h = dt / substeps):
    🏃 integrate: every particle repeats its last move, plus gravity
    🧮 repeat iterations: solve the constraints, then push everything out of world.solids 🧱
```

**Slots get reused** ♻️. Remove particle 7 and the next `add` puts the new one in slot 7 again, so
the arrays stop growing once things balance out. The fountain adds 360 particles a second, forever,
and its store stops growing after a second and a half.

**Handles don't** 🔖. A handle is a `Long`: the slot, the slot's generation and the world's number.
Removing a thing moves its slot to the next generation, so the next thing in slot 7 gets a handle of
its own and the old one fails `isAlive`; every store call checks the handle first, one array read
and a compare, and throws for a dead handle or one from another world.

**Growing by doubling** 📈: when the arrays are full, `add` makes them twice as big. That's the
only place memory is allocated, and it never happens inside `step`.

**Same in, same out** 🎯: two worlds fed the same calls in the same order end up with the same bits.
The tests check it.

**Zero allocations, checked** ✅: a test steps a busy world 300 times and asks Kotlin/Native's
garbage collector how many objects it freed and kept. A step that allocated even one object would
show a few hundred.

</details>

## 🎛️ The knobs

All in `PhysicsConfig`:

| knob | default | turn it up 🔼 | turn it down 🔽 |
|---|---|---|---|
| `gravity` | `Vec2(0, 1500)` | heavier world. y grows down, so down is positive | the moon 🌙 |
| `substeps` | `4` | stiffer, steadier, costs more | cheaper, softer, fast things tunnel |
| `iterations` | `6` | stiff rules get closer to rigid | cheaper, things sag |
| `damping` | `0.24` per second | things slow down sooner, like air is thicker | `0` keeps all the speed forever |
| `maxStep` | `4` units | faster things allowed, but they can tunnel 👻 | a speed limit |

## 💥 Gotchas

- 💥 **A removed handle comes back.** Keep a particle's handle only while it's alive. After
  `remove`, the same number may be a brand-new particle.
- 💥 **Damping is per second now.** In the old soft body it was per substep, so adding substeps
  made things more damped (see [🏃 Verlet](verlet.md)). In the world it's `exp(-damping · h)` per
  substep, the same per second however you step it.
- 💥 **`maxStep` is still per substep**, on purpose: it protects against tunnelling through walls,
  and walls don't get thicker when you add substeps.
- 💥 **Velocity is measured over the last substep.** `velocityXOf(p)` divides by the last `dt / substeps`.
  Change `dt` between steps and it's measured against the old one.

## 🧪 Try it

`./gradlew :games:physics:run`, press `2` for **Fountain**. The HUD's `particles` count goes up, then holds:
every particle that falls out of sight hands its handle to a new one. ♻️
