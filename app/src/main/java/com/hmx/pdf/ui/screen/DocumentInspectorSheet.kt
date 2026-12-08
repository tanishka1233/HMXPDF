package com.hmx.pdf.ui.screen

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicText
import com.hmx.pdf.R
import com.hmx.pdf.ui.components.GlassBottomSheet
import com.hmx.pdf.ui.components.GlassDialogField
import com.hmx.pdf.ui.theme.LiquidGlassColors
import com.hmx.pdf.ui.theme.LocalIsDarkMode
import com.hmx.pdf.ui.viewmodel.DocumentInspectorState
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.pdfcore.accessibility.AccessibilitySeverity
import com.kyant.pdfcore.signature.PdfSignatureOverall
import java.text.DateFormat
import java.util.Date

/**
 * Liquid Glass bottom sheet for document-level tools that are not annotations: existing digital
 * signatures, an accessibility report with safe metadata fixes, and true text redaction.
 *
 * It never renders a redaction result until [PdfRedactor][com.kyant.pdfcore.redact.PdfRedactor]
 * has verified the saved bytes, and it never claims a signature is trusted just because the
 * cryptography checks out.
 */
@Composable
internal fun DocumentInspectorSheet(
    state: DocumentInspectorState,
    backdrop: LayerBackdrop,
    onDismiss: () -> Unit,
    onFixAccessibility: (String, String) -> Unit,
    onFindRedaction: (String) -> Unit,
    onToggleMatch: (Int) -> Unit,
    onSelectAll: (Boolean) -> Unit,
    onRedact: () -> Unit,
    onOpenCopy: (Uri) -> Unit
) {
    val isDark = LocalIsDarkMode.current
    val ink = LiquidGlassColors.text(isDark)
    val soft = LiquidGlassColors.secondary(isDark)
    var tab by remember { mutableIntStateOf(0) }

    GlassBottomSheet(visible = state.visible, onDismiss = onDismiss, backdrop = backdrop) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            BasicText(
                stringResource(R.string.inspector_title),
                style = TextStyle(ink, 20.sp, FontWeight.SemiBold)
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TabPill(stringResource(R.string.inspector_tab_signatures), tab == 0, ink) { tab = 0 }
                TabPill(stringResource(R.string.inspector_tab_accessibility), tab == 1, ink) { tab = 1 }
                TabPill(stringResource(R.string.inspector_tab_redaction), tab == 2, ink) { tab = 2 }
            }
            Spacer(Modifier.height(10.dp))

            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (state.busy && state.signatures == null && state.accessibility == null) {
                    Label(stringResource(R.string.inspector_checking), soft)
                } else {
                    when (tab) {
                        0 -> SignatureTab(state, ink, soft)
                        1 -> AccessibilityTab(state, ink, soft, onFixAccessibility)
                        else -> RedactionTab(state, ink, soft, onFindRedaction, onToggleMatch, onSelectAll, onRedact)
                    }
                }

                state.error?.let {
                    Spacer(Modifier.height(10.dp))
                    Label(it, LiquidGlassColors.Red)
                }
                state.message?.let {
                    Spacer(Modifier.height(10.dp))
                    Label(it, LiquidGlassColors.Green)
                }
                state.outputUri?.let { uri ->
                    Spacer(Modifier.height(8.dp))
                    ActionPill(stringResource(R.string.inspector_open_copy), enabled = true, accent = true) {
                        onOpenCopy(uri)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun SignatureTab(state: DocumentInspectorState, ink: Color, soft: Color) {
    val report = state.signatures
    if (report == null) {
        Label(stringResource(R.string.inspector_checking), soft)
        return
    }
    report.error?.let { Label(it, LiquidGlassColors.Red); return }
    if (!report.signed || report.signatures.isEmpty()) {
        Label(stringResource(R.string.inspector_signatures_none), soft)
        return
    }
    report.signatures.forEach { signature ->
        val (label, color) = when (signature.overall) {
            PdfSignatureOverall.VALID_TRUSTED -> stringResource(R.string.inspector_signature_valid_trusted) to LiquidGlassColors.Green
            PdfSignatureOverall.VALID_UNTRUSTED -> stringResource(R.string.inspector_signature_valid_untrusted) to LiquidGlassColors.Orange
            PdfSignatureOverall.INVALID -> stringResource(R.string.inspector_signature_invalid) to LiquidGlassColors.Red
            PdfSignatureOverall.EXPIRED -> stringResource(R.string.inspector_signature_expired) to LiquidGlassColors.Orange
            PdfSignatureOverall.REVOKED -> stringResource(R.string.inspector_signature_revoked) to LiquidGlassColors.Red
            PdfSignatureOverall.UNKNOWN -> stringResource(R.string.inspector_signature_unknown) to soft
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(ink.copy(alpha = 0.05f))
                .padding(12.dp)
        ) {
            Label(label, color, bold = true)
            signature.signerName?.let {
                Spacer(Modifier.height(4.dp))
                Label(stringResource(R.string.inspector_signature_signed_by, it), ink)
            }
            signature.signingTime?.let {
                Spacer(Modifier.height(2.dp))
                Label(
                    stringResource(
                        R.string.inspector_signature_time,
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))
                    ),
                    soft
                )
            }
            if (!signature.coversWholeDocument) {
                Spacer(Modifier.height(4.dp))
                Label(stringResource(R.string.inspector_signature_covers_earlier), LiquidGlassColors.Orange)
            }
            signature.warnings.forEach {
                Spacer(Modifier.height(2.dp))
                Label("• $it", soft)
            }
        }
    }
}

@Composable
private fun AccessibilityTab(
    state: DocumentInspectorState,
    ink: Color,
    soft: Color,
    onFix: (String, String) -> Unit
) {
    val report = state.accessibility
    if (report == null) {
        Label(stringResource(R.string.inspector_checking), soft)
        return
    }
    report.error?.let { Label(it, LiquidGlassColors.Red); return }

    var title by remember(report.documentTitle) { mutableStateOf(report.documentTitle.orEmpty()) }
    var language by remember(report.language) { mutableStateOf(report.language ?: "en-US") }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(
            if (report.isTagged) stringResource(R.string.inspector_tagged) else stringResource(R.string.inspector_not_tagged),
            if (report.isTagged) LiquidGlassColors.Green else LiquidGlassColors.Orange,
            bold = true
        )
        Spacer(Modifier.width(8.dp))
        Label(
            report.language?.let { stringResource(R.string.inspector_language_value, it) }
                ?: stringResource(R.string.inspector_language_missing),
            soft
        )
    }
    Spacer(Modifier.height(8.dp))
    Label(stringResource(R.string.inspector_issue_count, report.issueCount), ink, bold = true)
    Spacer(Modifier.height(6.dp))

    report.findings.take(14).forEach { finding ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            Icon(
                if (finding.severity == AccessibilitySeverity.CRITICAL) Icons.Rounded.ErrorOutline
                else Icons.Rounded.WarningAmber,
                null,
                Modifier.size(16.dp).padding(top = 2.dp),
                if (finding.severity == AccessibilitySeverity.CRITICAL) LiquidGlassColors.Red
                else if (finding.severity == AccessibilitySeverity.SERIOUS) LiquidGlassColors.Orange
                else soft
            )
            Spacer(Modifier.width(8.dp))
            Column {
                if (finding.pageIndex != null) {
                    Label(stringResource(R.string.inspector_page_n, finding.pageIndex + 1), soft)
                }
                Label(finding.message, ink)
            }
        }
    }
    if (report.findings.size > 14) {
        Label("+${report.findings.size - 14}", soft)
    }

    Spacer(Modifier.height(12.dp))
    GlassDialogField(
        value = title,
        onValueChange = { title = it },
        modifier = Modifier.fillMaxWidth(),
        placeholder = stringResource(R.string.inspector_fix_title_hint)
    )
    Spacer(Modifier.height(8.dp))
    GlassDialogField(
        value = language,
        onValueChange = { language = it },
        modifier = Modifier.fillMaxWidth(),
        placeholder = stringResource(R.string.inspector_fix_language_hint)
    )
    Spacer(Modifier.height(8.dp))
    ActionPill(stringResource(R.string.inspector_fix_action), enabled = !state.busy, accent = true) {
        onFix(title, language)
    }
}

