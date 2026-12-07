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
import kotlinx.coroutines.withContext

/**
 * Shows the local diagnostic prompt for the oldest pending [CrashReport].
 *
 * The two actions are deliberately exactly `Cancel` and `Send Now`. Neither leaves the device:
 * `Send Now` marks the already-captured report as kept in private storage, and `Cancel` deletes it.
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
    var pending by remember { mutableStateOf<List<CrashReport>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    val revision by CrashDiagnostics.revision.collectAsState()

    LaunchedEffect(revision) {
        pending = withContext(Dispatchers.IO) { CrashDiagnostics.pending(context) }
        loaded = true
    }

    val report = pending.firstOrNull()
    if (!loaded || !enabled || report == null) return

    val dismiss: () -> Unit = {
        CrashDiagnostics.discard(context, report.fingerprint)
        pending = pending.drop(1)
    }
    val sendNow: () -> Unit = {
        CrashDiagnostics.acknowledge(context, report.fingerprint)
        pending = pending.drop(1)
    }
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
