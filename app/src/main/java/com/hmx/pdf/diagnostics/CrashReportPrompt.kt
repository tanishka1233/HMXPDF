package com.hmx.pdf.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hmx.pdf.R
import com.hmx.pdf.ui.components.GlassDialog
import com.hmx.pdf.ui.components.GlassDialogAction
import com.hmx.pdf.ui.theme.LiquidGlassColors
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shows the local diagnostic prompt for the most recent pending [CrashReport].
 *
 * The two actions are deliberately exactly `Cancel` and `Send Now`. Neither leaves the device and
 * neither deletes the report: the report is already saved before this prompt is shown. `Cancel`
 * closes the prompt and keeps it in private storage; `Send Now` is the explicit confirmation that
 * the local copy is saved. Removing reports is only possible from Settings (or by the retention
 * limit), so dismissing the prompt can never destroy the only diagnostic copy.
 *
 * Use [backdrop] inside the main liquid-glass host. Quick Preview has no app backdrop, so passing
 * `null` falls back to a platform dialog with the same text and actions.
 */
@Composable
fun CrashReportPromptHost(
    isDarkMode: Boolean,
    backdrop: Backdrop? = null,
    enabled: Boolean = true
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<List<CrashReport>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    val revision by CrashDiagnostics.revision.collectAsState()

    LaunchedEffect(revision) {
        pending = withContext(Dispatchers.IO) { CrashDiagnostics.pending(context) }
        loaded = true
    }

    val report = pending.firstOrNull()
    if (!loaded || !enabled || report == null) return

    // Cancel keeps the local report (only Settings can delete it). Both actions therefore mark the
    // report as seen so it is not offered again on every launch; Send Now is the explicit "saved"
    // confirmation, while Cancel is a quiet dismissal. The acknowledgement is file I/O, so it runs
    // off the UI thread; the prompt closes immediately in both cases.
    val settle: () -> Unit = {
        val fingerprint = report.fingerprint
        pending = pending.drop(1)
        scope.launch(Dispatchers.IO) {
            // The prompt may leave the composition right after the tap; the local acknowledgement
            // must still be written, so it is not cancellable once started.
            withContext(NonCancellable) { CrashDiagnostics.acknowledge(context, fingerprint) }
        }
    }
    val dismiss: () -> Unit = settle
    val sendNow: () -> Unit = settle
    val title = stringResource(R.string.crash_report_title)

    if (backdrop != null) {
        GlassDialog(
            visible = true,
            onDismiss = dismiss,
            backdrop = backdrop,
            title = title,
            dismissOnScrimTap = false,
            actions = {
                GlassDialogAction(
                    stringResource(R.string.crash_report_cancel),
                    onClick = dismiss
                )
                GlassDialogAction(
                    stringResource(R.string.crash_report_send_now),
                    onClick = sendNow,
                    primary = true
                )
            }
        ) {
            CrashReportMessage(report, isDarkMode)
        }
    } else {
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(title) },
            text = { CrashReportMessage(report, isDarkMode) },
            confirmButton = {
                TextButton(onClick = sendNow) {
                    Text(stringResource(R.string.crash_report_send_now))
                }
            },
            dismissButton = {
                TextButton(onClick = dismiss) {
                    Text(stringResource(R.string.crash_report_cancel))
                }
            }
        )
    }
}

@Composable
private fun CrashReportMessage(report: CrashReport, isDarkMode: Boolean) {
    val ink = LiquidGlassColors.text(isDarkMode)
    val sub = LiquidGlassColors.secondary(isDarkMode)
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BasicText(
            if (report.isFatal) {
                stringResource(R.string.crash_report_fatal_body)
            } else {
                stringResource(
                    R.string.crash_report_recoverable_body,
                    report.context?.takeIf { it.isNotBlank() } ?: "HMXPDF"
                )
            },
            style = TextStyle(ink, 14.sp, lineHeight = 20.sp)
        )
        BasicText(
            report.summary,
            style = TextStyle(sub, 12.sp)
        )
        BasicText(
            stringResource(R.string.crash_report_local_only),
            style = TextStyle(sub.copy(alpha = 0.8f), 11.sp, lineHeight = 16.sp)
        )
    }
}
