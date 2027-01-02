#!/usr/bin/env python3
"""Writes the SDL constants klyph-platform's shared code reads, and the two checks that hold them to SDL's: a native
test against cinterop's, and C assertions that libklyphjni compiles against the headers it is built with.

Usage: python3 tools/gen-sdl-constants.py [SDL include folder]

The folder is the one that holds SDL3/SDL.h, Homebrew's by default. The names are listed below; the values come
from compiling a C program against that folder's headers, so none is typed by hand. A constant is listed only
when shared code reads it, or the JVM's when the JNI library takes it as a number. An enum shared code prints by name gets a table of every name instead, read from the
header, each at the index of its value.
"""
import pathlib
import re
import subprocess
import sys
import tempfile

DEFAULT_INCLUDE = "/opt/homebrew/include"
ROOT = pathlib.Path(__file__).resolve().parent.parent
CONSTANTS = ROOT / "klyph-platform/src/commonMain/kotlin/klyph/platform/sdl/SdlConstants.kt"
ASSERTIONS = ROOT / "klyph-platform/src/jvmMain/c/sdlconstants.c"
TEST = ROOT / "klyph-platform/src/nativeTest/kotlin/klyph/platform/sdl/SdlConstantsTest.kt"

LETTERS = "A B C D E F G H I J K L M N O P Q R S T U V W X Y Z"
DIGITS = "0 1 2 3 4 5 6 7 8 9"


def named(prefix, names):
    return [prefix + name for name in names.split()]


# (test name, Kotlin type, cinterop enum class or None for a plain constant, names)
FAMILIES = [
    ("keyCodes", "UInt", None, named("SDLK_", f"""{DIGITS} {LETTERS} BACKSPACE DOWN ESCAPE LALT LCTRL LEFT
        LSHIFT RALT RCTRL RETURN RIGHT RSHIFT SPACE TAB UP""")),
    ("scancodes", "UInt", None, named("SDL_SCANCODE_", f"""{DIGITS} {LETTERS} APOSTROPHE BACKSLASH BACKSPACE COMMA
        COUNT DOWN EQUALS ESCAPE F1 F2 F3 F4 F5 F6 F7 F8 F9 F10 F11 F12 GRAVE LALT LCTRL LEFT LEFTBRACKET LSHIFT
        MINUS PERIOD RALT RCTRL RETURN RIGHT RIGHTBRACKET RSHIFT SEMICOLON SLASH SPACE TAB UNKNOWN UP""")),
    ("gamepadButtons", "Int", None, named("SDL_GAMEPAD_BUTTON_", """BACK COUNT DPAD_DOWN DPAD_LEFT DPAD_RIGHT
        DPAD_UP EAST GUIDE LEFT_SHOULDER LEFT_STICK NORTH RIGHT_SHOULDER RIGHT_STICK SOUTH START WEST""")),
    ("gamepadAxes", "Int", None, named("SDL_GAMEPAD_AXIS_", "COUNT LEFTX LEFTY LEFT_TRIGGER RIGHTX RIGHTY RIGHT_TRIGGER")),
    ("joystickRange", "Int", None, ["SDL_JOYSTICK_AXIS_MAX"]),
    ("eventTypes", "Int", None, named("SDL_EVENT_", """FINGER_CANCELED FINGER_DOWN FINGER_MOTION FINGER_UP
        GAMEPAD_ADDED GAMEPAD_AXIS_MOTION GAMEPAD_BUTTON_DOWN GAMEPAD_BUTTON_UP GAMEPAD_REMOVED KEY_DOWN KEY_UP
        MOUSE_BUTTON_DOWN MOUSE_BUTTON_UP MOUSE_MOTION MOUSE_WHEEL QUIT WINDOW_DISPLAY_SCALE_CHANGED
        WINDOW_FOCUS_GAINED WINDOW_FOCUS_LOST WINDOW_PIXEL_SIZE_CHANGED WINDOW_SAFE_AREA_CHANGED""")),
    ("subsystems", "UInt", None, named("SDL_INIT_", "AUDIO EVENTS GAMEPAD VIDEO")),
    ("windowFlags", "ULong", None, named("SDL_WINDOW_", "BORDERLESS FULLSCREEN HIDDEN HIGH_PIXEL_DENSITY RESIZABLE")),
    ("shaderFormats", "UInt", None, named("SDL_GPU_SHADERFORMAT_", "DXIL MSL SPIRV")),
    ("bufferUsages", "UInt", None, named("SDL_GPU_BUFFERUSAGE_", "GRAPHICS_STORAGE_READ INDEX VERTEX")),
    ("textureUsages", "UInt", None, named("SDL_GPU_TEXTUREUSAGE_", "COLOR_TARGET SAMPLER")),
    ("presentModes", "UInt", "SDL_GPUPresentMode", named("SDL_GPU_PRESENTMODE_", "IMMEDIATE MAILBOX VSYNC")),
    ("samplerFilters", "UInt", "SDL_GPUFilter", named("SDL_GPU_FILTER_", "LINEAR NEAREST")),
    ("samplerAddressModes", "UInt", "SDL_GPUSamplerAddressMode",
     named("SDL_GPU_SAMPLERADDRESSMODE_", "CLAMP_TO_EDGE REPEAT")),
    ("blendFactors", "UInt", "SDL_GPUBlendFactor", named("SDL_GPU_BLENDFACTOR_", "ONE ONE_MINUS_SRC_ALPHA SRC_ALPHA")),
    ("shaderStages", "UInt", "SDL_GPUShaderStage", named("SDL_GPU_SHADERSTAGE_", "FRAGMENT VERTEX")),
    ("textureFormats", "UInt", "SDL_GPUTextureFormat", named("SDL_GPU_TEXTUREFORMAT_",
        """B8G8R8A8_UNORM B8G8R8A8_UNORM_SRGB R8G8B8A8_UNORM R8G8B8A8_UNORM_SRGB""")),
]

