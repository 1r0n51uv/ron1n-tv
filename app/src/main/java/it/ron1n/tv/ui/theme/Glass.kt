package it.ron1n.tv.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/*
 * Il vetro tvOS simulato. Fire OS 8 (API 30) non ha blur dal vivo (RenderEffect da API 31) né shader AGSL
 * (API 33): il vetro è una tinta scura traslucida su uno sfondo già morbido, con la luce in alto, il bordo
 * illuminato e, sulle card a fuoco, il riflesso. Intensità fissa, la più carica (c0n50le: "Liquid").
 */
object Glass {
    val Tint = Color(0xB31E1E1E)
    val TintFocused = Color(0xCC2C2C2E)
    val Sheen = Brush.verticalGradient(
        0f to Color(0x40FFFFFF),
        0.35f to Color(0x10FFFFFF),
        0.6f to Color(0x00FFFFFF),
        1f to Color(0x0CFFFFFF),
    )
    val Rim = Brush.linearGradient(
        0f to Color(0x59FFFFFF),
        0.35f to Color(0x12FFFFFF),
        0.65f to Color(0x08FFFFFF),
        1f to Color(0x33FFFFFF),
        start = Offset.Zero,
        end = Offset.Infinite,
    )
    val RimFocused = Brush.linearGradient(
        0f to Color(0xA6FFFFFF),
        0.4f to Color(0x26FFFFFF),
        1f to Color(0x59FFFFFF),
        start = Offset.Zero,
        end = Offset.Infinite,
    )
    const val FOCUS_SCALE = 1.05f
    const val MAX_TILT_DEG = 6f
}

/**
 * Lo sfondo: scuro, con una luce ambiente morbida. Si disegna una volta in una bitmap piccola (già "sfocata"
 * per natura) e poi si stende a tutto schermo: una sola passata economica per frame invece di tre gradienti
 * radiali a 1080p, che sulla Mali-G52 della TV costavano troppo.
 */
fun Modifier.tvBackdrop(): Modifier = drawWithCache {
    val w = 480
    val h = 270
    val bitmap = ImageBitmap(w, h)
    val canvas = androidx.compose.ui.graphics.Canvas(bitmap)
    val paint = androidx.compose.ui.graphics.Paint()
    val full = androidx.compose.ui.geometry.Rect(0f, 0f, w.toFloat(), h.toFloat())
    paint.color = TvColors.Backdrop
    canvas.drawRect(full, paint)
    paint.shader = null
    listOf(
        // Sfondo nero uniforme, come Nuvio: solo un filo di luce in basso.
        Brush.radialGradient(0f to Color(0x14FFFFFF), 1f to Color.Transparent, center = Offset(w * 0.5f, h * 1.1f), radius = w * 0.7f),
    ).forEach { brush ->
        val p = androidx.compose.ui.graphics.Paint()
        brush.applyTo(androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat()), p, 1f)
        canvas.drawRect(full, p)
    }
    onDrawBehind {
        drawImage(
            image = bitmap,
            dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()),
            filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
        )
    }
}

/** Un pannello di vetro: tinta, luce in alto, bordo illuminato. */
fun Modifier.glass(shape: Shape, focused: Boolean = false, fill: Boolean = true): Modifier = this
    .clip(shape)
    .then(if (fill) Modifier.background(if (focused) Glass.TintFocused else Glass.Tint, shape).background(Glass.Sheen, shape) else Modifier)
    .border(1.dp, if (focused) Glass.RimFocused else Glass.Rim, shape)

@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    corner: Dp = 24.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.glass(RoundedCornerShape(corner)), content = content)
}

/**
 * L'ultima freccia premuta sul telecomando: la card a fuoco si inclina da quella parte e torna dritta,
 * come la parallasse di tvOS che segue il dito sul touchpad.
 */
