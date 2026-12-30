// Adapted from Review, Copyright 2026 Chengeeker, MIT.
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package dev.chengeeker.lucent.review

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.Build
import android.widget.ImageView
import coil.compose.SubcomposeAsyncImageContent
import androidx.core.graphics.drawable.toBitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material3.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import dev.chengeeker.lucent.LucentVideo
import dev.chengeeker.lucent.VideoSource
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sign
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified

val LocalGalleryOpenFrom = staticCompositionLocalOf<((List<GalleryMedia>, Int, Map<Int, GalleryOrigin>) -> Unit)?> { null }
internal fun GalleryMedia.galleryPreviewUrl(): String = (if (long || (width > 0 && height.toFloat() / width > 2f)) url else preview.ifBlank { url })
    .let { if (gif) it else it }
internal fun galleryDoubleTapScale(scale: Float, long: Boolean): Float = when {
    scale <= 1.01f -> if (long) 3.5f else 2.5f
    scale <= 3.6f -> 6f
    else -> 1f
}

private val galleryCurve = CubicBezierEasing(.215f, .61f, .355f, 1f)

@Composable
fun ReviewGallery(media: List<GalleryMedia>, start: Int, sources: Map<Int, GalleryOrigin> = emptyMap(), onClose: () -> Unit,
    saving: Boolean = false, originalLoader: GalleryOriginalLoader? = null, onSave: (GalleryMedia) -> Unit) {
    require(media.isNotEmpty())
    val initial = start.coerceIn(media.indices)
    val pager = rememberPagerState(initial) { media.size }
    val scope = rememberCoroutineScope()
    val origin = remember { sources[initial] }
    val openingAnchor = remember { origin?.anchor() }
    val openingImage = remember { origin?.bitmap?.takeUnless(Bitmap::isRecycled) }
    val motion = remember { GalleryOpeningMotion(scope, if (openingAnchor != null && openingImage != null) 0f else 1f) }
    var flight by remember { mutableStateOf<GalleryFlight?>(null) }
    var returnGeneration by remember { mutableIntStateOf(0) }
    var viewport by remember { mutableStateOf(Rect.Zero) }
    val pagePlanes = remember { mutableMapOf<Int, () -> GalleryPlane?>() }
    val closing = motion.returning
    val preparingFlight = openingAnchor != null && openingImage != null && motion.position == 0f && !closing
    var prewarmingClose by remember { mutableStateOf(false) }
    val morphing = !prewarmingClose && (preparingFlight || (flight != null && (motion.position < 1f || closing)))
    var dragFraction by remember { mutableFloatStateOf(0f) }
    fun scrimAlpha() = motion.position * (1f - dragFraction).coerceIn(0f, 1f)
    DisposableEffect(flight) {
        val active = flight
        val source = active?.source
        val page = source?.page
        val hosted = if (active != null && page != null) {
            GalleryBackdropFlight(active, scrimAlpha = { scrimAlpha() }, position = { motion.position })
        } else null
        if (active != null) {
            active.source.retainedHeight = active.anchor.retainedHeight
            active.source.covered = true
            if (page != null && hosted != null) page.galleryFlight = hosted
        }
        onDispose {
            source?.covered = false
            if (page != null && page.galleryFlight === hosted) page.galleryFlight = null
        }
    }
    LaunchedEffect(motion.position == 1f, closing) {
        if (motion.position == 1f && !closing) {
            withFrameNanos {}
            if (!motion.returning && motion.position == 1f) flight = null
        }
    }
    fun close() {
        if (motion.returning || prewarmingClose) return
        val wasOpen = flight == null || motion.position >= 1f
        if (wasOpen) {
            val page = pager.currentPage
            val source = sources[page]
            val anchor = source?.anchor()
            val plane = pagePlanes[page]?.invoke()
            flight = if (source != null && anchor != null && plane != null) GalleryFlight(source, anchor, plane) else null
            pager.requestScrollToPage(page)
        }
        val generation = ++returnGeneration
        val startReturn: () -> Unit = {
            motion.returnToSource {
                flight?.source?.covered = false
                scope.launch {
                    withFrameNanos {}
                    snapshotFlow { !motion.holdingGesture || !motion.returning || generation != returnGeneration }.first { it }
                    if (motion.returning && generation == returnGeneration) onClose()
                }
            }
        }
        if (wasOpen && flight?.source?.page != null) {
            prewarmingClose = true
            scope.launch {
                withFrameNanos {}
                withFrameNanos {}
                prewarmingClose = false
                startReturn()
            }
        } else {
            startReturn()
        }
    }
    @Composable fun Content(inDialog: Boolean) {
        val pulse = reviewPulse()
        val item = media[pager.currentPage]
        val context = LocalContext.current
        var zoomed by remember { mutableStateOf(false) }
        var dragY by remember(pager.currentPage) { mutableFloatStateOf(0f) }
        LaunchedEffect(pager.currentPage) { dragFraction = 0f }
        val dragSourcePage = if (!morphing && !closing) sources[pager.currentPage]?.page else null
        DisposableEffect(dragSourcePage) {
            val getter: () -> Float = { (1f - dragFraction).coerceIn(0f, 1f) }
            if (dragSourcePage != null) dragSourcePage.galleryDragScrim = getter
            onDispose {
                if (dragSourcePage != null && dragSourcePage.galleryDragScrim === getter) {
                    dragSourcePage.galleryDragScrim = null
                }
            }
        }

        var showControls by remember { mutableStateOf(true) }
        var currentOriginalState by remember { mutableStateOf<GalleryHiResState?>(null) }
        var videoControlsHeight by remember { mutableIntStateOf(0) }
        val thumbnails = rememberLazyListState(pager.currentPage)
        val mainDragging by pager.interactionSource.collectIsDraggedAsState()
        val stripDragging by thumbnails.interactionSource.collectIsDraggedAsState()
        var committedPage by remember(pager) { mutableIntStateOf(pager.currentPage) }
        var readyPage by remember(pager) { mutableStateOf<Int?>(null) }
        fun centeredPage() = galleryPlaybackCandidate(
            page = pager.currentPage,
            settledPage = pager.settledPage,
            offset = pager.currentPageOffsetFraction,
            moving = mainDragging || pager.isScrollInProgress || stripDragging || thumbnails.isScrollInProgress,
        )
        val center by remember(pager, thumbnails) { derivedStateOf { centeredPage() } }
        LaunchedEffect(pager, thumbnails) {
            snapshotFlow { centeredPage() }.collectLatest { candidate ->
                readyPage = null
                if (candidate != null) {
                    // The strip can briefly report idle between releasing the finger and starting its fling.
                    delay(120)
                    if (centeredPage() == candidate) {
                        committedPage = candidate
                        readyPage = candidate
                    }
                }
            }
        }
        val pageReady = readyPage != null && readyPage == center
        val layoutPage = committedPage.coerceIn(media.indices)
        val layoutItem = media[layoutPage]

        val density = LocalDensity.current
        val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val view = LocalView.current
        val window = if (inDialog) (view.parent as? DialogWindowProvider)?.window else LocalActivity.current?.window
        DisposableEffect(window, inDialog) {
            if (inDialog) window?.apply {
                setWindowAnimations(0)
                setDimAmount(0f)
                setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
                androidx.core.view.WindowCompat.setDecorFitsSystemWindows(this, false)
                androidx.core.view.WindowCompat.getInsetsController(this, view).apply { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
            }
            val bars = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
            val lightStatus = bars?.isAppearanceLightStatusBars
            val lightNavigation = bars?.isAppearanceLightNavigationBars
            bars?.apply { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
            val status = androidx.core.view.WindowInsetsCompat.Type.statusBars()
            onDispose {
                if (!inDialog) bars?.apply {
                    show(status)
                    isAppearanceLightStatusBars = lightStatus ?: false
                    isAppearanceLightNavigationBars = lightNavigation ?: false
                }
            }
        }
        LaunchedEffect(window, showControls) {
            window?.let {
                val bars = androidx.core.view.WindowCompat.getInsetsController(it, view)
                val status = androidx.core.view.WindowInsetsCompat.Type.statusBars()
                if (showControls) bars.show(status) else bars.hide(status)
            }
        }
        val hasHdr = item.hdr
        var hdrActive by remember(window) { mutableStateOf(false) }
        LaunchedEffect(hasHdr, motion.position == 1f, closing) {
            if (!hasHdr) hdrActive = false
            else if (motion.position == 1f && !closing) hdrActive = true
        }
        DisposableEffect(window, hdrActive) {
            val original = window?.colorMode
            val changed = Build.VERSION.SDK_INT >= 34 && hdrActive && view.display?.isHdr == true && original != ActivityInfo.COLOR_MODE_HDR
            if (changed) {
                window?.colorMode = ActivityInfo.COLOR_MODE_HDR
                if (Build.VERSION.SDK_INT >= 35) window?.setDesiredHdrHeadroom(0f)
            }
            onDispose { if (changed && original != null) window?.colorMode = original }
        }
        BackHandler { close() }
        fun save(target: GalleryMedia) = onSave(target)
        val mediaLayer = androidx.compose.ui.graphics.rememberGraphicsLayer()
        val mediaBackdrop = remember(mediaLayer) { ReviewBackdrop(mediaLayer) }
        CompositionLocalProvider(LocalBackdrop provides mediaBackdrop) {
        val activeFlight = flight
        val hostPage = if (morphing && activeFlight != null) activeFlight.source.page?.takeIf { it.screenOrigin.isSpecified } else null
        val hostPaneBounds = hostPage?.boundsOnScreen()
        val hostedFlight = hostPage != null && hostPaneBounds != null
        val splitOverflow = hostedFlight && !viewport.isEmpty && (
            hostPaneBounds.left > viewport.left + 1f || hostPaneBounds.right < viewport.right - 1f ||
            hostPaneBounds.top > viewport.top + 1f || hostPaneBounds.bottom < viewport.bottom - 1f
        )
        Box(Modifier.fillMaxSize().onGloballyPositioned { coordinates ->
            val position = coordinates.positionOnScreen()
            if (!position.isSpecified) return@onGloballyPositioned
            viewport = Rect(position, Size(coordinates.size.width.toFloat(), coordinates.size.height.toFloat()))
            if (motion.position == 0f && !motion.returning && flight == null && origin != null && openingAnchor != null && openingImage != null) {
                val destination = galleryImagePlane(viewport, Size(openingImage.width.toFloat(), openingImage.height.toFloat()), crop = false)
                flight = GalleryFlight(origin, openingAnchor, GalleryPlane(openingImage, destination, viewport))
                motion.open()
            }
        }.galleryOverlayInput(
            target = { if (motion.returning) flight?.anchor?.visible?.translate(-viewport.topLeft) else null },
            canSwipe = { flight != null && media.size > 1 && !motion.returning },
            hold = { motion.holdingGesture = it },
            reopen = { if (motion.returning) { returnGeneration++; flight?.source?.covered = true; pulse(); motion.open() } },
            swipe = { direction ->
                val index = pager.currentPage + if (direction < 0) 1 else -1
                if (index in media.indices) {
                    motion.finishOpening(); flight = null
                    scope.launch { pager.scrollToPage(index) }
                }
            },
        ).graphicsLayer { alpha = if (closing && !morphing) motion.position else 1f }
            .drawBehind {
                val a = scrimAlpha().coerceIn(0f, 1f)
                if (a <= 0f) return@drawBehind
                if (!hostedFlight) {
                    drawRect(Color.Black.copy(alpha = a))
                } else if (splitOverflow) {
                    val exclude = hostPaneBounds.translate(-viewport.topLeft)
                    clipPath(Path().apply { addRect(exclude) }, ClipOp.Difference) {
                        drawRect(Color.Black.copy(alpha = a))
                    }
                }
            }) {
            HorizontalPager(pager, userScrollEnabled = !zoomed && !closing && !morphing,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (morphing) 0f else 1f }.recordBackdrop(mediaBackdrop), beyondViewportPageCount = 0) { page ->
                val picture = media[page]
                if (picture.video.isNotBlank()) {
                    if (pageReady && page == readyPage && !morphing && !closing) key(picture.video) {
                        LucentVideo(listOf(VideoSource("自动", picture.video)), Modifier.fillMaxSize(), autoplay = true,
                            onControlsHeight = { videoControlsHeight = it })
                    } else Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                        GalleryMediaImage(picture, "视频封面", Modifier.fillMaxSize())
                        Icon(Icons.Rounded.PlayCircle, "播放视频", Modifier.size(56.dp), tint = Color.White)
                    }
                } else run {
                    val firstBitmap = remember(page) { if (page == initial) openingImage else sources[page]?.bitmap }
                    var scale by remember(page) { mutableFloatStateOf(1f) }
                    var pan by remember(page) { mutableStateOf(Offset.Zero) }
                    val highRes = rememberGalleryHiResState(picture.url)
                    SideEffect {
                        if (page == layoutPage && currentOriginalState !== highRes)
                            currentOriginalState = highRes
                    }
                    var displayedBitmap by remember(page) { mutableStateOf(firstBitmap) }
                    var zoomAnimation by remember(page) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
                    DisposableEffect(page) {
                        pagePlanes[page] = {
                            displayedBitmap?.takeUnless(Bitmap::isRecycled)?.let { bitmap ->
                                val plane = galleryImagePlane(viewport, Size(bitmap.width.toFloat(), bitmap.height.toFloat()), crop = false)
                                val center = viewport.center
                                GalleryPlane(bitmap, Rect(center + (plane.topLeft - center) * scale + pan + Offset(0f, dragY),
                                    center + (plane.bottomRight - center) * scale + pan + Offset(0f, dragY)), viewport)
                            }
                        }
                        onDispose { pagePlanes.remove(page) }
                    }
                    LaunchedEffect(pager.currentPage) { zoomAnimation?.cancel(); scale = 1f; pan = Offset.Zero; zoomed = false }
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val density = LocalDensity.current
                        val pageWidth = maxWidth; val pageHeight = maxHeight
                        val width = with(density) { pageWidth.toPx() }; val height = with(density) { pageHeight.toPx() }
                        val gesture = rememberTransformableState { zoom, offset, _ ->
                            zoomAnimation?.cancel()
                            scale = (scale * zoom).coerceIn(1f, 8f)
                            pan = Offset((pan.x + offset.x).coerceIn(-width * (scale - 1) / 2, width * (scale - 1) / 2),
                                (pan.y + offset.y).coerceIn(-height * (scale - 1) / 2, height * (scale - 1) / 2)); zoomed = scale > 1.01f
                        }
                        Box(Modifier.fillMaxSize().transformable(gesture, canPan = { scale > 1f })
                            .pointerInput(page, width, height) { detectTapGestures(onTap = { tap ->
                                if (tap.x >= width / 3 && tap.x < width * 2 / 3) showControls = !showControls else close()
                            }, onDoubleTap = { tap ->
                                pulse()
                                zoomAnimation?.cancel()
                                val target = galleryDoubleTapScale(scale, picture.long)
                                val from = pan
                                val imageSize = displayedBitmap?.takeUnless(Bitmap::isRecycled)?.let { Size(it.width.toFloat(), it.height.toFloat()) }
                                val focus = galleryDoubleTapFocus(Size(width, height), imageSize, scale, pan, dragY, tap)
                                val destination = focus - (focus - from) * (target / scale)
                                val boundX = width * (target - 1) / 2
                                val boundY = height * (target - 1) / 2
                                val to = Offset(destination.x.coerceIn(-boundX, boundX), destination.y.coerceIn(-boundY, boundY))
                                zoomed = true
                                zoomAnimation = scope.launch {
                                    val initialScale = scale
                                    Animatable(0f).animateTo(1f, tween(220, easing = galleryCurve)) {
                                        scale = initialScale + (target - initialScale) * value
                                        pan = from + (to - from) * value
                                    }
                                    zoomed = scale > 1.01f
                                }
                            }) }
                            .pointerInput(page, zoomed, closing, height) { if (!zoomed && !closing) detectVerticalDragGestures(onDragEnd = {
                                if (abs(dragY) > height * .18f) { pulse(); close() }
                                else scope.launch { Animatable(dragY).animateTo(0f, tween(200, easing = galleryCurve)) { dragY = value; dragFraction = abs(value) / (height * .5f) } }
                            }, onDragCancel = { dragY = 0f; dragFraction = 0f }) { _, delta ->
                                dragY += delta; dragFraction = abs(dragY) / (height * .5f)
                            } }, contentAlignment = Alignment.Center) {
                            Box(Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = pan.x; translationY = pan.y + dragY }, contentAlignment = Alignment.Center) {
                                OriginalImage(picture, Modifier.fillMaxSize(),
                                    onBitmap = { displayedBitmap = it }, showImage = !morphing)
                                GalleryHighResolutionLayer(picture, highRes, scale, pan, Size(width, height),
                                    originalLoader = originalLoader, preserveHdr = picture.hdr,
                                    active = page == pager.currentPage && !morphing && !closing)

                            }
                        }
                    }
                }
            }
            // Keep the touch target alive through the handoff, but never cover a restored source.
            flight?.let {
                if (motion.position > 0f || it.source.covered) {
                    if (!hostedFlight) {
                        GalleryFlightImage(it, viewport.topLeft, motion.position)
                    } else if (splitOverflow) {
                        GalleryFlightImage(
                            it,
                            viewport.topLeft,
                            motion.position,
                            excludeRect = hostPaneBounds.translate(-viewport.topLeft),
                            hosted = true,
                        )
                    }
                }
            }
            val chrome = showControls && !morphing && !closing && dragFraction == 0f
            val videoThumbnail = layoutItem.video.isNotBlank()
            val stripVisible = media.size > 1 && !(landscape && videoThumbnail)
            val stripSize = density.galleryFilmstripSize(
                if (viewport.isEmpty) LocalWindowInfo.current.containerSize
                else IntSize(viewport.width.roundToInt(), viewport.height.roundToInt()),
            )
            val stripBottom = if (videoThumbnail && videoControlsHeight > 0)
                with(density) { videoControlsHeight.toDp() } + 8.dp else 32.dp
            val bottomInsets = WindowInsets.navigationBarsIgnoringVisibility.union(WindowInsets.displayCutout)
                .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
            if (chrome) Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                GalleryGlassButton(Icons.AutoMirrored.Outlined.ArrowBack, "返回", click = ::close)
                Spacer(Modifier.weight(1f))
                    Text("${pager.currentPage + 1} / ${media.size}",
                        Modifier.background(Color.Black.copy(alpha = .45f), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 6.dp),
                        color = Color.White, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                if (item.video.isBlank()) {
                    GalleryGlassButton(Icons.Rounded.Download, "下载", enabled = !saving, busy = saving) { save(item) }
                } else Spacer(Modifier.size(48.dp))
            }
            if (chrome && layoutItem.hdr) HdrBadge(Modifier.align(Alignment.BottomEnd).windowInsetsPadding(bottomInsets)
                .padding(end = 16.dp, bottom = if (media.size > 1) 46.dp + stripSize.height else 24.dp))
            // The original-file action follows the same glass preference as the top buttons.
            // Follow the measured filmstrip geometry, including the large-window scale.
            if (chrome && !videoThumbnail) {
                val highResState = currentOriginalState?.takeIf { it.url == layoutItem.url }
                Box(
                    Modifier.align(Alignment.BottomCenter)
                        .windowInsetsPadding(bottomInsets)
                        .padding(bottom = galleryOriginalPillBottomMargin(stripVisible, stripBottom, stripSize.height)),
                    contentAlignment = Alignment.Center,
                ) {
                    GalleryOriginalPill(highResState, layoutItem.hdr, canRequest = pageReady)
                }
            }
            if (chrome && stripVisible) GalleryThumbnails(media, pager, thumbnails,
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(bottomInsets)
                    .padding(start = FilmstripEdge, end = FilmstripEdge, bottom = stripBottom),
                stripSize = stripSize)

        }
        }
    }
    if (sources.isEmpty()) {
        Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { Content(true) }
    } else Content(false)
}

