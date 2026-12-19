package com.eventslooped.klyph.gradle

/**
 * What the generated Xcode project of an iOS app holds. [name] is the project's, target's and
 * `.app`'s name; [executables] are the absolute paths of the four Kotlin executables the copy
 * script takes; [xcframework] is the absolute path of `SDL3.xcframework`; [linkTasks] are the
 * paths of the Gradle tasks that link each executable and [gradleRoot] the folder Gradle runs
 * in, which the script's error names when an executable is missing.
 */
internal class XcodeProjectSpec(
    val name: String,
    val bundleId: String,
    val displayName: String,
    val marketingVersion: String,
    val orientation: IosOrientation,
    val teamId: String?,
    val hasIcon: Boolean,
    val xcframework: String,
    val executables: IosExecutables,
    val linkTasks: IosExecutables,
    val gradleRoot: String,
) {
    override fun toString(): String = "XcodeProjectSpec($name, $bundleId)"
}

/**
 * One value for each Kotlin executable of an app, debug and release, for the phone and the
 * simulator: its path, or the path of the task that links it.
 */
internal class IosExecutables(
    val debugDevice: String,
    val debugSimulator: String,
    val releaseDevice: String,
    val releaseSimulator: String,
) {
    override fun toString(): String = "IosExecutables($debugDevice, $debugSimulator, $releaseDevice, $releaseSimulator)"
}

/**
 * Writes the files of the generated Xcode project: `project.pbxproj`, the `Info.plist` with the
 * keys that have no `INFOPLIST_KEY_*` build setting, and the asset catalog's `Contents.json`
 * files. The text depends on the spec alone, object ids included, so a rerun writes the same
 * bytes and the golden files in the tests stay stable.
 *
 * The project has one application target with no sources. Its phases copy the `assets` folder
 * and, with an icon, the asset catalog into the bundle, embed and sign `SDL3.framework` from the
 * xcframework, and copy the Kotlin executable in as the app's binary; Xcode signs the bundle
 * after that. `KLYPH_KEXE` is set per configuration and per SDK, so one target builds the phone
 * app and the simulator app.
 */
internal object XcodeProject {
    /** Name of the asset catalog folder next to the project. */
    const val ASSET_CATALOG: String = "Assets.xcassets"

    /** File name of the icon inside the catalog's `AppIcon.appiconset`. */
    const val ICON_FILE: String = "icon.png"

    private const val LANDSCAPE = "UIInterfaceOrientationLandscapeLeft UIInterfaceOrientationLandscapeRight"
    private const val PORTRAIT = "UIInterfaceOrientationPortrait"
    private const val UPSIDE_DOWN = "UIInterfaceOrientationPortraitUpsideDown"

    /** Returns the `UISupportedInterfaceOrientations` of an iPhone for [orientation]: never upside down, as iOS asks. */
    private fun iphoneOrientations(orientation: IosOrientation): String = when (orientation) {
        IosOrientation.LANDSCAPE -> LANDSCAPE
        IosOrientation.PORTRAIT -> PORTRAIT
        IosOrientation.ANY -> "$PORTRAIT $LANDSCAPE"
    }

    /** Returns the `UISupportedInterfaceOrientations` of an iPad for [orientation]: each one both ways round. */
    private fun ipadOrientations(orientation: IosOrientation): String = when (orientation) {
        IosOrientation.LANDSCAPE -> LANDSCAPE
        IosOrientation.PORTRAIT -> "$PORTRAIT $UPSIDE_DOWN"
        IosOrientation.ANY -> "$PORTRAIT $UPSIDE_DOWN $LANDSCAPE"
    }