# The families cinterop has as UInt that shared code compares as Int, which a `when` does without boxing.
UNSIGNED_IN_CINTEROP = {"eventTypes"}

# The enums shared code prints by name: (test name, Kotlin list, cinterop enum class, header that declares it)
NAME_TABLES = [
    ("textureFormatNames", "SDL_GPU_TEXTUREFORMAT_NAMES", "SDL_GPUTextureFormat", "SDL3/SDL_gpu.h"),
]

# How the C program prints each type as a Kotlin literal.
PRINTS = {
    "Int": 'printf("%d\\n", (int)({name}));',
    "UInt": 'printf("%uu\\n", (unsigned)({name}));',
    "ULong": 'printf("%lluuL\\n", (unsigned long long)({name}));',
}


def enum_names(include, enum, header):
    """Returns the names the enum declares in header, in the order written."""
    text = (pathlib.Path(include) / header).read_text()
    declaration = re.search(r"typedef enum " + enum + r"\s*\{(.*?)\}\s*" + enum + ";", text, re.DOTALL)
    if declaration is None:
        sys.exit(f"{header} declares no enum {enum} in the form the script reads.")
    body = re.sub(r"/\*.*?\*/|//[^\n]*", "", declaration.group(1), flags=re.DOTALL)
    return [entry.split("=")[0].strip() for entry in body.split(",") if entry.strip()]


def values_from(include):
    """Returns SDL's version, the Kotlin literal of every listed constant and the names in each table, ordered by value,
    all read from the headers in include."""
    body = ['printf("%d.%d.%d\\n", SDL_MAJOR_VERSION, SDL_MINOR_VERSION, SDL_MICRO_VERSION);']
    body += [PRINTS[kind].format(name=name) for _, kind, _, names in FAMILIES for name in names]
    tables = {table: enum_names(include, enum, header) for _, table, enum, header in NAME_TABLES}
    body += [PRINTS["Int"].format(name=name) for names in tables.values() for name in names]
    with tempfile.TemporaryDirectory() as folder:
        source = pathlib.Path(folder) / "constants.c"
        binary = pathlib.Path(folder) / "constants"
        source.write_text("#include <stdio.h>\n#include <SDL3/SDL.h>\nint main(void) {\n"
                          + "\n".join(body) + "\nreturn 0;\n}\n")
        subprocess.run(["cc", "-I", include, str(source), "-o", str(binary)], check=True)
        lines = subprocess.run([str(binary)], check=True, capture_output=True, text=True).stdout.split("\n")
    names = [name for *_, family in FAMILIES for name in family]
    values = dict(zip(names, lines[1:]))
    start = 1 + len(names)
    for table, entries in tables.items():
        numbers = [int(line) for line in lines[start:start + len(entries)]]
        start += len(entries)
        ordered = [name for _, name in sorted(zip(numbers, entries))]
        if sorted(numbers) != list(range(len(entries))):
            sys.exit(f"{table} needs values from 0 up with no gap or repeat.")
        tables[table] = ordered
    return lines[0], values, tables


