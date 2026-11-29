plugins { id("com.eventslooped.klyph") version "1.4.0" }
klyph { entryPoint = "mygame.main" }
kotlin { sourceSets.nativeMain.dependencies { implementation("com.eventslooped.klyph:klyph:1.4.0") } }