    private const val PROJECT = "A00000000000000000000001"
    private const val PROJECT_CONFIGURATIONS = "A10000000000000000000001"
    private const val TARGET_CONFIGURATIONS = "A10000000000000000000002"
    private const val PROJECT_DEBUG = "A20000000000000000000001"
    private const val PROJECT_RELEASE = "A20000000000000000000002"
    private const val TARGET_DEBUG = "A20000000000000000000003"
    private const val TARGET_RELEASE = "A20000000000000000000004"
    private const val ASSETS_BUILD_FILE = "B10000000000000000000001"
    private const val SDL3_BUILD_FILE = "B10000000000000000000002"
    private const val CATALOG_BUILD_FILE = "B10000000000000000000003"
    private const val RESOURCES_PHASE = "C10000000000000000000001"
    private const val EMBED_PHASE = "C10000000000000000000002"
    private const val SCRIPT_PHASE = "C10000000000000000000003"
    private const val MAIN_GROUP = "D10000000000000000000001"
    private const val FRAMEWORKS_GROUP = "D10000000000000000000002"
    private const val PRODUCTS_GROUP = "D10000000000000000000003"
    private const val TARGET = "E10000000000000000000001"
    private const val ASSETS_FILE = "F10000000000000000000001"
    private const val SDL3_FILE = "F10000000000000000000002"
    private const val PRODUCT_FILE = "F10000000000000000000003"
    private const val CATALOG_FILE = "F10000000000000000000004"
    private const val PLIST_FILE = "F10000000000000000000005"

    /** Returns the text of `<name>.xcodeproj/project.pbxproj` for [spec]. */
    fun pbxproj(spec: XcodeProjectSpec): String {
        val out = Pbxproj()
        out.line("// !\$*UTF8*\$!")
        out.line("{")
        out.line("\tarchiveVersion = 1;")
        out.line("\tclasses = {")
        out.line("\t};")
        out.line("\tobjectVersion = 56;")
        out.line("\tobjects = {")
        out.line()
        out.files(spec)
        out.groups(spec)
        out.targetAndProject(spec)
        out.phases(spec)
        out.configurations(spec)
        out.line("\t};")
        out.line("\trootObject = $PROJECT /* Project object */;")
        out.line("}")
        return out.toString()
    }

    private fun Pbxproj.files(spec: XcodeProjectSpec) {
        val app = "${spec.name}.app"
        section("PBXBuildFile") {
            line("\t\t$ASSETS_BUILD_FILE /* assets in Resources */ = {isa = PBXBuildFile; fileRef = $ASSETS_FILE /* assets */; };")
            line(
                "\t\t$SDL3_BUILD_FILE /* SDL3.xcframework in Embed Frameworks */ = {isa = PBXBuildFile; " +
                    "fileRef = $SDL3_FILE /* SDL3.xcframework */; settings = {ATTRIBUTES = (CodeSignOnCopy, RemoveHeadersOnCopy, ); }; };",
            )
            if (spec.hasIcon) {
                line(
                    "\t\t$CATALOG_BUILD_FILE /* $ASSET_CATALOG in Resources */ = {isa = PBXBuildFile; " +
                        "fileRef = $CATALOG_FILE /* $ASSET_CATALOG */; };",
                )
            }
        }
        section("PBXCopyFilesBuildPhase") {
            block(EMBED_PHASE, "Embed Frameworks") {
                setting("isa", "PBXCopyFilesBuildPhase")
                setting("buildActionMask", "2147483647")
                setting("dstPath", "")
                setting("dstSubfolderSpec", "10")
                list("files", listOf("$SDL3_BUILD_FILE /* SDL3.xcframework in Embed Frameworks */"))
                setting("name", "Embed Frameworks")
                setting("runOnlyForDeploymentPostprocessing", "0")
            }
        }
        section("PBXFileReference") {
            line(
                "\t\t$ASSETS_FILE /* assets */ = {isa = PBXFileReference; lastKnownFileType = folder; " +
                    "path = assets; sourceTree = \"<group>\"; };",
            )
            line(
                "\t\t$SDL3_FILE /* SDL3.xcframework */ = {isa = PBXFileReference; lastKnownFileType = wrapper.xcframework; " +
                    "name = SDL3.xcframework; path = ${Pbxproj.quote(spec.xcframework)}; sourceTree = \"<absolute>\"; };",
            )
            line(
                "\t\t$PRODUCT_FILE /* $app */ = {isa = PBXFileReference; explicitFileType = wrapper.application; includeInIndex = 0; " +
                    "path = ${Pbxproj.quote(app)}; sourceTree = BUILT_PRODUCTS_DIR; };",
            )
            if (spec.hasIcon) {
                line(
                    "\t\t$CATALOG_FILE /* $ASSET_CATALOG */ = {isa = PBXFileReference; lastKnownFileType = folder.assetcatalog; " +
                        "path = $ASSET_CATALOG; sourceTree = \"<group>\"; };",
                )
            }
            line(
                "\t\t$PLIST_FILE /* Info.plist */ = {isa = PBXFileReference; lastKnownFileType = text.plist.xml; " +
                    "path = Info.plist; sourceTree = \"<group>\"; };",
            )
        }
    }

