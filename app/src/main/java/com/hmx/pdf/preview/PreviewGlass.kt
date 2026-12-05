package com.hmx.pdf.preview

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hmx.pdf.ui.components.GlassSettings
import com.hmx.pdf.ui.components.glassEffects
import com.hmx.pdf.ui.components.glassHighlight
import com.hmx.pdf.ui.components.glassTint
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.RoundedRectangle

/**
 * The preview's adaptive glass state: what the page under the chrome looks like.
 *
 * Artefact measures the *screen behind the window* (a second backdrop pass, plus a screen sampler
 * for menus). HMXPDF's preview owns its pages, so it measures the page bitmap once, in the ViewModel
 * or the card, and this holder carries the answer to every glass surface in the preview. Result:
 * the floating controls turn dark over a white PDF and white over a dark one, without any
 * cross-window sampling and without a second recording of the page every frame.
 *
 * Every surface still samples the preview's *own* backdrop layer (the page as drawn), so blur, the
 * lens rim and the specular highlight are real — only the tint decision is precomputed.
 */
@Stable
class PreviewGlassState internal constructor(initialLight: Boolean) {
    /** True when the page behind the chrome is light, so the glass needs dark ink. */
    var onLight by mutableStateOf(initialLight)
        private set

    /** True once a real page has been measured (before that the theme's guess stands). */
    var measured by mutableStateOf(false)
        private set

    /** The measured luminance of the visible page, 0 … 1. */
    var luminance by mutableStateOf(if (initialLight) 0.9f else 0.15f)
        private set

    fun update(next: Float, isDarkText: Boolean, nowMeasured: Boolean) {
        luminance = next.coerceIn(0f, 1f)
        onLight = isDarkText
        measured = nowMeasured
    }

    /** Ink for words on the glass: dark over a light page, white over a dark one. */
    val ink: Color get() = if (onLight) InkOnLight else Color.White

    /** Secondary ink for the meta line. */
    val inkSoft: Color get() = ink.copy(alpha = 0.66f)

    /** The handle and hairlines. */
    val inkFaint: Color get() = ink.copy(alpha = 0.24f)

    /** The dark hairline glass needs over a near-white page, where a white rim would vanish. */
    val edge: Color
        get() = if (!onLight) Color.Unspecified
        else Color.Black.copy(alpha = (0.10f + 0.10f * (luminance - 0.6f).coerceIn(0f, 1f)))

    companion object {
        val InkOnLight = Color(0xFF15171C)
    }
}

/** Remembered once per card; updated whenever the shown page changes. */
@Composable
fun rememberPreviewGlassState(isDarkTheme: Boolean): PreviewGlassState =
    remember { PreviewGlassState(PreviewGlassTint.fallbackIsLight(isDarkTheme)) }

/**
 * Glass that sits *over the page* and refracts it. [glass] is the preview's own layer: the card's
 * content (page, paper) recorded as a backdrop by `PreviewGlassLayer`. Effects are the app's shared
 * stack (vibrancy → frost → lens) scaled by the user's [com.hmx.pdf.ui.components.GlassStyle].
 */
fun Modifier.previewGlass(
    backdrop: Backdrop,
    glass: PreviewGlassState,
    shape: Shape,
    blur: Dp = 12.dp,
    refractionHeight: Dp = 16.dp,
    refractionAmount: Dp = 24.dp,
    withShadow: Boolean = false,
    shadowRadius: Dp = 26.dp,
    shadowAlpha: Float = 0.22f,
    /** Extra colour laid *into* the glass (not over the content), e.g. the Open button's accent. */
    tint: Color? = null,
    /**
     * A full outline is right for a standalone capsule. An edge-to-edge header must not draw its
     * bottom stroke: that stroke is the dark line at the header/document boundary. Clipping just the
     * bottom of the stroke keeps the top/side glass rim and leaves no separator.
     */
    bottomEdge: Boolean = true
): Modifier = this.drawBackdrop(
    backdrop = backdrop,
    shape = { shape },
    shadow = if (withShadow) {
        { Shadow(radius = shadowRadius, color = Color.Black.copy(alpha = shadowAlpha)) }
    } else {
        null
    },
    effects = {
        glassEffects(
            GlassSettings.style,
            blur.toPx(),
            refractionHeight.toPx(),
            refractionAmount.toPx()
        )
        // Over a light page glass lifts it: less contrast, a touch brighter, so the page behind
        // reads as white glass rather than grey smudge. Dark pages keep their depth.
        if (glass.onLight) {
            colorControls(brightness = 0.06f, contrast = 0.86f)
        }
    },
    highlight = { glassHighlight(GlassSettings.style) },
    onDrawSurface = {
        // A wash that follows the page: milk over a light page, smoke over a dark one. Busy pages
        // (everything HMXPDF previews) need the thicker end so words on the chrome stay legible.
        val wash = if (glass.onLight) Color.White.copy(alpha = 0.62f) else Color.Black.copy(alpha = 0.34f)
        drawRect(wash.glassTint(GlassSettings.style))
        if (tint != null) drawRect(tint.glassTint(GlassSettings.style))
        val edge = glass.edge
        if (edge != Color.Unspecified) {
            val outline = shape.createOutline(size, layoutDirection, this)
            if (bottomEdge) {
                drawOutline(outline, edge, style = Stroke(1.dp.toPx()))
            } else {
                clipRect(bottom = (size.height - 1.dp.toPx()).coerceAtLeast(0f)) {
                    drawOutline(outline, edge, style = Stroke(1.dp.toPx()))
                }
            }
        }
    }
)