@Composable
private fun RedactionTab(
    state: DocumentInspectorState,
    ink: Color,
    soft: Color,
    onFind: (String) -> Unit,
    onToggle: (Int) -> Unit,
    onSelectAll: (Boolean) -> Unit,
    onRedact: () -> Unit
) {
    var query by remember { mutableStateOf(state.redactionQuery) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        GlassDialogField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.weight(1f),
            placeholder = stringResource(R.string.inspector_redact_hint)
        )
        Spacer(Modifier.width(8.dp))
        ActionPill(stringResource(R.string.inspector_redact_search), enabled = query.isNotBlank() && !state.searching) {
            onFind(query)
        }
    }
    Spacer(Modifier.height(8.dp))
    when {
        state.searching -> Label(stringResource(R.string.inspector_checking), soft)
        state.redactionMatches.isEmpty() && state.redactionQuery.isNotBlank() ->
            Label(stringResource(R.string.inspector_no_matches), soft)
        state.redactionMatches.isNotEmpty() -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(stringResource(R.string.inspector_redact_matches, state.redactionMatches.size), ink, bold = true)
                Spacer(Modifier.width(10.dp))
                ActionPill(stringResource(R.string.inspector_select_all), enabled = true) { onSelectAll(true) }
                Spacer(Modifier.width(6.dp))
                ActionPill(stringResource(R.string.inspector_select_none), enabled = true) { onSelectAll(false) }
            }
            Spacer(Modifier.height(4.dp))
            state.redactionMatches.forEachIndexed { index, match ->
                val selected = index in state.selectedRedaction
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onToggle(index) }
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        null,
                        Modifier.size(18.dp),
                        if (selected) LiquidGlassColors.Blue else soft
                    )
                    Spacer(Modifier.width(8.dp))
                    Label(stringResource(R.string.inspector_page_n, match.pageIndex + 1), ink)
                }
            }
            Spacer(Modifier.height(8.dp))
            ActionPill(
                stringResource(R.string.inspector_redact_action),
                enabled = state.selectedRedaction.isNotEmpty() && !state.redacting,
                accent = true
            ) { onRedact() }
        }
    }
    Spacer(Modifier.height(8.dp))
    Label(stringResource(R.string.inspector_metadata_note), soft)
}

@Composable
private fun TabPill(text: String, selected: Boolean, ink: Color, onClick: () -> Unit) {
    val bg = if (selected) LiquidGlassColors.Blue else ink.copy(alpha = 0.06f)
    val fg = if (selected) Color.White else ink
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        BasicText(text, style = TextStyle(fg, 13.sp, FontWeight.Medium))
    }
}

@Composable
private fun ActionPill(text: String, enabled: Boolean, accent: Boolean = false, onClick: () -> Unit) {
    val ink = LiquidGlassColors.text(LocalIsDarkMode.current)
    val bg = if (accent) LiquidGlassColors.Blue else ink.copy(alpha = 0.08f)
    val fg = if (accent) Color.White else ink
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (enabled) bg else bg.copy(alpha = 0.4f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        BasicText(text, style = TextStyle(fg.copy(alpha = if (enabled) 1f else 0.5f), 13.sp, FontWeight.Medium))
    }
}

@Composable
private fun Label(text: String, color: Color, bold: Boolean = false) {
    BasicText(
        text,
        style = TextStyle(color, 12.sp, lineHeight = 16.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal)
    )
}