    private fun Pbxproj.groups(spec: XcodeProjectSpec) {
        val mainChildren = listOfNotNull(
            "$ASSETS_FILE /* assets */",
            if (spec.hasIcon) "$CATALOG_FILE /* $ASSET_CATALOG */" else null,
            "$PLIST_FILE /* Info.plist */",
            "$FRAMEWORKS_GROUP /* Frameworks */",
            "$PRODUCTS_GROUP /* Products */",
        )
        section("PBXGroup") {
            block(MAIN_GROUP, null) {
                setting("isa", "PBXGroup")
                list("children", mainChildren)
                setting("sourceTree", "<group>")
            }
            block(FRAMEWORKS_GROUP, "Frameworks") {
                setting("isa", "PBXGroup")
                list("children", listOf("$SDL3_FILE /* SDL3.xcframework */"))
                setting("name", "Frameworks")
                setting("sourceTree", "<group>")
            }
            block(PRODUCTS_GROUP, "Products") {
                setting("isa", "PBXGroup")
                list("children", listOf("$PRODUCT_FILE /* ${spec.name}.app */"))
                setting("name", "Products")
                setting("sourceTree", "<group>")
            }
        }
    }

    private fun Pbxproj.targetAndProject(spec: XcodeProjectSpec) {
        val phases = listOf(
            "$RESOURCES_PHASE /* Resources */",
            "$EMBED_PHASE /* Embed Frameworks */",
            "$SCRIPT_PHASE /* Copy Kotlin executable */",
        )
        val targetList = "$TARGET_CONFIGURATIONS /* Build configuration list for PBXNativeTarget \"${spec.name}\" */"
        val projectList = "$PROJECT_CONFIGURATIONS /* Build configuration list for PBXProject \"${spec.name}\" */"
        section("PBXNativeTarget") {
            block(TARGET, spec.name) {
                setting("isa", "PBXNativeTarget")
                setting("buildConfigurationList", targetList, raw = true)
                list("buildPhases", phases)
                list("buildRules", emptyList())
                list("dependencies", emptyList())
                setting("name", spec.name)
                setting("productName", spec.name)
                setting("productReference", "$PRODUCT_FILE /* ${spec.name}.app */", raw = true)
                setting("productType", "com.apple.product-type.application")
            }
        }
        section("PBXProject") {
            block(PROJECT, "Project object") {
                setting("isa", "PBXProject")
                line("\t\t\tattributes = {")
                line("\t\t\t\tBuildIndependentTargetsInParallel = 1;")
                line("\t\t\t\tLastUpgradeCheck = 2700;")
                line("\t\t\t};")
                setting("buildConfigurationList", projectList, raw = true)
                setting("compatibilityVersion", "Xcode 14.0")
                setting("developmentRegion", "en")
                setting("hasScannedForEncodings", "0")
                list("knownRegions", listOf("en", "Base"))
                setting("mainGroup", MAIN_GROUP)
                setting("productRefGroup", "$PRODUCTS_GROUP /* Products */", raw = true)
                setting("projectDirPath", "")
                setting("projectRoot", "")
                list("targets", listOf("$TARGET /* ${spec.name} */"))
            }
        }
    }

