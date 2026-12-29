package dev.chengeeker.lucent.review

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LazyGallerySyncTest {

    @Test fun partiallyCoveredSourceKeepsItsCropAndClipsTheLandingAndReopenArea() {
        val bounds = Rect(30f, -20f, 230f, 180f)
        val inWindow = Rect(30f, 0f, 230f, 180f)
        val bar = Rect(0f, 0f, 400f, 96f)
        val a = checkNotNull(galleryAnchor(bounds, inWindow, bar))
        assertEquals(bounds, a.bounds)
        assertEquals(Rect(30f, 96f, 230f, 180f), a.visible)
        assertEquals(116f, a.retainedHeight, 0f)
        val full = Rect(0f, 0f, 400f, 800f)
        assertEquals(a.visible, a.clipTo(full, 0f))
        assertEquals(96f, a.clipTo(full, .25f).top, 0f)
        assertEquals(96f, a.clipTo(full, .5f).top, 0f)
        assertEquals(48f, a.clipTo(full, .75f).top, .001f)
        assertEquals(full, a.clipTo(full, 1f))
        val landscape = Rect(0f, 200f, 400f, 500f)
        assertEquals(96f, a.clipTo(landscape, .2f).top, .001f)
        assertEquals(150f, a.clipTo(landscape, .75f).top, .001f)
    }

    @Test fun hiddenMovedOrDetachedHeadersAndFullyCoveredSourcesUseSafeFallbacks() {
        val b = Rect(20f, 80f, 200f, 200f)
        fun header(end: Float) = Rect(0f, 0f, 400f, end)
        assertNull(galleryAnchor(b, b, header(200f)))
        assertNull(galleryAnchor(b, Rect.Zero, header(80f)))
        assertEquals(1f, galleryAnchor(b, b, header(199f))!!.visible.height, 0f)
        assertEquals(20f, galleryAnchor(b, b, header(100f))!!.retainedHeight, 0f)
        val original = GalleryAnchor(b, b)
        assertEquals(original, galleryAnchor(b, b, null))
        assertEquals(original, galleryAnchor(b, b, header(80f)))
        assertEquals(original, galleryAnchor(b, b, Rect(250f, 0f, 400f, 150f)))
        assertEquals(original, galleryAnchor(b, b, Rect.Zero))
    }

    @Test fun hostedFlightKeepsFullInWindowBoundsAndFadesChromeSymmetrically() {
        val bounds = Rect(30f, -20f, 230f, 180f)
        val inWindow = Rect(30f, 0f, 230f, 180f)
        val bar = Rect(0f, 0f, 400f, 96f)
        val full = Rect(0f, 0f, 400f, 800f)
        val a = checkNotNull(galleryAnchor(bounds, inWindow, bar))
        assertEquals(inWindow, a.inWindow)
        assertEquals(inWindow, a.hostedClipTo(full, 0f))
        assertEquals(full, a.hostedClipTo(full, 1f))
        assertEquals(Rect(15f, 0f, 315f, 490f), a.hostedClipTo(full, 0.5f))

        assertEquals(1f, galleryChromeAlpha(0f), 0f)
        assertEquals(0.5f, galleryChromeAlpha(0.3f), 0.001f)
        assertEquals(0f, galleryChromeAlpha(0.6f), 0f)
        assertEquals(0f, galleryChromeAlpha(1f), 0f)
        assertTrue(galleryChromeAlpha(0.15f) > galleryChromeAlpha(0.3f))
        assertTrue(galleryChromeAlpha(0.3f) > galleryChromeAlpha(0.45f))
    }

    @Test fun hostedFlightInBackdropHostHidesWholeSourceAndFadesOverlay() {
        val source = GalleryOrigin(0.dp)
        val position = androidx.compose.runtime.mutableFloatStateOf(0f)
        var overlayAlpha = -1f
        var sourceAlpha = -1f
        compose.setContent {
            dev.chengeeker.lucent.BackdropHost(overlay = {
                Box(Modifier.offset(y = 0.dp).galleryHeader().size(120.dp, 80.dp))
            }) {
                Box(Modifier.offset(y = 20.dp).size(100.dp).gallerySource(source))
            }
        }
        compose.runOnIdle {
            val page = checkNotNull(source.page)
            val bitmap = android.graphics.Bitmap.createBitmap(10, 10, android.graphics.Bitmap.Config.ARGB_8888)
            val anchor = checkNotNull(source.anchor())
            val flight = GalleryFlight(source, anchor, GalleryPlane(bitmap, Rect(0f, 0f, 100f, 100f), Rect(0f, 0f, 100f, 100f)))
            source.covered = true
            page.galleryFlight = GalleryBackdropFlight(flight, scrimAlpha = { position.floatValue }, position = { position.floatValue })
            sourceAlpha = if (source.covered) 0f else 1f
            overlayAlpha = galleryChromeAlpha(page.galleryFlight!!.scrimAlpha())
        }
        assertEquals(0f, sourceAlpha, 0f)
        assertEquals(1f, overlayAlpha, 0f)
        compose.runOnIdle {
            position.floatValue = 0.3f
            overlayAlpha = galleryChromeAlpha(checkNotNull(source.page?.galleryFlight).scrimAlpha())
        }
        assertEquals(0.5f, overlayAlpha, 0.001f)
        compose.runOnIdle {
            position.floatValue = 0.6f
            overlayAlpha = galleryChromeAlpha(checkNotNull(source.page?.galleryFlight).scrimAlpha())
        }
        assertEquals(0f, overlayAlpha, 0f)
        compose.runOnIdle {
            position.floatValue = 1f
            overlayAlpha = galleryChromeAlpha(checkNotNull(source.page?.galleryFlight).scrimAlpha())
        }
        assertEquals(0f, overlayAlpha, 0f)
        compose.runOnIdle {
            val page = checkNotNull(source.page)
            page.galleryFlight = null
            source.covered = false
            sourceAlpha = if (source.covered) 0f else 1f
            val scrim = page.galleryFlight?.scrimAlpha?.invoke() ?: page.galleryDragScrim?.invoke()
            overlayAlpha = if (scrim != null) galleryChromeAlpha(scrim) else 1f
        }
        assertEquals(1f, sourceAlpha, 0f)
        assertEquals(1f, overlayAlpha, 0f)
    }

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun gallerySourceTracksTheMovingHeaderWithinItsOwnHost() {
        val source = GalleryOrigin(0.dp)
        val shift = androidx.compose.runtime.mutableIntStateOf(0)
        compose.setContent {
            dev.chengeeker.lucent.BackdropHost(overlay = {
                Box(Modifier.offset(y = shift.intValue.dp).galleryHeader().size(120.dp, 80.dp))
            }) {
                Box(Modifier.offset(y = 20.dp).size(100.dp).gallerySource(source))
            }
        }
        fun retained(ratio: Float) = compose.runOnIdle {
            val a = checkNotNull(source.anchor())
            assertEquals(a.bounds.height * ratio, a.retainedHeight, 1.5f)
        }
        retained(.6f)
        compose.runOnIdle { shift.intValue = -30 }
        retained(.3f)
        compose.runOnIdle { shift.intValue = -80 }
        retained(0f)
    }

    @Test fun thumbnailsMoveDuringPartialMainPageScroll() {
        lateinit var pager: PagerState
        lateinit var scope: CoroutineScope
        compose.setContent {
            pager = rememberPagerState { 3 }
            scope = rememberCoroutineScope()
            Column {
                HorizontalPager(pager, Modifier.fillMaxWidth().height(120.dp)) { }
                GalleryThumbnails(List(3) { GalleryMedia("") }, pager, rememberLazyListState(), Modifier.fillMaxWidth())
            }
        }
        val image = compose.onNodeWithContentDescription("第 1 张图片")
        val start = image.getUnclippedBoundsInRoot().left.value
        compose.runOnIdle { scope.launch { pager.scrollToPage(0, .3f) } }
        compose.waitForIdle()
        val end = image.getUnclippedBoundsInRoot().left.value
        assertTrue("Thumbnail should move before the page settles", start - end > 5f)
        compose.runOnIdle { scope.launch { pager.scrollToPage(1, -.3f) } }
        compose.waitForIdle()
        val beyondMidpoint = image.getUnclippedBoundsInRoot().left.value
        assertTrue("Thumbnail should keep moving across the page midpoint", end - beyondMidpoint > 5f)
    }

    @Test fun draggingThumbnailStripMovesMainPage() {
        lateinit var pager: PagerState
        compose.setContent {
            pager = rememberPagerState { 4 }
            Column {
                HorizontalPager(pager, Modifier.fillMaxWidth().height(120.dp)) { }
                GalleryThumbnails(List(4) { GalleryMedia("") }, pager, rememberLazyListState(), Modifier.fillMaxWidth())
            }
        }
        compose.onNodeWithContentDescription("第 1 张图片").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.runOnIdle {
            assertTrue("Thumbnail scrolling should update the main page", pager.currentPage > 0)
            assertEquals("The strip should settle on a centered thumbnail", 0f, pager.currentPageOffsetFraction, 0f)
        }
    }
}

