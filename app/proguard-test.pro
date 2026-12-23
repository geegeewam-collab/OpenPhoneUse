# Only for the emulator job (-PtestRelease): the test runs inside the shrunk app and uses these from it.
-dontobfuscate
-keep class androidx.tracing.** { *; }
-keep class androidx.concurrent.** { *; }
-keep class com.google.common.util.concurrent.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