private fun galleryRatio(media: GalleryMedia): Float = if (media.width > 0 && media.height > 0) media.width.toFloat() / media.height else 1f

internal fun galleryPlaybackCandidate(page: Int, settledPage: Int, offset: Float, moving: Boolean): Int? =
    page.takeIf { !moving && page == settledPage && offset == 0f }

internal fun galleryThumbnailOffsetToRequest(
    thumbnailOffset: Float, pagerOffset: Float, samePage: Boolean, moving: Boolean,
): Float? = when {
    // Replace even a fractional request that the pager has not measured yet.
    !moving -> 0f
    !samePage || abs(pagerOffset - thumbnailOffset) > .001f -> thumbnailOffset
    else -> null
}

private val FilmstripEdge = 12.dp
private val FilmstripReferenceLimit = 400.dp
private val FilmstripScaleThreshold = 600.dp

internal data class GalleryFilmstripSize(val cellWidthPx: Int, val height: Dp, val scale: Float)

// The gallery may be in a split window. Rotating the same viewport keeps its short edge.
internal fun Density.galleryFilmstripSize(viewport: IntSize): GalleryFilmstripSize {
    val shortSide = minOf(viewport.width, viewport.height)
    val reference = (shortSide - 2 * FilmstripEdge.roundToPx()).coerceIn(0, FilmstripReferenceLimit.roundToPx())
    val extra = (shortSide - FilmstripScaleThreshold.toPx()).coerceAtLeast(0f)
    val scale = 1f + extra / FilmstripReferenceLimit.toPx()
    val pitch = reference * .16f
    return GalleryFilmstripSize((pitch * scale).roundToInt().coerceAtLeast(1), 64.dp * scale, scale)
}