class GalleryPlaybackCandidateTest {
    @Test fun phoneRotationAndExtraWideWindowsDoNotEnlargeTheStrip() {
        val phone = Density(1.75f)
        for (viewport in listOf(IntSize(720, 1600), IntSize(1600, 720), IntSize(2560, 720))) {
            assertEquals(GalleryFilmstripSize(108, 64.dp, 1f), phone.galleryFilmstripSize(viewport))
        }
        val density = Density(1f)
        assertEquals(GalleryFilmstripSize(64, 64.dp, 1f), density.galleryFilmstripSize(IntSize(2200, 600)))
        assertEquals(48, density.galleryFilmstripSize(IntSize(324, 800)).cellWidthPx)
        assertEquals(1, density.galleryFilmstripSize(IntSize.Zero).cellWidthPx)
    }

    @Test fun largeWindowsScaleWidthHeightAndClearanceTogether() {
        val tablet = Density(1.25f)
        for (viewport in listOf(IntSize(1000, 1600), IntSize(1600, 1000))) {
            val normal = tablet.galleryFilmstripSize(viewport)
            assertEquals(GalleryFilmstripSize(120, 96.dp, 1.5f), normal)
            assertEquals(136.dp, galleryOriginalPillBottomMargin(true, 32.dp, normal.height))
            assertEquals(24.dp, galleryOriginalPillBottomMargin(false, 32.dp, normal.height))
        }
        val large = Density(1f).galleryFilmstripSize(IntSize(1600, 1000))
        assertEquals(GalleryFilmstripSize(128, 128.dp, 2f), large)
    }

