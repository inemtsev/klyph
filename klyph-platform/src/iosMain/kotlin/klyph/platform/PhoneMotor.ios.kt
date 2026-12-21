package klyph.platform

import platform.UIKit.UIDevice
import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle
import platform.UIKit.UIUserInterfaceIdiomPhone

/**
 * Returns the motor UIKit's impact feedback drives on an iPhone, or `null` on an iPad, which has
 * none. In the iOS Simulator the answer follows the simulated device, and its taps are not felt.
 */
internal actual fun phoneMotorOrNull(): PhoneMotor? =
    if (UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPhone) ImpactMotor() else null

/**
 * Taps through one heavy [UIImpactFeedbackGenerator], whose intensity spans the motor's whole
 * range. UIKit wants it on the main thread, where the frame loop runs. It is not prepared when it
 * is made, so a game that never taps never powers the motor; after each tap it is prepared, since
 * taps come in clusters and the next one is then not late.
 */
private class ImpactMotor : PhoneMotor {
    private val generator = UIImpactFeedbackGenerator(style = UIImpactFeedbackStyle.UIImpactFeedbackStyleHeavy)

    override fun tap(strength: Float) {
        generator.impactOccurredWithIntensity(strength.toDouble())
        generator.prepare()
    }

    override fun toString(): String = "ImpactMotor()"
}
