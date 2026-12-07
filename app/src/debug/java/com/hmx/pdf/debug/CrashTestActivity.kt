package com.hmx.pdf.debug

import android.app.Activity
import android.os.Bundle
import com.hmx.pdf.diagnostics.CrashDiagnostics

/**
 * Debug-only fixture for the local crash diagnostics. The class lives in `src/debug` and its
 * manifest entry is in `src/debug/AndroidManifest.xml`, so it never exists in a release APK.
 *
 * Usage from adb:
 *
 * ```
 * adb shell am start -n com.hmx.pdf/.debug.CrashTestActivity --es mode fatal
 * adb shell am start -n com.hmx.pdf/.debug.CrashTestActivity --es mode recoverable
 * ```
 *
 * `fatal` throws on the main thread, so the process-wide handler records the report and the
 * process dies exactly like a real crash; the pending prompt appears on the next launch.
 * `recoverable` records a report without killing the app. The fixture never opens, reads or
 * modifies a user document.
 */
class CrashTestActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent?.getStringExtra(EXTRA_MODE)) {
            MODE_FATAL -> throw IllegalStateException(
                "HMXPDF controlled fatal crash (debug build only)"
            )

            MODE_RECOVERABLE -> {
                CrashDiagnostics.reportRecoverable(
                    this,
                    IllegalStateException("HMXPDF controlled recoverable error (debug build only)"),
                    "debug_crash_test"
                )
                finish()
            }

            else -> finish()
        }
    }

    private companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_FATAL = "fatal"
        const val MODE_RECOVERABLE = "recoverable"
    }
}
