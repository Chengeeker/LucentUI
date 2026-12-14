package dev.chengeeker.lucent

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.unit.*
import com.kyant.backdrop.Backdrop as KyantBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext

// Popups and sheets have independent window origins. Only sample the host's recorded page.
private class PostMenuSource(
    val layer: GraphicsLayer,
    val background: Color,
    val host: () -> LayoutCoordinates?,
) : KyantBackdrop {
    override val isCoordinatesDependent = true

    fun offset(menu: LayoutCoordinates?): Offset {
        val page = host()?.takeIf { it.isAttached }?.positionOnScreen() ?: return Offset.Unspecified
        val window = menu?.takeIf { it.isAttached }?.positionOnScreen() ?: return Offset.Unspecified
        return if (page.isSpecified && window.isSpecified) page - window else Offset.Unspecified
    }

    fun DrawScope.paint(menu: LayoutCoordinates?) {
        drawRect(background)
        val delta = offset(menu)
        if (delta.isSpecified && !layer.isReleased) translate(delta.x, delta.y) { drawLayer(layer) }
    }

    override fun DrawScope.drawBackdrop(
        density: Density, coordinates: LayoutCoordinates?, layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) = paint(coordinates)
}

@Composable
internal fun postMenuGlass(
    shape: Shape,
    layer: GraphicsLayer?,
    translucent: Boolean,
    host: () -> LayoutCoordinates?,
): Modifier? {
    if (layer == null) return null
    val custom = LocalLucentStyle.current.activeGlass
    val colors = MaterialTheme.colorScheme
    val currentHost by rememberUpdatedState(host)
    val source = remember(layer, colors.background) { PostMenuSource(layer, colors.background) { currentHost() } }
    val tint = (if (colors.surface.luminance() < .5f) Color.Black else Color.White)
        .copy(alpha = if (custom != null || translucent) .56f else .76f)
    val radius = custom?.blur?.dp ?: if (translucent) 6.dp else 2.dp
    if (Build.VERSION.SDK_INT < 33) return Modifier.clip(shape).composed {
        legacyPostMenu(source, tint, radius)
    }
    return Modifier.drawBackdrop(
        backdrop = source, shape = { shape },
        effects = {
            if (custom != null) return@drawBackdrop customOptics(custom)
            blur(radius.toPx())
            lens(24.dp.toPx(), 24.dp.toPx())
        },
        highlight = if (custom != null) null else ({ Highlight.Default.copy(alpha = .35f) }),
        shadow = null,
        onDrawSurface = { drawRect(tint) },
    )
}

@Composable
private fun legacyPostMenu(source: PostMenuSource, tint: Color, radius: Dp): Modifier {
    val sample = rememberGraphicsLayer()
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var position by remember { mutableStateOf(Offset.Unspecified) }
    val location = Modifier.onGloballyPositioned {
        coordinates = it
        position = source.offset(it)
    }
    if (radius == 0.dp) return location.drawWithContent {
        with(source) { paint(coordinates) }
        drawRect(tint)
        drawContent()
    }
    if (Build.VERSION.SDK_INT >= 31) return location.drawWithContent {
        if (position.isSpecified) {
            sample.renderEffect = BlurEffect(radius.toPx(), radius.toPx(), TileMode.Clamp)
            sample.record { with(source) { paint(coordinates) } }
            drawLayer(sample)
        } else drawRect(source.background)
        drawRect(tint)
        drawContent()
    }
    // Read back only a quarter-resolution crop, only while an older device has a menu open.
    val requests = remember(source, radius) { Channel<Int>(Channel.CONFLATED) }
    var image by remember(source, radius) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(requests) {
        for (blurRadius in requests) {
            val snapshot = try {
                sample.toImageBitmap()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                continue
            }
            image = withContext(Dispatchers.Default) {
                val bitmap = snapshot.asAndroidBitmap().copy(android.graphics.Bitmap.Config.ARGB_8888, true)
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                dev.chengeeker.lucent.review.blurPixels(pixels, bitmap.width, bitmap.height, blurRadius)
                bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                bitmap.asImageBitmap()
            }
        }
    }
    val captured = remember(requests) { MenuCrop() }
    return location.drawWithContent {
        val small = IntSize((size.width / 4).toInt().coerceAtLeast(1), (size.height / 4).toInt().coerceAtLeast(1))
        if (position.isSpecified && (captured.offset != position || captured.size != small)) {
            captured.size = small
            captured.offset = position
            sample.record(size = small) {
                scale(.25f, .25f, Offset.Zero) { with(source) { paint(coordinates) } }
            }
            requests.trySend((radius.toPx() / 4).toInt().coerceAtLeast(1))
        }
        drawRect(source.background)
        if (position.isSpecified) image?.let { drawImage(it, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Medium) }
        drawRect(tint)
        drawContent()
    }
}

private class MenuCrop {
    var offset = Offset.Unspecified
    var size = IntSize.Zero
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PostMenuSheet(
    onDismissRequest: () -> Unit,
    glass: Modifier?,
    shape: RoundedCornerShape,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (glass == null) {
        ModalBottomSheet(onDismissRequest, shape = shape, content = content)
        return
    }
    val sheet = rememberModalBottomSheetState()
    val scope = rememberCoroutineScope()
    fun close() {
        scope.launch {
            sheet.hide()
            if (!sheet.isVisible) onDismissRequest()
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismissRequest, sheetState = sheet, shape = shape,
        containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = null, contentWindowInsets = { WindowInsets(0) },
    ) {
        // The outer modifier precedes the slide offset. Keep material, handle and rows together.
        Column(glass.fillMaxWidth().windowInsetsPadding(BottomSheetDefaults.windowInsets)) {
            val partial = sheet.currentValue == SheetValue.PartiallyExpanded
            Box(
                Modifier.align(Alignment.CenterHorizontally)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null,
                        onClickLabel = if (partial) "展开菜单" else "关闭菜单",
                    ) { if (partial) scope.launch { sheet.expand() } else close() }
                    .semantics {
                        dismiss { close(); true }
                        if (partial) expand { scope.launch { sheet.expand() }; true }
                        else if (sheet.hasPartiallyExpandedState) collapse { scope.launch { sheet.partialExpand() }; true }
                    }.minimumInteractiveComponentSize(),
                contentAlignment = Alignment.Center,
            ) { BottomSheetDefaults.DragHandle() }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), content = content)
        }
    }
}

@Composable
internal fun PostDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    glass: Modifier?,
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded, onDismissRequest, modifier = modifier.then(glass ?: Modifier), shape = shape,
        containerColor = if (glass == null) MenuDefaults.containerColor else Color.Transparent,
        shadowElevation = if (glass == null) MenuDefaults.ShadowElevation else 0.dp,
        content = content,
    )
}

@Composable
private fun lucentMenuGlass(shape: RoundedCornerShape): Modifier? {
    val style = LocalLucentStyle.current
    if (!style.glass) return null
    val page = LocalBackdrop.current ?: return null
    return postMenuGlass(shape, page.layer, style.translucent) { page.coordinates }
}

@Composable
fun LucentPostActionSheet(onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    PostMenuSheet(onDismissRequest, lucentMenuGlass(shape), shape, content)
}

@Composable
fun LucentPostDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    PostDropdownMenu(expanded, onDismissRequest, lucentMenuGlass(shape), shape, modifier, content)
}