    @Test fun aSettledStripReplacesAnUnmeasuredFractionalRequest() {
        assertEquals(0f, galleryThumbnailOffsetToRequest(.01f, 0f, samePage = true, moving = false))
        assertNull(galleryThumbnailOffsetToRequest(.01f, .01f, samePage = true, moving = true))
    }

    @Test fun passingVideoPagesWhileMovingDoesNotMakeThemEligible() {
        assertNull(galleryPlaybackCandidate(page = 1, settledPage = 1, offset = 0f, moving = true))
        assertNull(galleryPlaybackCandidate(page = 2, settledPage = 2, offset = 0f, moving = true))
        assertEquals(3, galleryPlaybackCandidate(page = 3, settledPage = 3, offset = 0f, moving = false))
    }

    @Test fun leavingAndReversingRequiresASettledCenteredPage() {
        assertEquals(1, galleryPlaybackCandidate(page = 1, settledPage = 1, offset = 0f, moving = false))
        assertNull(galleryPlaybackCandidate(page = 1, settledPage = 1, offset = .01f, moving = false))
        assertNull(galleryPlaybackCandidate(page = 0, settledPage = 1, offset = 0f, moving = false))
        assertNull(galleryPlaybackCandidate(page = 1, settledPage = 1, offset = 0f, moving = true))
        assertEquals(1, galleryPlaybackCandidate(page = 1, settledPage = 1, offset = 0f, moving = false))
    }
}