@Composable
internal fun GalleryThumbnails(media: List<GalleryMedia>, pager: androidx.compose.foundation.pager.PagerState,
    thumbnails: LazyListState, modifier: Modifier,
    stripSize: GalleryFilmstripSize = LocalDensity.current.galleryFilmstripSize(LocalWindowInfo.current.containerSize),
) {
    val dragged by thumbnails.interactionSource.collectIsDraggedAsState()
    val mainDragged by pager.interactionSource.collectIsDraggedAsState()
    var scrollOwner by remember { mutableIntStateOf(1) }
    val scope = rememberCoroutineScope()
    val tick = reviewPulse()
    val density = LocalDensity.current
    LaunchedEffect(dragged, mainDragged) {
        if (dragged) { scrollOwner = 2; pager.stopScroll() }
        else if (mainDragged) { scrollOwner = 1; thumbnails.stopScroll() }
    }
    BoxWithConstraints(modifier) {
        val scale = stripSize.scale
        val cellPixels = stripSize.cellWidthPx.coerceAtMost(constraints.maxWidth).coerceAtLeast(1).toFloat()
        val cell = with(density) { cellPixels.toDp() }
        val decay = rememberSplineBasedDecay<Float>()
        var dragDirection by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(dragged, cellPixels) {
            if (dragged) {
                dragDirection = 0f
                var previous: Float? = null
                snapshotFlow { thumbnails.firstVisibleItemIndex * cellPixels + thumbnails.firstVisibleItemScrollOffset }
                    .collect { position ->
                        previous?.let { if (abs(position - it) > .1f) dragDirection = (position - it).sign }
                        previous = position
                    }
            }
        }
        val direction by rememberUpdatedState(dragDirection)
        val fling = remember(thumbnails, cellPixels, media.size, decay) {
            object : FlingBehavior {
                override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                    val layout = thumbnails.layoutInfo
                    val center = (layout.viewportStartOffset + layout.viewportEndOffset) / 2f
                    val item = layout.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2f - center) } ?: return initialVelocity
                    val position = (item.index + (center - item.offset - item.size / 2f) / cellPixels).coerceIn(0f, media.lastIndex.toFloat())
                    val projected = (position + decay.calculateTargetValue(0f, initialVelocity) / cellPixels).coerceIn(0f, media.lastIndex.toFloat())
                    val motion = if (abs(initialVelocity) > 1f) initialVelocity.sign else direction
                    val target = when { motion > 0f -> ceil(projected); motion < 0f -> floor(projected); else -> projected.roundToInt().toFloat() }.coerceIn(0f, media.lastIndex.toFloat())
                    val distance = (target - position) * cellPixels
                    if (abs(distance) < .5f) return 0f
                    val duration = (abs(distance) / abs(initialVelocity).coerceAtLeast(cellPixels * 2f) * 2000f).roundToInt().coerceIn(180, 700)
                    var consumed = 0f
                    animate(0f, distance, animationSpec = tween(duration, easing = LinearOutSlowInEasing)) { value, _ ->
                        consumed += scrollBy(value - consumed)
                    }
                    return 0f
                }
            }
        }
        LaunchedEffect(scrollOwner, cellPixels) {
            if (scrollOwner == 1) {
                snapshotFlow { pager.currentPage to pager.currentPageOffsetFraction }
                    .collect { (page, fraction) -> thumbnails.requestScrollToItem(page, (fraction * cellPixels).roundToInt()) }
            } else {
                var previousPage = -1
                var lastTick = 0L
                snapshotFlow {
                    val layout = thumbnails.layoutInfo
                    val center = (layout.viewportStartOffset + layout.viewportEndOffset) / 2f
                    val position = layout.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2f - center) }
                        ?.let { it.index + (center - it.offset - it.size / 2f) / cellPixels }
                    position to (dragged || thumbnails.isScrollInProgress)
                }.collectLatest { (rawPosition, moving) ->
                    if (rawPosition != null && scrollOwner == 2 && !mainDragged) {
                        if (!moving) {
                            withFrameNanos {}
                            if (scrollOwner != 2 || mainDragged || dragged || thumbnails.isScrollInProgress)
                                return@collectLatest
                        }
                        val position = rawPosition.coerceIn(0f, media.lastIndex.toFloat())
                        val page = position.roundToInt()
                        if (page != previousPage) {
                            val now = android.os.SystemClock.uptimeMillis()
                            if (now - lastTick >= 12L) { tick(); lastTick = now }
                            previousPage = page
                        }
                        galleryThumbnailOffsetToRequest(position - page, pager.currentPageOffsetFraction,
                            samePage = pager.currentPage == page, moving = moving)?.let { fraction ->
                            pager.requestScrollToPage(page, fraction)
                        }
                    }
                }
            }
        }
        LazyRow(state = thumbnails, flingBehavior = fling, overscrollEffect = null,
            contentPadding = PaddingValues(horizontal = (maxWidth - cell).coerceAtLeast(0.dp) / 2),
            modifier = Modifier.height(stripSize.height)) {
            items(media.size) { index ->
                val item = media[index]
                val selected = pager.currentPage == index
                val outline = RoundedCornerShape(8.dp * scale)
                Box(Modifier.width(cell).fillMaxHeight().padding(horizontal = 3.dp * scale, vertical = 2.dp * scale)
                    .then(if (selected) Modifier.border(2.dp * scale, Color.White, outline) else Modifier)
                    .semantics { this.selected = selected }
                    .reviewClickable { scrollOwner = 1; scope.launch { pager.scrollToPage(index) } }) {
                    Box(Modifier.fillMaxSize().padding(2.dp * scale).clip(RoundedCornerShape(6.dp * scale))) {
                        val image = Modifier.fillMaxSize()
                        GalleryMediaImage(item.copy(url = item.preview.ifBlank { item.url }),
                            if (item.video.isNotBlank()) "第 ${index + 1} 个视频封面" else "第 ${index + 1} 张图片", image)
                        if (item.video.isNotBlank()) Icon(Icons.Rounded.PlayCircle, null,
                            Modifier.align(Alignment.Center).size(20.dp * scale), tint = Color.White)
                        if (item.duration.isNotBlank()) Text(item.duration,
                            Modifier.align(Alignment.BottomEnd).padding(2.dp * scale)
                                .background(Color.Black.copy(alpha = .7f), RoundedCornerShape(3.dp))
                                .padding(horizontal = 3.dp, vertical = 1.dp),
                            color = Color.White, fontSize = 8.sp)
                        if (!selected) Box(Modifier.matchParentSize().background(Color.White.copy(alpha = .5f)))
                        if (item.hdr) HdrBadge(Modifier.align(Alignment.BottomEnd).padding(3.dp * scale),
                            description = "第 ${index + 1} 张 HDR 图片", compact = true)
                    }
                }
            }
        }
    }
}

