package com.hmx.pdf.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hmx.pdf.R
import com.kyant.backdrop.Backdrop

/** Fixed-layer floating card: clipped page viewport, fixed glass header, floating Open pill. */
@Composable
internal fun Header(
    state: PreviewState,
    isDark: Boolean,
    glass: PreviewGlassState,
    backdrop: Backdrop,
    closeLabel: String,
    moreLabel: String,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onClose: () -> Unit
) {
    val glyph = glyphFor(state)
    val typeLabel = typeLabelFor(state)
    val sizeLabel = formatPreviewSize(state.sizeBytes)
    Column(
        Modifier.fillMaxWidth()
            .height(PreviewLayout.HEADER_HEIGHT_DP.dp)
            .previewGlass(backdrop, glass, RoundedCornerShape(topStart = PreviewLayout.CARD_CORNER_DP.dp, topEnd = PreviewLayout.CARD_CORNER_DP.dp), blur = 12.dp, bottomEdge = false)
            .pointerInput(Unit) {
                detectVerticalDragGestures(onDragEnd = onDragEnd, onDragCancel = onDragEnd) { change, amount ->
                    change.consume()
                    onDrag(amount)
                }
            }
    ) {
        Box(Modifier.fillMaxWidth().height(17.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.width(38.dp).height(5.dp).clip(CircleShape).background(glass.inkFaint))
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TypeGlyph(glyph.icon, glyph.color, isDark)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(state.name ?: stringResource(R.string.quick_preview_loading), style = TextStyle(glass.ink, 16.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                BasicText(metaLine(state, typeLabel, sizeLabel), style = TextStyle(glass.inkSoft, 12.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(6.dp))
            if (state is PreviewState.Ready) {
                PreviewGlassButton(Icons.Rounded.MoreVert, moreLabel, { onMenuOpenChange(!menuOpen) }, backdrop, glass, size = 40.dp)
                Spacer(Modifier.width(4.dp))
            }
            PreviewGlassButton(Icons.Rounded.Close, closeLabel, onClose, backdrop, glass, size = 40.dp)
        }
    }
}
