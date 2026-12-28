@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.prashp.anything.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.prashp.anything.R
import io.github.prashp.anything.engine.DrawnPage
import io.github.prashp.anything.engine.PageInfo
import io.github.prashp.anything.engine.SearchResult
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A page as it looks, ready for the screen. */
class PageImage(val info: PageInfo, val image: ImageBitmap) {
    companion object {
        fun of(page: DrawnPage): PageImage {
            val bitmap = Bitmap.createBitmap(page.info.width, page.info.height, Bitmap.Config.ARGB_8888)
            bitmap.copyPixelsFromBuffer(page.pixels)
            return PageImage(page.info, bitmap.asImageBitmap())
        }
    }
}

/** Pages are drawn anew, and sharper, up to this many pixels: four bytes each, on a phone with other things to remember. */
private const val MAX_PIXELS = 8_000_000f

/** The engine draws nothing larger than this on a side. */
private const val MAX_SIDE = 4096f

/** As far as a page can be enlarged. */
private const val MAX_ZOOM = 8f

/** A page that is touched twice is enlarged this much. */
private const val TOUCH_ZOOM = 2.5f

private val Mark = Color(0xFFFFE066)
private val CurrentMark = Color(0xFFFF9F40)

/** How large to have a page drawn that is shown [zoom] times as large as fits into [view]. */
internal fun drawingSize(view: IntSize, zoom: Float): IntSize {
    val pixels = view.width.toFloat() * view.height
    val sharpness = minOf(zoom, kotlin.math.sqrt(MAX_PIXELS / pixels), MAX_SIDE / maxOf(view.width, view.height))
    return IntSize((view.width * sharpness).roundToInt().coerceAtLeast(1), (view.height * sharpness).roundToInt().coerceAtLeast(1))
}

/**
 * A PDF or a picture as it looks, page by page, with what was searched for
 * marked on it. The arrows go from one match to the next, turning pages.
 *
 * @param draw draws a page (counted from 0), no wider and no higher than
 *   this.
 */
@Composable
fun PagesScreen(
    result: SearchResult,
    draw: suspend (page: Int, width: Int, height: Int) -> Result<PageImage>,
    onShowText: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    // Both are known once a page has been drawn, whichever it is.
    var pages by rememberSaveable { mutableIntStateOf(1) }
    var matchPages by rememberSaveable { mutableStateOf(emptyList<Int>()) }
    // Which match is looked at. None before the first page is there.
    var current by rememberSaveable { mutableIntStateOf(-1) }
    val pager = rememberPagerState { pages }
    var enlarged by remember { mutableStateOf(false) }
    // The page to go to: that of the first match, once it is known which
    // that is, and that of each match that is stepped to.
    var wanted by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(wanted, pages) {
        val page = wanted ?: return@LaunchedEffect
        if (page < pages) {
            pager.scrollToPage(page)
            wanted = null
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = result.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Back, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    if (matchPages.isNotEmpty()) {
                        MatchSteps(current.coerceAtLeast(0), matchPages.size) {
                            current = it
                            wanted = matchPages[it]
                        }
                    }
                    IconButton(onClick = onShowText) {
                        Icon(Icons.Subject, contentDescription = stringResource(R.string.action_show_text))
                    }
                },
            )
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            HorizontalPager(
                state = pager,
                // A page that is enlarged is moved about, and not turned.
                userScrollEnabled = !enlarged,
                key = { it },
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                PageView(
                    page = page,
                    draw = draw,
                    current = current,
                    onDrawn = { info ->
                        pages = info.pages.coerceAtLeast(1)
                        if (matchPages != info.matchPages) matchPages = info.matchPages
                        if (current !in info.matchPages.indices) {
                            current = if (info.matchPages.isEmpty()) -1 else 0
                            wanted = info.matchPages.firstOrNull()
                        }
                    },
                    onEnlarged = { if (page == pager.currentPage) enlarged = it },
                    onShowText = onShowText,
                )
            }
            // A page that is turned to begins as large as fits.
            LaunchedEffect(pager.currentPage) { enlarged = false }
            if (pages > 1) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.8f),
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.page_of, pager.currentPage + 1, pages),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

