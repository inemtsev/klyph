package klyph.input

import kotlin.math.sqrt

/**
 * Where the controls of a [TouchGamepadSpec] go inside an area of the window, in window points, the
 * unit that is the same physical size whatever the game's design size: the sticks' home spots and
 * sizes, every button's center, radius and the radius in which a touch presses it, and the line
 * between the two sticks' halves.
 *
 * [place] lays the controls out at full size, [MARGIN] points in from the area's edges, and shrinks
 * them all together, down to [MIN_SCALE], when they would not fit or would overlap, as on a small
 * phone held upright. With a right stick and face buttons, the stick's home goes left of the
 * diamond when the area is wide enough and above it otherwise. A button's hit circle shrinks with
 * it but never below [MIN_HIT_RADIUS], a 44 point target. When the controls do not fit even at
 * [MIN_SCALE] they are placed at that scale anyway, the right stick's home above the diamond in an
 * area taller than wide and beside it otherwise, and may overlap: where two hit circles overlap a
 * touch goes to the button whose center is nearer ([buttonAt]), and a touch on a button goes to
 * the button before any stick. Placing allocates only when the declaration has more buttons than
 * the last; reading allocates nothing.
 */
internal class TouchGamepadLayout {
    /** `false` until [place] gets an area with room in it; nothing is shown or pressed while it is. */
    var hasArea: Boolean = false
        private set

    /** The factor every size was multiplied by to fit, from [MIN_SCALE] to 1. */
    var scale: Float = 1f
        private set

    /** The area's left edge in window points. */
    var left: Float = 0f
        private set

    /** The area's top edge in window points. */
    var top: Float = 0f
        private set

    /** The area's right edge in window points. */
    var right: Float = 0f
        private set

    /** The area's bottom edge in window points. */
    var bottom: Float = 0f
        private set

    /** The x in window points from which a touch is in the right stick's half. */
    val splitX: Float get() = (left + right) * 0.5f

    /** The left stick's place. */
    val leftStick: StickPlace = StickPlace()

    /** The right stick's place. */
    val rightStick: StickPlace = StickPlace()

    /** `true` when the right stick's home is above the face buttons, `false` when beside them or with none. */
    var isStacked: Boolean = false
        private set

    /** The scale of the last [placeAt], which [fits] measures the clearance with. */
    private var placingScale = 1f

    /** Center x of each button of the declaration, by its index there. */
    var buttonX: FloatArray = FloatArray(0)
        private set

    /** Center y of each button. */
    var buttonY: FloatArray = FloatArray(0)
        private set

    /** Drawn radius of each button. */
    var buttonRadius: FloatArray = FloatArray(0)
        private set

    /** Radius around each button's center in which a touch presses it, larger than the drawn one. */
    var buttonHitRadius: FloatArray = FloatArray(0)
        private set

    /**
     * Lays out [spec] inside the area from ([left], [top]) to ([right], [bottom]) in window points.
     * An area with no width or height leaves [hasArea] `false`.
     */
    fun place(spec: TouchGamepadSpec, left: Float, top: Float, right: Float, bottom: Float) {
        this.left = left
        this.top = top
        this.right = right
        this.bottom = bottom
        hasArea = right > left && bottom > top
        val count = spec.buttons.size
        if (buttonX.size < count) {
            buttonX = FloatArray(count)
            buttonY = FloatArray(count)
            buttonRadius = FloatArray(count)
            buttonHitRadius = FloatArray(count)
        }
        if (!hasArea) return
        val hasFace = spec.buttons.any { it.place.isFace }
        // Beside the diamond is tried first at each size, so a size is given up only when neither fits.
        val canStack = hasFace && spec.hasRightStick
        val arrangements = if (canStack) 2 else 1
        var s = 1f
        while (true) {
            for (arrangement in 0 until arrangements) {
                placeAt(spec, s, stacked = arrangement == 1)
                if (fits(spec)) {
                    scale = s
                    return
                }
            }
            if (s <= MIN_SCALE) break
            s = maxOf(MIN_SCALE, s - SCALE_STEP)
        }
        // Nothing fits even at the smallest size: keep that size and let the controls overlap, the
        // right stick above the diamond in an area taller than wide, where that overlaps less.
        placeAt(spec, MIN_SCALE, stacked = canStack && right - left < bottom - top)
        scale = MIN_SCALE
    }

    /** Places every control of [spec] at size [s], the right stick's home above the diamond when [stacked]. */
    private fun placeAt(spec: TouchGamepadSpec, s: Float, stacked: Boolean) {
        isStacked = stacked
        placingScale = s
        val margin = MARGIN * s
        val stickRadius = STICK_RADIUS * s
        val face = FACE_RADIUS * s
        val spread = FACE_SPREAD * s
        val gap = GAP * s
        leftStick.set(x = left + margin + stickRadius, y = bottom - margin - stickRadius, s = s)
        val diamondX = right - margin - spread - face
        val diamondY = bottom - margin - spread - face
        val homeY = bottom - margin - stickRadius
        when {
            spec.buttons.none { it.place.isFace } -> rightStick.set(x = right - margin - stickRadius, y = homeY, s = s)
            stacked -> rightStick.set(x = diamondX, y = diamondY - spread - face - gap - stickRadius, s = s)
            else -> rightStick.set(x = diamondX - spread - face - gap - stickRadius, y = homeY, s = s)
        }
        for (i in spec.buttons.indices) placeButton(spec, i, s)
    }

