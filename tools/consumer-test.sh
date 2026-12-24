#!/usr/bin/env bash
# Builds the shooter the way a game outside this repository would: a fresh project with only the
# klyph plugin line, the klyph { } block and the engine and physics dependencies, resolved from
# published artifacts, plus one file that calls klyph-physics so its klib is compiled against.
# Runs the autopilot, builds the distribution zip and checks what the zip holds.
# With `ios` first, the project also gets an ios { } block, and instead of all that the script
# builds its unsigned iOS Simulator app and checks what the .app holds. It needs a Mac with Xcode.
#
#   tools/consumer-test.sh local [version]     # mavenLocal() first, then Maven Central
#   tools/consumer-test.sh central [version]   # Maven Central and the Gradle Plugin Portal only
#   tools/consumer-test.sh ios local|central [version]
#
# The version defaults to the one in the root build.gradle.kts. For `local`, publish first:
#   ./gradlew publishToMavenLocal -Pklyph.targets=all
#   ./gradlew -p klyph-gradle-plugin publishToMavenLocal
#
# Environment:
#   SDL3_PREFIX=<folder>   passed to the build as sdl3.prefix (CI on Linux and Windows sets it).
#   KLYPH_CONSUMER_RUN=0   links the debug executable instead of running it, for machines with no
#                          display or GPU, such as CI runners. `ios` runs no game either way.
#
# The project goes to ${TMPDIR:-/tmp}/klyph-consumer-<pid>/; it is deleted when every check
# passes and kept for inspection when one fails. Exits non-zero on any failure.
set -euo pipefail

usage() {
    echo "Usage: $0 [ios] local|central [version]" >&2
    exit 2
}

platform=desktop
if [[ "${1:-}" == ios ]]; then
    platform=ios
    shift
fi
[[ $# -ge 1 && $# -le 2 ]] || usage
mode="$1"
case "$mode" in
    local | central) ;;
    *) usage ;;
esac

repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
version="${2:-$(sed -n 's/.*gradleProperty("klyph.version").getOrElse("\([^"]*\)").*/\1/p' "$repo/build.gradle.kts")}"
[[ -n "$version" ]] || { echo "Cannot read the klyph version from $repo/build.gradle.kts; pass it as the second argument." >&2; exit 1; }

case "$(uname -s)" in
    Darwin) target=macosArm64; executable=shooter.kexe; library='(libSDL3\.0\.dylib|SDL3\.framework/Versions/A/SDL3)' ;;
    Linux)
        if [[ "$(uname -m)" == aarch64 ]]; then target=linuxArm64; else target=linuxX64; fi
        executable=shooter.kexe; library='libSDL3\.so\.0' ;;
    MINGW* | MSYS* | CYGWIN*) target=mingwX64; executable=shooter.exe; library='SDL3\.dll' ;;
    *) echo "Unsupported host $(uname -s)." >&2; exit 1 ;;
esac
if [[ "$platform" == ios && "$target" != macosArm64 ]]; then
    echo "The iOS consumer test needs a Mac with Xcode; this host is $(uname -s)." >&2
    exit 1
fi
# Task-name spelling of the target (macosArm64 -> MacosArm64); macOS ships bash 3.2, without ${x^}.
Target="$(printf '%s' "${target:0:1}" | tr '[:lower:]' '[:upper:]')${target:1}"

dir="${TMPDIR:-/tmp}"
dir="${dir%/}/klyph-consumer-$$"
rm -rf "$dir"
mkdir -p "$dir/gradle"

# On CI, stop the Gradle daemon on exit: on Windows, a lingering daemon holds lock files under
# GRADLE_USER_HOME/caches and causes setup-gradle's post-action cache archive to fail.
if [[ -n "${CI:-}" ]]; then
    trap '(cd "$repo" && ./gradlew --stop > /dev/null 2>&1) || true' EXIT
fi

fail() {
    echo "FAILED: $1" >&2
    echo "The project is kept in $dir." >&2
    exit 1
}

# Runs ./gradlew in the project with its output in <dir>/<log>.log; shows the end of the log and
# fails when the build does. The output goes to a file, never a pipe: the Gradle daemon would
# inherit the pipe and keep it open.
gradle() {
    local log="$dir/$1.log"
    shift
    echo "> ./gradlew $*"
    if ! (cd "$dir" && ./gradlew "$@" > "$log" 2>&1); then
        tail -n 40 "$log" >&2
        fail "./gradlew $* (log: $log)"
    fi
}

# What the last lines say the test passed on.
if [[ "$platform" == ios ]]; then built_for=iosSimulatorArm64; else built_for="$target"; fi

echo "Consumer test: klyph $version from $mode, host $target, in $dir"

cp -R "$repo/games/shooter/src" "$dir/src"
cp -R "$repo/games/shooter/assets" "$dir/assets"
cp "$repo/gradlew" "$repo/gradlew.bat" "$dir/"
cp -R "$repo/gradle/wrapper" "$dir/gradle/wrapper"

if [[ "$mode" == local ]]; then local_repository="        mavenLocal()
"; else local_repository=""; fi

