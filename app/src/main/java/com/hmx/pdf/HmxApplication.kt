package com.hmx.pdf

import android.app.Application
import com.hmx.pdf.diagnostics.CrashDiagnostics

/**
 * Process entry point. Its only job is to install the local crash handler before any Activity is
 * created, so a failure during startup is captured too.
 */
class HmxApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashDiagnostics.install(this)
    }
}