object DpadSignal {
    private val _dx = mutableIntStateOf(0)
    private val _dy = mutableIntStateOf(0)
    private val _stamp = mutableLongStateOf(0L)
    val dx: Int get() = _dx.intValue
    val dy: Int get() = _dy.intValue
    val stamp: Long get() = _stamp.longValue

    /** Quando è stata premuta l'ultima freccia (uptime in ms). */
    var lastPressAtMs: Long = 0L
        private set

    /** true se il fuoco si è appena mosso per una freccia del telecomando, non da solo. */
    fun pressedRecently(windowMs: Long = 400L): Boolean =
        android.os.SystemClock.uptimeMillis() - lastPressAtMs < windowMs

    fun push(dx: Int, dy: Int) {
        lastPressAtMs = android.os.SystemClock.uptimeMillis()
        _dx.intValue = dx
        _dy.intValue = dy
        _stamp.longValue = _stamp.longValue + 1
    }
}

/**
 * La card tvOS: a fuoco si ingrandisce del 5%, si solleva con l'ombra, si inclina verso la freccia
 * premuta e mostra il riflesso che scorre con l'inclinazione. Tutto in graphicsLayer: niente ricomposizioni
 * mentre anima, per i 2 GB della TV.
 */
@Composable
fun FocusCard(
    modifier: Modifier = Modifier,
    corner: Dp = 16.dp,
    /** false per le copertine: l'immagine copre tutto, il vetro sotto sarebbe solo lavoro in più per la GPU. */
    glassFill: Boolean = true,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) Glass.FOCUS_SCALE else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
        label = "scale",
    )
    val tiltX = remember { Animatable(0f) }
    val tiltY = remember { Animatable(0f) }
    val stamp = DpadSignal.stamp

    LaunchedEffect(stamp, focused) {
        if (!focused) {
            coroutineScope {
                launch { tiltX.animateTo(0f, tween(180)) }
                launch { tiltY.animateTo(0f, tween(180)) }
            }
            return@LaunchedEffect
        }
        // Verso la freccia, poi di nuovo dritta con una molla morbida.
        val toX = -DpadSignal.dy * Glass.MAX_TILT_DEG
        val toY = DpadSignal.dx * Glass.MAX_TILT_DEG
        coroutineScope {
            launch {
                tiltX.animateTo(toX, tween(120))
                tiltX.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow))
            }
            launch {
                tiltY.animateTo(toY, tween(120))
                tiltY.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow))
            }
        }
    }

    val shape = RoundedCornerShape(corner)
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationX = tiltX.value
                rotationY = tiltY.value
                cameraDistance = 14f * density
            }
            .shadow(if (focused) 24.dp else 0.dp, shape, clip = false, ambientColor = Color.Black, spotColor = Color.Black)
            .glass(shape, focused, fill = glassFill)
            .drawWithCache {
                onDrawWithContent {
                    drawContent()
                    if (focused) {
                        // Il riflesso: una lama di luce che si sposta con l'inclinazione.
                        val shift = (tiltY.value - tiltX.value) / Glass.MAX_TILT_DEG
                        val w = size.width
                        val h = size.height
                        // Dentro la forma: un rettangolo uscirebbe dagli angoli arrotondati delle pillole.
                        drawOutline(
                            shape.createOutline(size, layoutDirection, this),
                            Brush.linearGradient(
                                0f to Color(0x40FFFFFF),
                                0.4f to Color(0x0DFFFFFF),
                                0.7f to Color(0x00FFFFFF),
                                start = Offset(w * (0.0f - 0.25f * shift), 0f),
                                end = Offset(w * (0.9f - 0.25f * shift), h),
                            ),
                        )
                    }
                }
            }
            .onKeyEvent { event ->
                val select = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                if (select && event.type == KeyEventType.KeyUp && onClick != null) {
                    onClick()
                    true
                } else {
                    false
                }
            }
            .focusable(interactionSource = interaction),
        contentAlignment = Alignment.Center,
    ) {
        content(focused)
    }
}
