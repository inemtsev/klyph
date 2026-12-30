plugins {
    id("klyph.native")
    id("klyph.publish")
}

description = "2D physics for klyph: particles, soft bodies, ropes, cloth and rigid bodies, solved with XPBD."

kotlin {
    explicitApi()

    // The whole module is in commonMain, which also builds for the JVM.
    klyphJvm()

    sourceSets {
        commonMain.dependencies {
            api(project(":klyph"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