def header(version):
    return (f"// Generated by tools/gen-sdl-constants.py from SDL {version}'s headers. Do not edit: change the\n"
            "// script and run `python3 tools/gen-sdl-constants.py [SDL include folder]`.\n")


def constants_file(version, values, tables):
    out = [header(version), "package klyph.platform.sdl"]
    for _, kind, _, names in FAMILIES:
        out.append("")
        out += [f"internal const val {name}: {kind} = {values[name]}" for name in names]
    for _, table, enum, _ in NAME_TABLES:
        out += ["", f"// The names of {enum}'s values, each at the index of its value.",
                f"internal val {table}: List<String> = listOf("]
        out += [f'    "{name}",' for name in tables[table]]
        out.append(")")
    return "\n".join(out) + "\n"


def assertions_file(version, values):
    """Returns C that does not compile against headers in which a constant has another value than Kotlin's copy."""
    suffixes = {"Int": "", "UInt": "", "ULong": "LL"}
    out = [header(version) + "",
           "/* A Kotlin constant that differs from the one in the SDL this library is built with does not compile. */",
           "#include <SDL3/SDL.h>"]
    for _, kind, _, names in FAMILIES:
        out.append("")
        for name in names:
            value = values[name].rstrip("uL") + "u" * (kind != "Int") + suffixes[kind]
            out.append(f'_Static_assert({name} == {value}, "{name}");')
    return "\n".join(out) + "\n"


def test_file(version):
    enums = sorted({enum for _, _, enum, _ in FAMILIES if enum} | {enum for _, _, enum, _ in NAME_TABLES})
    # One line and one test per constant family, however long.
    out = [header(version), '@file:Suppress("LongMethod", "MaxLineLength")\n', "package klyph.platform.sdl\n"]
    out += [f"import sdl3.{enum}" for enum in enums]
    out += [
        "import kotlin.test.Test",
        "import kotlin.test.assertEquals",
        "",
        "// The constants shared code reads are copies of SDL's; a new SDL that changes one fails here.",
        "class SdlConstantsTest {",
    ]
    for index, (test, kind, enum, names) in enumerate(FAMILIES):
        if index:
            out.append("")
        out += ["    @Test", f"    fun {test}() {{"]
        for name in names:
            cinterop = f"{enum}.{name}.value" if enum else f"sdl3.{name}"
            if test in UNSIGNED_IN_CINTEROP:
                cinterop += ".toInt()"
            out.append(f"        assertEquals<{kind}>({cinterop}, {name})")
        out.append("    }")
    for test, table, enum, _ in NAME_TABLES:
        out += ["", "    @Test", f"    fun {test}() {{",
                f"        assertEquals({enum}.entries.size, {table}.size)",
                f"        for (entry in {enum}.entries) assertEquals(entry.name, {table}[entry.value.toInt()])",
                "    }"]
    out.append("}")
    return "\n".join(out) + "\n"


def main():
    include = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_INCLUDE
    version, values, tables = values_from(include)
    for path, text in ((CONSTANTS, constants_file(version, values, tables)),
                       (ASSERTIONS, assertions_file(version, values)),
                       (TEST, test_file(version))):
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)
    listed = sum(len(entries) for entries in tables.values())
    print(f"{len(values)} constants and {listed} enum names from SDL {version}")


if __name__ == "__main__":
    main()
