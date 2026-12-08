package dev.chengeeker.lucent.demo

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import dev.chengeeker.lucent.LocalLucentStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun rememberFeedImmersion(list: LazyListState, enabled: Boolean): FeedImmersion? {
    if (!enabled) return null
    val scope = rememberCoroutineScope()
    val distance = with(LocalDensity.current) { 72.dp.toPx() }
    val animate = LocalLucentStyle.current.motion
    val immersion = remember(list, distance, animate, scope) {
        FeedImmersion(list, distance, scope, animate)
    }
    LaunchedEffect(immersion) {
        snapshotFlow { list.canScrollBackward }.collect { if (!it) immersion.reveal() }
    }
    DisposableEffect(immersion) { onDispose { immersion.reveal() } }
    return immersion
}

internal class FeedImmersion(
    private val list: LazyListState,
    private val distancePx: Float,
    private val scope: CoroutineScope,
    private val animateSettle: Boolean,
) : NestedScrollConnection {
    private val hidden = mutableFloatStateOf(0f)
    private var target = 0f
    private var settle: Job? = null
    private val fraction: Float get() = if (list.canScrollBackward) hidden.floatValue else 0f

    fun reveal() {
        settle?.cancel()
        hidden.floatValue = 0f
        target = 0f
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && available.y != 0f) settle?.cancel()
        return Offset.Zero
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && consumed.y != 0f) {
            target = if (consumed.y < 0f) 1f else 0f
            hidden.floatValue = (fraction - consumed.y / distancePx).coerceIn(0f, 1f)
        }
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        settle?.cancel()
        if (fraction != target) {
            val destination = target
            if (animateSettle) settle = scope.launch {
                animate(fraction, destination, animationSpec = tween(180)) { value, _ ->
                    hidden.floatValue = value
                }
            } else hidden.floatValue = destination
        }
        return Velocity.Zero
    }

    fun slide(top: Boolean): Modifier = Modifier.layout { measurable, constraints ->
        val bar = measurable.measure(constraints)
        val travel = if (top) -bar.height else bar.height + 20.dp.roundToPx()
        layout(bar.width, bar.height) { bar.placeRelative(0, (fraction * travel).roundToInt()) }
    }.semantics { if (fraction == 1f) hideFromAccessibility() }
}