/** "3 of 12", and the arrows to the match before and the next one. */
@Composable
internal fun MatchSteps(current: Int, count: Int, onStep: (Int) -> Unit) {
    Text(
        text = stringResource(R.string.match_of, current + 1, count),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    IconButton(onClick = { onStep((current + count - 1) % count) }) {
        Icon(Icons.Up, contentDescription = stringResource(R.string.match_previous))
    }
    IconButton(onClick = { onStep((current + 1) % count) }) {
        Icon(Icons.Down, contentDescription = stringResource(R.string.match_next))
    }
}

@Composable
private fun PageView(
    page: Int,
    draw: suspend (page: Int, width: Int, height: Int) -> Result<PageImage>,
    current: Int,
    onDrawn: (PageInfo) -> Unit,
    onEnlarged: (Boolean) -> Unit,
    onShowText: () -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
    val view = IntSize(constraints.maxWidth.coerceAtLeast(1), constraints.maxHeight.coerceAtLeast(1))
    var shown by remember { mutableStateOf<PageImage?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(view) {
        val size = drawingSize(view, 1f)
        draw(page, size.width, size.height)
            .onSuccess {
                shown = it
                failure = null
                onDrawn(it.info)
            }
            .onFailure { failure = it.message ?: it.toString() }
    }
    // Enlarged, it is drawn again as sharp as it is seen, once the fingers have come to rest.
    LaunchedEffect(view, zoom) {
        val there = shown ?: return@LaunchedEffect
        val size = drawingSize(view, zoom)
        val fits = min(size.width / there.image.width.toFloat(), size.height / there.image.height.toFloat())
        if (fits < 1.2f) return@LaunchedEffect
        delay(250)
        draw(page, size.width, size.height).onSuccess { shown = it }
    }

    val image = shown
    if (image == null) {
        val said = failure
        if (said == null) {
            CircularProgressIndicator()
        } else {
            Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = said,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = onShowText) { Text(stringResource(R.string.action_show_text)) }
            }
        }
        return@BoxWithConstraints
    }

    // As large as fits: this is what [zoom] is counted from.
    val fit = min(view.width / image.image.width.toFloat(), view.height / image.image.height.toFloat())
    val size = Size(image.image.width * fit, image.image.height * fit)

    /** No further than that an edge of the page comes to that of the screen. */
    fun within(offset: Offset, zoom: Float): Offset {
        val x = ((size.width * zoom - view.width) / 2).coerceAtLeast(0f)
        val y = ((size.height * zoom - view.height) / 2).coerceAtLeast(0f)
        return Offset(offset.x.coerceIn(-x, x), offset.y.coerceIn(-y, y))
    }

    /** Enlarge around the point [at], counted from the middle of the screen. */
    fun enlarge(to: Float, at: Offset, moved: Offset = Offset.Zero) {
        val new = to.coerceIn(1f, MAX_ZOOM)
        offset = within((offset - at) * (new / zoom) + at + moved, new)
        zoom = new
        onEnlarged(new > 1f)
    }

    val spot = image.info.matches.find { it[0] == current }?.get(1)
    // A match that is stepped to on a page that is enlarged is brought to the middle.
    LaunchedEffect(current, spot) {
        val box = spot?.let { image.info.spots.getOrNull(it)?.firstOrNull() }
        if (box != null && zoom > 1f) {
            val middle = Offset(box[0] + box[2] / 2f, box[1] + box[3] / 2f) / PageInfo.UNITS
            offset = within(Offset((0.5f - middle.x) * size.width, (0.5f - middle.y) * size.height) * zoom, zoom)
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(view) {
                detectTapGestures(onDoubleTap = { at ->
                    val middle = Offset(view.width / 2f, view.height / 2f)
                    if (zoom > 1f) enlarge(1f, Offset.Zero) else enlarge(TOUCH_ZOOM, at - middle)
                })
            }
            .pointerInput(view) {
                val middle = Offset(view.width / 2f, view.height / 2f)
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        // One finger on a page that is not enlarged turns pages: that is the pager's.
                        if (fingers >= 2 || (fingers == 1 && zoom > 1f)) {
                            val centroid = event.calculateCentroid(useCurrent = false)
                            val at = if (centroid == Offset.Unspecified) Offset.Zero else centroid - middle
                            enlarge(zoom * event.calculateZoom(), at, event.calculatePan())
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        val across = with(LocalDensity.current) { size.width.toDp() }
        val down = with(LocalDensity.current) { size.height.toDp() }
        Image(
            bitmap = image.image,
            contentDescription = stringResource(R.string.page_picture, page + 1),
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .size(across, down)
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = offset.x
                    translationY = offset.y
                }
                .drawWithContent {
                    drawContent()
                    // Like a marker on paper: what is dark stays dark.
                    image.info.spots.forEachIndexed { index, boxes ->
                        for ((left, top, width, height) in boxes) {
                            drawRect(
                                color = if (index == spot) CurrentMark else Mark,
                                topLeft = Offset(left * this.size.width, top * this.size.height) / PageInfo.UNITS,
                                size = Size(width * this.size.width, height * this.size.height) / PageInfo.UNITS,
                                blendMode = BlendMode.Multiply,
                            )
                        }
                    }
                },
        )
    }
}