/** The same glass for a small round control; keeps the stack identical to the app's buttons. */
fun Modifier.previewGlassCircle(
    backdrop: Backdrop,
    glass: PreviewGlassState,
    withShadow: Boolean = false,
    shadowRadius: Dp = 14.dp,
    shadowAlpha: Float = 0.16f
): Modifier = previewGlass(
    backdrop = backdrop,
    glass = glass,
    shape = CircleShape,
    blur = 6.dp,
    refractionHeight = 12.dp,
    refractionAmount = 24.dp,
    withShadow = withShadow,
    shadowRadius = shadowRadius,
    shadowAlpha = shadowAlpha
)

/** A circular glass control with the app's press feel; no ripple, one haptic through the platform. */
@Composable
fun PreviewGlassButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    backdrop: Backdrop,
    glass: PreviewGlassState,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(size)
            .previewGlassCircle(backdrop, glass, withShadow = true)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .semantics {
                contentDescription = label
                role = Role.Button
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = glass.ink, modifier = Modifier.size(iconSize))
    }
}

/**
 * The single accent action: Open, now a real liquid-glass capsule.
 *
 * The glass samples the preview's own page layer, so the accent tint shifts with the document
 * underneath instead of being a flat blue fill. Ink is adaptive ([PreviewGlassState.ink]): dark over
 * a light page, white over a dark one, which keeps the label readable through the wash. The glass
 * highlight, fine rim and shadow come from the same stack as the header and round controls.
 */
@Composable
fun PreviewOpenButton(
    onClick: () -> Unit,
    label: String,
    accent: Color,
    backdrop: Backdrop,
    glass: PreviewGlassState,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = CircleShape
    Box(
        modifier
            .previewGlass(
                backdrop = backdrop,
                glass = glass,
                shape = shape,
                blur = 10.dp,
                refractionHeight = 14.dp,
                refractionAmount = 22.dp,
                withShadow = true,
                shadowRadius = 18.dp,
                shadowAlpha = 0.16f,
                // A translucent accent laid into the glass, not an opaque fill. The wash beneath
                // still adapts to the page, which is what keeps the button legible on both.
                tint = accent.copy(alpha = if (glass.onLight) 0.42f else 0.30f)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                enabled = enabled,
                onClick = onClick
            )
            .semantics { contentDescription = label; role = Role.Button },
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = glass.ink, modifier = Modifier.size(18.dp))
            }
            androidx.compose.foundation.text.BasicText(
                label,
                style = TextStyle(glass.ink, 15.sp, FontWeight.SemiBold)
            )
        }
    }
}

/**
 * A header/footer band's vertical fade into the page. The band itself is glass; this is the soft
 * edge below it, which keeps a zoomed page from ending against a hard line while it slides under.
 */
fun Modifier.bandFade(glass: PreviewGlassState, atTop: Boolean): Modifier = this.drawWithContent {
    drawContent()
    val fade = 26.dp.toPx()
    val edge = if (glass.onLight) Color.White else Color.Black
    drawRect(
        brush = Brush.verticalGradient(
            colors = if (atTop) listOf(edge.copy(alpha = 0f), Color.Transparent)
            else listOf(Color.Transparent, edge.copy(alpha = 0f)),
            startY = if (atTop) 0f else size.height - fade,
            endY = if (atTop) fade else size.height
        )
    )
}

/**
 * The card's page layer as a glass backdrop: everything drawn here (paper + the clipped, zoomed
 * page) is recorded into [layer] and sampled by [PreviewChrome]. Composed as a sibling *under* the
 * chrome, so the chrome's glass refracts the real page content beneath it — and, because the chrome
 * is a separate layer, the page can never draw over the header or footer.
 */
@Composable
fun PreviewGlassLayer(
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
    above: @Composable BoxScope.(Backdrop) -> Unit
) {
    val layer = rememberLayerBackdrop()
    val combined = rememberCombinedBackdrop(backdrop, layer)
    Box(modifier) {
        Box(
            Modifier.matchParentSize().layerBackdrop(layer),
            content = content
        )
        Box(Modifier.matchParentSize()) { above(combined) }
    }
}

/** Card paper behind the page: a plain, calm surface that the glass can sit on. */
fun previewPaper(isDark: Boolean): Color =
    if (isDark) Color(0xFF111A1F) else Color(0xFFE6ECF4)

/** The card's own shape: continuous corners, concentric with the screen. */
fun previewCardShape(@Suppress("UNUSED_PARAMETER") density: Float): Shape =
    RoundedRectangle(PreviewLayout.CARD_CORNER_DP.dp)