cat > "$dir/settings.gradle.kts" <<EOF
pluginManagement {
    repositories {
${local_repository}        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
${local_repository}        mavenCentral()
    }
}

rootProject.name = "shooter"
EOF

if [[ "$platform" == ios ]]; then
    klyph_block='klyph {
    entryPoint = "klyph.shooter.main"
    ios {
        bundleId = "com.example.shooter"
    }
}'
else
    klyph_block='klyph { entryPoint = "klyph.shooter.main" }'
fi

cat > "$dir/build.gradle.kts" <<EOF
plugins { id("com.eventslooped.klyph") version "$version" }
$klyph_block
kotlin {
    sourceSets.nativeMain.dependencies {
        implementation("com.eventslooped.klyph:klyph:$version")
        implementation("com.eventslooped.klyph:klyph-physics:$version")
    }
}
EOF

# The shooter does not use physics; this file does, so the published klyph-physics klib is
# compiled against, not only resolved.
mkdir -p "$dir/src/nativeMain/kotlin/consumer"
cat > "$dir/src/nativeMain/kotlin/consumer/PhysicsCheck.kt" <<'KT'
package consumer

import klyph.physics.PhysicsWorld
import klyph.physics.Shape
import klyph.physics.rigidBody

internal fun physicsCheck(): Int {
    val world = PhysicsWorld()
    world.rigidBody(Shape.box(16f, 16f), x = 0f, y = 0f)
    return world.rigidBodies.size
}
KT

{
    echo "org.gradle.jvmargs=-Xmx4g"
    echo "org.gradle.caching=true"
    echo "org.gradle.configuration-cache=true"
    if [[ -n "${SDL3_PREFIX:-}" ]]; then echo "sdl3.prefix=$SDL3_PREFIX"; fi
} > "$dir/gradle.properties"

verified=()

# Lists what was checked and deletes the project.
passed() {
    echo "Consumer test passed for klyph $version from $mode on $built_for:"
    for line in "${verified[@]}"; do echo "  - $line"; done
    rm -rf "$dir"
}

if [[ "$platform" == ios ]]; then
    gradle ios assembleIosSimulator
    app="$dir/build/klyph/ios/derived/Build/Products/Release-iphonesimulator/shooter.app"
    [[ -d "$app" ]] || fail "assembleIosSimulator produced no $app."
    [[ -f "$app/shooter" ]] || fail "$app has no executable shooter."
    [[ -f "$app/assets/ship.png" ]] || fail "$app has no assets/ship.png."
    [[ -f "$app/Frameworks/SDL3.framework/SDL3" ]] || fail "$app has no SDL3.framework in Frameworks/."
    bundle_id="$(plutil -extract CFBundleIdentifier raw -o - "$app/Info.plist" || true)"
    [[ "$bundle_id" == com.example.shooter ]] || fail "$app/Info.plist holds the bundle id '$bundle_id', not com.example.shooter."
    verified+=("shooter.app holds shooter, assets/ship.png, Frameworks/SDL3.framework and the bundle id $bundle_id")
    passed
    exit 0
fi

if [[ "${KLYPH_CONSUMER_RUN:-1}" == 0 ]]; then
    gradle build "linkDebugExecutable$Target" distribute
    [[ -f "$dir/build/bin/$target/debugExecutable/$executable" ]] || fail "linkDebugExecutable$Target produced no $executable."
    [[ -f "$dir/build/bin/$target/debugExecutable/assets/ship.png" ]] || fail "The debug link did not copy assets/ next to $executable."
    verified+=("the debug executable links and gets assets/ next to it (not run: KLYPH_CONSUMER_RUN=0)")
else
    gradle run run -Pklyph.autopilot=1 -Pklyph.seconds=5
    summary="$(grep -E '^Shooter ran ' "$dir/run.log" || true)"
    [[ -n "$summary" ]] || fail "The run printed no 'Shooter ran' summary (log: $dir/run.log)."
    verified+=("run with the autopilot for 5 seconds: $summary")
    gradle distribute distribute
fi
# The consumer build sets no project version, so the zip and its folder are shooter-<target>.
folder="shooter-$target"
zip="$dir/build/distributions/$folder.zip"
[[ -f "$zip" ]] || fail "distribute produced no $zip."
folder_pattern="${folder//./\\.}"

if command -v unzip > /dev/null; then
    listing="$(unzip -l "$zip")"
else
    listing="$("${JAVA_HOME:+$JAVA_HOME/bin/}jar" tf "$zip")"
fi
grep -Eq "(^|[[:space:]])$folder_pattern/$executable\$" <<< "$listing" || fail "$zip has no $folder/$executable."
grep -Eq "(^|[[:space:]])$folder_pattern/assets/ship\.png\$" <<< "$listing" || fail "$zip has no $folder/assets/ship.png."
grep -Eq "(^|[[:space:]])$folder_pattern/$library\$" <<< "$listing" || fail "$zip has no SDL3 library in $folder/."
verified+=("$(basename "$zip") holds $folder/$executable, $folder/assets/ship.png and the SDL3 library ($(grep -Eo "$folder_pattern/$library\$" <<< "$listing" | head -n 1 | sed "s|^$folder/||"))")

passed
