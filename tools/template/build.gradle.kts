plugins { id("com.eventslooped.klyph") version "1.6.0" }
klyph {
    entryPoint = "mygame.main"
    ios {
        bundleId = "com.example.mygame"
    }
}
kotlin { sourceSets.nativeMain.dependencies { implementation("com.eventslooped.klyph:klyph:1.6.0") } }
