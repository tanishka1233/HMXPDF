package com.hmx.pdf.ui.screen

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** Clearance under the content for the floating tab bar (64 dp capsule + its 12 dp margins + air). */
internal val TabBarClearance = 84.dp

/**
 * Staggered entrance for a section that **is or contains glass**: opacity only. A glass surface
 * samples the backdrop under the region it covers, so sliding one up re-ran its blur + lens on every
 * frame of the entrance (the old version translated the hero and recents panels 22 dp). All sections
 * read from the same [Transition], so they share a frame clock and only the delay differs.
 */
@Composable
internal fun Transition<Boolean>.glassFade(index: Int): Modifier {
    val alpha by animateFloat(
        transitionSpec = { tween(480, delayMillis = 80 * index, easing = FastOutSlowInEasing) },
        label = "entranceAlpha$index"
    ) { if (it) 1f else 0f }
    return Modifier.graphicsLayer {
        this.alpha = alpha
        // Modulate alpha per draw-op instead of compositing to an offscreen buffer. The glass panels
        // carry a soft `drawBackdrop` shadow that extends BEYOND their bounds; an offscreen layer
        // (the default when alpha < 1) clips that overspill, so the shadow would snap in at full
        // strength the instant alpha reached 1.
        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
    }
}
