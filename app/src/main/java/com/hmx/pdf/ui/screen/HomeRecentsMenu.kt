package com.hmx.pdf.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import com.hmx.pdf.R
import com.hmx.pdf.ui.components.GlassCapsuleMenu
import com.hmx.pdf.ui.components.GlassMenuAction
import com.hmx.pdf.utils.DocKind

/**
 * The recents category menu. Its own composable so the open/close spring — read every frame —
 * recomposes only this overlay, not the whole Home screen and its list.
 */
@Composable
internal fun RecentsFilterMenu(
    open: Boolean,
    anchorY: Float,
    selected: DocKind?,
    accent: Color,
    isLight: Boolean,
    backdrop: com.kyant.backdrop.Backdrop,
    uiSensor: com.hmx.pdf.ui.utils.UISensor,
    onSelect: (DocKind?) -> Unit,
    onDismiss: () -> Unit
) {
    val filterTransition = updateTransition(open, label = "recentsFilterMenu")
    val filterProgress by filterTransition.animateFloat(
        transitionSpec = { spring(dampingRatio = 0.82f, stiffness = 220f) },
        label = "filterProgress"
    ) { if (it) 1f else 0f }
    val density = LocalDensity.current.density

    AnimatedVisibility(
        visible = open,
        enter = fadeIn(animationSpec = spring(stiffness = Spring.StiffnessHigh)),
        exit = fadeOut(animationSpec = spring(stiffness = Spring.StiffnessHigh))
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.TopCenter
        ) {
            val neutral = if (isLight) Color(0xFF8E8E93) else Color(0xFF636366)
            // Labels resolved up front: `stringResource` is @Composable, so it can't be called
            // from inside a plain local helper.
            val categories = listOf(
                Triple(null as DocKind?, Icons.Rounded.Apps, stringResource(R.string.recents_filter_all)) to accent,
                Triple(DocKind.Pdf, Icons.Rounded.PictureAsPdf, stringResource(R.string.recents_filter_pdf)) to Color(0xFFE53935),
                Triple(DocKind.Word, Icons.Rounded.Description, stringResource(R.string.recents_filter_word)) to Color(0xFF2B579A),
                Triple(DocKind.Excel, Icons.Rounded.GridOn, stringResource(R.string.recents_filter_excel)) to Color(0xFF217346),
                Triple(DocKind.Ppt, Icons.Rounded.Slideshow, stringResource(R.string.recents_filter_ppt)) to Color(0xFFD24726),
                Triple(DocKind.Image, Icons.Rounded.Image, stringResource(R.string.recents_filter_image)) to Color(0xFF7E57C2)
            )

            GlassCapsuleMenu(
                actions = categories.map { (spec, tint) ->
                    val (kind, icon, label) = spec
                    GlassMenuAction(
                        icon,
                        label,
                        // The active category is the only one that carries its colour —
                        // selection reads at a glance without a chip row.
                        if (selected == kind) tint else neutral
                    ) { onSelect(kind) }
                },
                backdrop = backdrop,
                uiSensor = uiSensor,
                progress = filterProgress,
                modifier = Modifier
                    .offset { IntOffset(0, (anchorY + 8f * density).toInt()) }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { /* Consume inner taps */ }
            )
        }
    }
}