data class GalleryMedia(val url: String, val preview: String = "", val width: Int = 0, val height: Int = 0,
    val long: Boolean = false, val gif: Boolean = false, val hdr: Boolean = false, val description: String = "图片",
    val video: String = "", val duration: String = "")

@Composable private fun GalleryMediaImage(media: GalleryMedia, description: String, modifier: Modifier) {
    coil.compose.AsyncImage(media.url, description, modifier, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
}

@Composable private fun OriginalImage(media: GalleryMedia, modifier: Modifier, onBitmap: (Bitmap) -> Unit, showImage: Boolean) {
    var attempt by remember(media.url) { mutableIntStateOf(0) }
    val request = coil.request.ImageRequest.Builder(LocalContext.current).data(media.url).allowHardware(false).build()
    key(media.url, attempt) {
        coil.compose.SubcomposeAsyncImage(request, media.description, modifier.graphicsLayer { alpha = if (showImage) 1f else 0f },
            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            onSuccess = { state -> onBitmap(state.result.drawable.galleryBitmap()) },
            success = { state ->
                val bitmap = (state.result.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
                if (bitmap == null) SubcomposeAsyncImageContent()
                else AndroidView(
                    factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
                    modifier = Modifier.fillMaxSize(),
                    update = { it.setImageBitmap(bitmap); it.contentDescription = media.description },
                    onRelease = { it.setImageDrawable(null) },
                )
            },
            loading = { Box(contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), color = Color.White) } },
            error = { Box(contentAlignment = Alignment.Center) { TextButton(onClick = hapticClick { attempt++ }) { Text("图片加载失败，点击重试", color = Color.White) } } })
    }
}

@Composable
fun HdrBadge(modifier: Modifier = Modifier, description: String = "HDR 图片", compact: Boolean = false) {
    Text("HDR", modifier.semantics { contentDescription = description }
        .background(Color.Black.copy(alpha = .4f), RoundedCornerShape(4.dp))
        .padding(horizontal = if (compact) 3.dp else 6.dp, vertical = if (compact) 1.dp else 2.dp),
        color = Color.White, fontSize = if (compact) 8.sp else 10.sp, lineHeight = if (compact) 9.sp else 12.sp,
        fontWeight = FontWeight.Normal)
}

internal fun android.graphics.drawable.Drawable.galleryBitmap(): Bitmap {
    if (this is android.graphics.drawable.BitmapDrawable) return bitmap
    val width = intrinsicWidth.coerceAtLeast(1)
    val height = intrinsicHeight.coerceAtLeast(1)
    val scale = minOf(1f, 1024f / maxOf(width, height))
    return toBitmap((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
}
