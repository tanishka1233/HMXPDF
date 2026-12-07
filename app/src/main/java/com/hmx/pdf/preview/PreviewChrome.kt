package com.hmx.pdf.preview

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hmx.pdf.R
import com.kyant.backdrop.Backdrop

/** Fixed-layer floating card: clipped page viewport, fixed glass header, floating Open pill. */
@Composable
internal fun PreviewMenu(
    backdrop: Backdrop,
    glass: PreviewGlassState,
    modifier: Modifier = Modifier,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onOpenWith: () -> Unit
) {
    val menuShape = RoundedCornerShape(20.dp)
    Column(
        modifier.width(PreviewLayout.MENU_WIDTH_DP.dp)
            .previewGlass(backdrop, glass, menuShape, blur = 16.dp, refractionHeight = 14.dp, refractionAmount = 20.dp)
            .clip(menuShape)
            .padding(vertical = 6.dp)
    ) {
        MenuRow(Icons.Rounded.Share, stringResource(R.string.quick_preview_share), glass.ink, onShare)
        MenuRow(Icons.Rounded.Download, stringResource(R.string.quick_preview_save_downloads), glass.ink, onSave)
        MenuRow(Icons.Rounded.OpenInNew, stringResource(R.string.quick_preview_open_with), glass.ink, onOpenWith)
    }
}

/**
 * The single Open action: a liquid-glass capsule floating over the page near the bottom. It is not
 * a footer band, so document content stays visible through and around it. Position and click path
 * are unchanged; only the surface moved from a flat accent fill to the shared glass stack.
 */
@Composable
internal fun FloatingOpenAction(
    backdrop: Backdrop,
    glass: PreviewGlassState,
    accent: Color,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    PreviewOpenButton(
        onClick = onOpen,
        label = stringResource(R.string.quick_preview_open),
        accent = accent,
        backdrop = backdrop,
        glass = glass,
        modifier = modifier
            .height(PreviewLayout.FLOATING_ACTION_HEIGHT_DP.dp)
            .widthIn(min = 132.dp),
        icon = Icons.Rounded.OpenInNew
    )
}

@Composable
private fun MenuRow(icon: ImageVector, text: String, ink: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(48.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, null, tint = ink.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
        BasicText(text, style = TextStyle(ink, 14.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
