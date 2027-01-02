import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

/**
 * Adds the JVM target an engine module builds its `commonMain` for, which Android will run on. It
 * is not published yet (klyph.native).
 */
fun KotlinMultiplatformExtension.klyphJvm() {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            // jvmTarget sets only the bytecode version; this also hides newer JDK API.
            freeCompilerArgs.add("-Xjdk-release=17")
        }
    }
}