    private fun Pbxproj.phases(spec: XcodeProjectSpec) {
        val resources = listOfNotNull(
            "$ASSETS_BUILD_FILE /* assets in Resources */",
            if (spec.hasIcon) "$CATALOG_BUILD_FILE /* $ASSET_CATALOG in Resources */" else null,
        )
        section("PBXResourcesBuildPhase") {
            block(RESOURCES_PHASE, "Resources") {
                setting("isa", "PBXResourcesBuildPhase")
                setting("buildActionMask", "2147483647")
                list("files", resources)
                setting("runOnlyForDeploymentPostprocessing", "0")
            }
        }
        section("PBXShellScriptBuildPhase") {
            block(SCRIPT_PHASE, "Copy Kotlin executable") {
                setting("isa", "PBXShellScriptBuildPhase")
                setting("alwaysOutOfDate", "1")
                setting("buildActionMask", "2147483647")
                list("files", emptyList())
                list("inputFileListPaths", emptyList())
                list("inputPaths", listOf(Pbxproj.quote("$(KLYPH_KEXE)")))
                setting("name", "Copy Kotlin executable")
                list("outputFileListPaths", emptyList())
                list("outputPaths", listOf(Pbxproj.quote("$(TARGET_BUILD_DIR)/$(EXECUTABLE_PATH)")))
                setting("runOnlyForDeploymentPostprocessing", "0")
                setting("shellPath", "/bin/sh")
                setting("shellScript", COPY_SCRIPT)
            }
        }
    }

    private fun Pbxproj.configurations(spec: XcodeProjectSpec) {
        section("XCBuildConfiguration") {
            configuration(PROJECT_DEBUG, "Debug", projectSettings(spec, debug = true))
            configuration(PROJECT_RELEASE, "Release", projectSettings(spec, debug = false))
            configuration(TARGET_DEBUG, "Debug", targetSettings(spec, debug = true))
            configuration(TARGET_RELEASE, "Release", targetSettings(spec, debug = false))
        }
        section("XCConfigurationList") {
            configurationList(PROJECT_CONFIGURATIONS, "PBXProject", spec.name, PROJECT_DEBUG, PROJECT_RELEASE)
            configurationList(TARGET_CONFIGURATIONS, "PBXNativeTarget", spec.name, TARGET_DEBUG, TARGET_RELEASE)
        }
    }

    /**
     * The copy script. When the executable is missing it stops with an `error:` line, which
     * Xcode shows in its issue list, ending in the command that links the executable for the
     * SDK and configuration being built (`KLYPH_LINK`, set per SDK like `KLYPH_KEXE`).
     */
    private const val COPY_SCRIPT: String =
        "set -e\n" +
            "if [ ! -f \"\$KLYPH_KEXE\" ]; then\n" +
            "  echo \"error: The \$CONFIGURATION Kotlin executable for \$PLATFORM_NAME is missing (\$KLYPH_KEXE). " +
            "Link it, then build again: cd '\$KLYPH_GRADLE_ROOT' && ./gradlew \$KLYPH_LINK\"\n" +
            "  exit 1\n" +
            "fi\n" +
            "cp \"\$KLYPH_KEXE\" \"\$TARGET_BUILD_DIR/\$EXECUTABLE_PATH\"\n" +
            "chmod 755 \"\$TARGET_BUILD_DIR/\$EXECUTABLE_PATH\"\n"

