package com.starwish.teleprompter.ui

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow

// Sample only the static artwork behind the editor. Never record the text or the lenses themselves.
@Composable
internal fun StudioCanvas(paper: Color, content: @Composable (Backdrop?) -> Unit) {
    val source = if (Build.VERSION.SDK_INT >= 31 && !LocalInspectionMode.current) rememberLayerBackdrop() else null
    Box(Modifier.fillMaxSize()) {
        val background = if (source == null) Modifier else Modifier.layerBackdrop(source)
        Box(background.matchParentSize().background(paper).drawWithCache {
            val frost = Brush.radialGradient(listOf(Color(IcePalette.MIST), Color.Transparent),
                Offset(size.width * .05f, size.height * .04f), size.width * .85f)
            val blue = Brush.radialGradient(listOf(Color(0xFFC8DFF4), Color.Transparent),
                Offset(size.width, size.height * .92f), size.width * .85f)
            val tide = Brush.radialGradient(listOf(Color(IcePalette.ICE), Color(IcePalette.MIST).copy(alpha = .65f), Color.Transparent),
                Offset(size.width * .24f, size.height - 30.dp.toPx()), 165.dp.toPx())
            onDrawBehind { drawRect(frost); drawRect(blue); drawRect(tide) }
        })
        content(source)
    }
}

private val capsule = RoundedCornerShape(50)
private val pearl = Brush.verticalGradient(listOf(Color(0xCFFFFFFF), Color(0x70FFFFFF), Color(0xA8F6FBFF)))
private val ice = Brush.verticalGradient(listOf(
    Color(IcePalette.SNOW).copy(alpha = .82f), Color(IcePalette.ICE).copy(alpha = .93f), Color(0xE99FCEEE)
))

internal fun Modifier.studioLens(source: Backdrop?, primary: Boolean = false): Modifier {
    val wash = if (primary) ice else pearl
    if (source == null) return background(wash, capsule).border(1.dp, Color(0xB0FFFFFF), capsule)
    return drawBackdrop(
        backdrop = source,
        shape = { capsule },
        effects = {
            vibrancy()
            blur(3.dp.toPx())
            lens(13.dp.toPx(), 18.dp.toPx(), depthEffect = true)
        },
        highlight = { Highlight(width = 1.dp) },
        shadow = { Shadow(radius = 7.dp, color = Color(0x33234768)) },
        innerShadow = { InnerShadow(radius = 3.dp, color = Color(0x22103962)) },
        onDrawSurface = { drawRect(wash) }
    )
}

@Composable
internal fun Modifier.pressFeedback(interactions: MutableInteractionSource): Modifier {
    val pressed by interactions.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .965f else 1f,
        spring(dampingRatio = .75f, stiffness = 650f), label = "按压")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}
