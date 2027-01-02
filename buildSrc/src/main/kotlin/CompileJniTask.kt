import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

/**
 * Compiles C sources into one shared library, `libklyphjni`, for one Android ABI with the NDK's
 * clang or for the machine running the build with the system's C compiler.
 *
 * The folders in [includeDirectories] and the folders of [libraries] are paths only: what is read
 * from them is declared in [headers] and [libraries], which is what decides whether to compile
 * again.
 */
@CacheableTask
abstract class CompileJniTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    /** Every header the sources may include that is not part of the compiler. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val headers: ConfigurableFileCollection

    /** Folders passed with `-I`. */
    @get:Internal
    abstract val includeDirectories: ListProperty<String>

    /** Folders passed with `-isystem`, which silences the warnings of the vendored code in them. */
    @get:Internal
    abstract val systemIncludeDirectories: ListProperty<String>

    /**
     * The shared libraries to link against, each a `lib<name>` file. One whose name carries a
     * version, such as `libSDL3.so.0`, is given to the linker by its path, since `-l` finds only
     * the plain name.
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val libraries: ConfigurableFileCollection

    @get:Internal
    abstract val compiler: Property<String>

    /** What tells one compiler from another: the NDK's revision, or what `cc --version` prints. */
    @get:Input
    abstract val compilerVersion: Property<String>

    /** Every other argument of the command line, the target among them. */
    @get:Input
    abstract val flags: ListProperty<String>

    @get:OutputFile
    abstract val output: RegularFileProperty

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun compile() {
        val library = output.get().asFile.apply { parentFile.mkdirs() }
        val command = buildList {
            add(compiler.get())
            addAll(flags.get())
            includeDirectories.get().forEach { add("-I$it") }
            systemIncludeDirectories.get().forEach {
                add("-isystem")
                add(it)
            }
            sources.files.map { it.absolutePath }.sorted().forEach { add(it) }
            add("-o")
            add(library.absolutePath)
            libraries.files.forEach {
                if (it.name.count { character -> character == '.' } == 1) {
                    add("-L${it.parentFile.absolutePath}")
                    add("-l${it.name.removePrefix("lib").substringBefore('.')}")
                } else {
                    add(it.absolutePath)
                }
            }
            add("-lm")
        }
        val result = exec.exec {
            commandLine(command)
            workingDir = temporaryDir
            isIgnoreExitValue = true
        }
        if (result.exitValue != 0) {
            throw GradleException("${compiler.get()} failed with exit code ${result.exitValue} building ${library.name}.")
        }
    }
}