    private fun projectSettings(spec: XcodeProjectSpec, debug: Boolean): List<Pair<String, String>> = listOfNotNull(
        "ALWAYS_SEARCH_USER_PATHS" to "NO",
        if (spec.hasIcon) "ASSETCATALOG_COMPILER_APPICON_NAME" to "AppIcon" else null,
        "CODE_SIGN_IDENTITY" to "Apple Development",
        // The simulator app needs no team: it is signed to run on this Mac alone.
        "CODE_SIGN_IDENTITY[sdk=iphonesimulator*]" to "-",
        "CODE_SIGN_STYLE" to "Automatic",
        "CURRENT_PROJECT_VERSION" to "1",
        "DEBUG_INFORMATION_FORMAT" to if (debug) "dwarf" else "dwarf-with-dsym",
        spec.teamId?.let { "DEVELOPMENT_TEAM" to it },
        "ENABLE_DEBUG_DYLIB" to "NO",
        "ENABLE_USER_SCRIPT_SANDBOXING" to "NO",
        "EXCLUDED_ARCHS" to "x86_64",
        "GENERATE_INFOPLIST_FILE" to "YES",
        "INFOPLIST_FILE" to "Info.plist",
        "INFOPLIST_KEY_CFBundleDisplayName" to spec.displayName,
        "INFOPLIST_KEY_UIApplicationSupportsIndirectInputEvents" to "YES",
        "INFOPLIST_KEY_UILaunchScreen_Generation" to "YES",
        // iOS refuses an iPad app that may share the screen unless it allows every orientation.
        if (spec.orientation == IosOrientation.ANY) null else "INFOPLIST_KEY_UIRequiresFullScreen" to "YES",
        // Hidden from the launch on; the engine's borderless window keeps it hidden after that.
        "INFOPLIST_KEY_UIStatusBarHidden" to "YES",
        "INFOPLIST_KEY_UISupportedInterfaceOrientations_iPad" to ipadOrientations(spec.orientation),
        "INFOPLIST_KEY_UISupportedInterfaceOrientations_iPhone" to iphoneOrientations(spec.orientation),
        "IPHONEOS_DEPLOYMENT_TARGET" to "15.0",
        "LD_RUNPATH_SEARCH_PATHS" to "$(inherited) @executable_path/Frameworks",
        "MARKETING_VERSION" to spec.marketingVersion,
        if (debug) "ONLY_ACTIVE_ARCH" to "YES" else null,
        "PRODUCT_BUNDLE_IDENTIFIER" to spec.bundleId,
        "SDKROOT" to "iphoneos",
        "SUPPORTED_PLATFORMS" to "iphoneos iphonesimulator",
        "TARGETED_DEVICE_FAMILY" to "1,2",
        if (debug) null else "VALIDATE_PRODUCT" to "YES",
    )

    private fun targetSettings(spec: XcodeProjectSpec, debug: Boolean): List<Pair<String, String>> {
        val kexe = spec.executables
        val link = spec.linkTasks
        return listOf(
            "KLYPH_GRADLE_ROOT" to spec.gradleRoot,
            "KLYPH_KEXE[sdk=iphoneos*]" to if (debug) kexe.debugDevice else kexe.releaseDevice,
            "KLYPH_KEXE[sdk=iphonesimulator*]" to if (debug) kexe.debugSimulator else kexe.releaseSimulator,
            "KLYPH_LINK[sdk=iphoneos*]" to if (debug) link.debugDevice else link.releaseDevice,
            "KLYPH_LINK[sdk=iphonesimulator*]" to if (debug) link.debugSimulator else link.releaseSimulator,
            "PRODUCT_NAME" to spec.name,
        )
    }

    /** The `Info.plist` merged into the generated one: only the keys no build setting can write. */
    val INFO_PLIST: String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
        <plist version="1.0">
        <dict>
        	<key>CADisableMinimumFrameDurationOnPhone</key>
        	<true/>
        </dict>
        </plist>
        """.trimIndent() + "\n"

    /** The `Contents.json` at the top of the asset catalog. */
    val CATALOG_CONTENTS: String =
        """
        {
          "info" : {
            "author" : "xcode",
            "version" : 1
          }
        }
        """.trimIndent() + "\n"

    /** The `Contents.json` of `AppIcon.appiconset`: one 1024 by 1024 image for every size. */
    val APP_ICON_CONTENTS: String =
        """
        {
          "images" : [
            {
              "filename" : "$ICON_FILE",
              "idiom" : "universal",
              "platform" : "ios",
              "size" : "1024x1024"
            }
          ],
          "info" : {
            "author" : "xcode",
            "version" : 1
          }
        }
        """.trimIndent() + "\n"
}
