# Rules for the debug instrumentation test APK only.
#
# androidx.test references annotations that are compile-time only and are not
# part of Android: Error Prone's annotations and the JDK annotation-processing
# API they point at. They are never loaded at runtime, so R8 only needs to stop
# treating them as missing classes. Release APKs never include these rules.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.lang.model.**

# The instrumentation runner discovers tests by reflection, and the Compose test rule looks up
# its manifest activity and semantics fixtures at runtime. Debug test APKs are not size-critical,
# so keep the test entry points and their test-only infrastructure explicitly.
-keep class com.hmx.pdf.**Test { *; }
-keep class androidx.test.** { *; }
-keep class androidx.compose.ui.test.** { *; }
