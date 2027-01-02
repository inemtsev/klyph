# What libklyphjni looks up by name, which R8 cannot see. An Android app's build finds this file in
# the jar and applies it to a minified build.

# JNI_OnLoad binds every external fun and fails when one is missing, so an unused one stays too.
-keep class klyph.platform.Jni { native <methods>; }

# Called from SDL's audio thread (audio.c) and from SDL's event watch (events.c).
-keep class klyph.platform.AudioCallback { void render(int); }
-keep class klyph.platform.LifecycleWatch { void deliver(int); }