    /** Places button [i] of [spec] at size [s], once the sticks are placed. */
    private fun placeButton(spec: TouchGamepadSpec, i: Int, s: Float) {
        val place = spec.buttons[i].place
        val margin = MARGIN * s
        val spread = FACE_SPREAD * s
        val small = SMALL_RADIUS * s
        val diamondX = right - margin - spread - FACE_RADIUS * s
        val diamondY = bottom - margin - spread - FACE_RADIUS * s
        val isSmall = place == TouchPlace.TOP_RIGHT || place == TouchPlace.TOP_LEFT
        when (place) {
            TouchPlace.DIAMOND_BOTTOM -> setButton(i, diamondX, diamondY + spread)
            TouchPlace.DIAMOND_RIGHT -> setButton(i, diamondX + spread, diamondY)
            TouchPlace.DIAMOND_LEFT -> setButton(i, diamondX - spread, diamondY)
            TouchPlace.DIAMOND_TOP -> setButton(i, diamondX, diamondY - spread)
            TouchPlace.TOP_RIGHT -> setButton(i, right - margin - small, top + margin + small)
            TouchPlace.TOP_LEFT -> setButton(i, left + margin + small, top + margin + small)
            TouchPlace.ABOVE_LEFT_STICK, TouchPlace.ABOVE_DIAMOND -> placeShoulder(spec, i, s)
            TouchPlace.NONE -> error("Button ${spec.buttons[i]} has no place.")
        }
        val radius = when {
            isSmall -> small
            place.isFace -> FACE_RADIUS * s
            else -> SHOULDER_RADIUS * s
        }
        buttonRadius[i] = radius
        buttonHitRadius[i] = maxOf(radius + (if (isSmall) SMALL_HIT_SLACK else HIT_SLACK) * s, MIN_HIT_RADIUS)
    }

    /**
     * Places the shoulder button [i] of [spec] at size [s]: above its side's stick, or for the right
     * one above the diamond when the right stick is beside it, or in the bottom corner when neither is.
     */
    private fun placeShoulder(spec: TouchGamepadSpec, i: Int, s: Float) {
        val isLeft = spec.buttons[i].place == TouchPlace.ABOVE_LEFT_STICK
        val hasFace = spec.buttons.any { it.place.isFace }
        val margin = MARGIN * s
        val shoulder = SHOULDER_RADIUS * s
        val above = when {
            isLeft -> if (spec.hasLeftStick) leftStick else null
            spec.hasRightStick && (isStacked || !hasFace) -> rightStick
            else -> null
        }
        when {
            above != null -> setButton(i, above.homeX, above.homeY - above.baseRadius - GAP * s - shoulder)
            !isLeft && hasFace -> {
                val face = FACE_RADIUS * s
                val spread = FACE_SPREAD * s
                setButton(i, right - margin - spread - face, bottom - margin - 2 * (spread + face) - GAP * s - shoulder)
            }
            isLeft -> setButton(i, left + margin + shoulder, bottom - margin - shoulder)
            else -> setButton(i, right - margin - shoulder, bottom - margin - shoulder)
        }
    }

    /**
     * Returns `true` when every control of [spec] as placed lies inside the area and no two of them
     * come closer than [CLEARANCE] points times the scale, the stick bases at their home spots.
     */
    private fun fits(spec: TouchGamepadSpec): Boolean {
        // Circles 0 and 1 are the two sticks' bases, the rest the buttons.
        val circles = spec.buttons.size + 2
        val clearance = CLEARANCE * placingScale
        var isClear = true
        var a = 0
        while (isClear && a < circles) {
            val ar = circleRadius(spec, a)
            if (ar >= 0f) {
                val ax = circleX(a)
                val ay = circleY(a)
                isClear = ax - ar >= left && ax + ar <= right && ay - ar >= top && ay + ar <= bottom
                var b = a + 1
                while (isClear && b < circles) {
                    val br = circleRadius(spec, b)
                    val dx = circleX(b) - ax
                    val dy = circleY(b) - ay
                    val least = ar + br + clearance
                    isClear = br < 0f || dx * dx + dy * dy >= least * least
                    b++
                }
            }
            a++
        }
        return isClear
    }

    private fun circleX(circle: Int): Float = when (circle) {
        0 -> leftStick.homeX
        1 -> rightStick.homeX
        else -> buttonX[circle - 2]
    }

    private fun circleY(circle: Int): Float = when (circle) {
        0 -> leftStick.homeY
        1 -> rightStick.homeY
        else -> buttonY[circle - 2]
    }

