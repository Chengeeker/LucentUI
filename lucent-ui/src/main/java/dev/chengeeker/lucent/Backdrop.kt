package dev.chengeeker.lucent
import androidx.compose.runtime.*
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import dev.chengeeker.lucent.review.drawBackdropGalleryFlight
import dev.chengeeker.lucent.review.galleryChromeAlpha
import dev.chengeeker.lucent.review.recordBackdrop
import dev.chengeeker.lucent.review.frostedBackdrop as referenceFrost

typealias LucentBackdrop = dev.chengeeker.lucent.review.ReviewBackdrop
val LocalBackdrop = dev.chengeeker.lucent.review.LocalBackdrop
@Composable fun BackdropHost(modifier:Modifier=Modifier,overlay:@Composable BoxScope.()->Unit,content:@Composable BoxScope.()->Unit) {
 val layer=rememberGraphicsLayer();val backdrop=remember(layer){LucentBackdrop(layer)}
 CompositionLocalProvider(LocalBackdrop provides backdrop) {
  Box(modifier.fillMaxSize()) {
   Box(
    Modifier.fillMaxSize()
     .recordBackdrop(backdrop)
     .background(MaterialTheme.colorScheme.background)
     .drawWithContent {
      drawContent()
      backdrop.galleryFlight?.let { drawBackdropGalleryFlight(it, backdrop) }
     },
    content = content,
   )
   Box(Modifier.fillMaxSize().graphicsLayer {
    val scrim = backdrop.galleryFlight?.scrimAlpha?.invoke() ?: backdrop.galleryDragScrim?.invoke()
    alpha = if (scrim != null) galleryChromeAlpha(scrim) else 1f
   }, content = overlay)
  }
 }
}
@Composable fun Modifier.frostedBackdrop(color:Color,panel:Boolean=false,blur:Dp=20.dp,panelAlpha:Float=.82f,showBorder:Boolean=true):Modifier = referenceFrost(color,panel,blur,panelAlpha,showBorder)

private const val StickyTabsKey = "lucent-sticky-tabs"
val LucentTabsHeight = 48.dp

@OptIn(ExperimentalFoundationApi::class)
fun LazyListScope.lucentStickyTabs() {
    stickyHeader(StickyTabsKey) { Spacer(Modifier.height(LucentTabsHeight)) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LucentStickyHeaderPage(
    title: String,
    state: LazyListState,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    tabs: @Composable () -> Unit,
    content: @Composable (Dp) -> Unit,
) {
    val color = MaterialTheme.colorScheme.background
    val top = TopAppBarDefaults.windowInsets.asPaddingValues().calculateTopPadding() + LucentTokens.headerHeight
    val offset = remember(state) { derivedStateOf {
        state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == StickyTabsKey }?.offset?.coerceAtLeast(0)
    } }
    val pinned by remember(offset) { derivedStateOf { offset.value == 0 } }
    val tabsInline by remember(offset) { derivedStateOf { (offset.value ?: 0) > 0 } }
    BackdropHost(modifier.clipToBounds(), overlay = {
        if (tabsInline) {
            Box(Modifier.fillMaxWidth().height(LucentTabsHeight)
                .offset { IntOffset(0, top.roundToPx() + (offset.value ?: 0)) }.background(color)) { tabs() }
        }
        LucentHeaderSurface {
            LucentTitleBar(title, onBack)
            if (pinned) Box(Modifier.fillMaxWidth().height(LucentTabsHeight)) { tabs() }
        }
    }) {
        content(top)
    }
}