    /** Returns the radius of [circle], or -1 for a stick [spec] does not have. */
    private fun circleRadius(spec: TouchGamepadSpec, circle: Int): Float = when (circle) {
        0 -> if (spec.hasLeftStick) leftStick.baseRadius else -1f
        1 -> if (spec.hasRightStick) rightStick.baseRadius else -1f
        else -> buttonRadius[circle - 2]
    }

    /**
     * Returns the index of the button of [spec] whose hit circle holds the point ([x], [y]) in window
     * points, the one with the nearest center where hit circles overlap, or -1 when none does.
     */
    fun buttonAt(spec: TouchGamepadSpec, x: Float, y: Float): Int {
        var found = -1
        var nearest = Float.POSITIVE_INFINITY
        for (i in spec.buttons.indices) {
            val dx = x - buttonX[i]
            val dy = y - buttonY[i]
            val distance = dx * dx + dy * dy
            val hit = buttonHitRadius[i]
            if (distance <= hit * hit && distance < nearest) {
                found = i
                nearest = distance
            }
        }
        return found
    }

    /** Returns `true` when ([x], [y]) in window points lies in the hit circle of button [index]. */
    fun isOnButton(index: Int, x: Float, y: Float): Boolean {
        val dx = x - buttonX[index]
        val dy = y - buttonY[index]
        val hit = buttonHitRadius[index]
        return dx * dx + dy * dy <= hit * hit
    }

    override fun toString(): String =
        "TouchGamepadLayout(area=($left, $top)-($right, $bottom), scale=$scale, isStacked=$isStacked)"

    companion object {
        /** Distance from the area's edges to the controls, in points at full size. */
        const val MARGIN: Float = 24f

        /** Space between neighbouring groups of controls, in points at full size. */
        const val GAP: Float = 20f

        /** Radius of a stick's base ring, in points at full size: a 128 point circle. */
        const val STICK_RADIUS: Float = 64f

        /** Radius of a stick's knob, in points at full size. */
        const val KNOB_RADIUS: Float = 28f

        /** How far the thumb moves from where it touched for a stick at full tilt, in points at full size. */
        const val STICK_TRAVEL: Float = 48f

        /** Radius of a face or shoulder button, in points at full size: a 60 point circle. */
        const val FACE_RADIUS: Float = 30f

        /** Distance from the diamond's center to each face button's center, in points at full size. */
        const val FACE_SPREAD: Float = 50f

        /** Radius of a shoulder button, in points at full size. */
        const val SHOULDER_RADIUS: Float = 30f

        /** Radius of the small START and BACK buttons, in points at full size: a 40 point circle. */
        const val SMALL_RADIUS: Float = 20f

        /** How far past a face or shoulder button's edge a touch still presses it, in points at full size. */
        const val HIT_SLACK: Float = 8f

        /** How far past a small button's edge a touch still presses it, so its target is 60 points across. */
        const val SMALL_HIT_SLACK: Float = 10f

        /** The least radius of a hit circle at any scale: a 44 point target, the smallest a thumb finds reliably. */
        const val MIN_HIT_RADIUS: Float = 22f

        /** Least space between two controls for a layout to fit, in points at full size. */
        const val CLEARANCE: Float = 4f

        /** The smallest scale the layout shrinks to. */
        const val MIN_SCALE: Float = 0.5f

        /** How much the scale shrinks between two tries. */
        const val SCALE_STEP: Float = 0.05f
    }
}

/** A stick's home spot, where it rests and is drawn while no thumb holds it, and its sizes, in window points. */
internal class StickPlace {
    var homeX: Float = 0f
        private set
    var homeY: Float = 0f
        private set
    var baseRadius: Float = TouchGamepadLayout.STICK_RADIUS
        private set
    var knobRadius: Float = TouchGamepadLayout.KNOB_RADIUS
        private set
    var travel: Float = TouchGamepadLayout.STICK_TRAVEL
        private set

    /** Puts the home spot at ([x], [y]) with every size times [s]. */
    fun set(x: Float, y: Float, s: Float) {
        homeX = x
        homeY = y
        baseRadius = TouchGamepadLayout.STICK_RADIUS * s
        knobRadius = TouchGamepadLayout.KNOB_RADIUS * s
        travel = TouchGamepadLayout.STICK_TRAVEL * s
    }

    override fun toString(): String = "StickPlace(home=($homeX, $homeY), baseRadius=$baseRadius)"
}

/** Puts the center of button [i] at ([x], [y]). */
private fun TouchGamepadLayout.setButton(i: Int, x: Float, y: Float) {
    buttonX[i] = x
    buttonY[i] = y
}

/** `true` for the four places of the face buttons' diamond. */
internal val TouchPlace.isFace: Boolean
    get() = this == TouchPlace.DIAMOND_BOTTOM || this == TouchPlace.DIAMOND_RIGHT ||
        this == TouchPlace.DIAMOND_LEFT || this == TouchPlace.DIAMOND_TOP

/** Returns the distance from (0, 0) to ([x], [y]). */
internal fun lengthOf(x: Float, y: Float): Float = sqrt(x * x + y * y)
