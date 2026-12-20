@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.drivecloud.app.ui.screens

import android.text.format.Formatter
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import com.drivecloud.app.ui.components.GlassMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecloud.app.ui.CloudViewModel
import com.drivecloud.app.ui.ViewerState
import com.drivecloud.app.ui.components.Feel
import com.drivecloud.app.ui.components.MorphingLoader
import com.drivecloud.app.ui.components.VersionsDialog
import com.drivecloud.app.ui.components.isVideoFile
import com.drivecloud.app.ui.components.photoFull
import com.drivecloud.app.ui.components.rememberFeel
import com.drivecloud.app.ui.components.rememberRemoteImage
import com.drivecloud.app.ui.theme.Accent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val Glassy = Color(0xFF242426)
private val Faint = Color(0xFF9A9AA0)

/**
 * Full-screen photo viewer. Tap to hide everything but the picture, pinch or double-tap to zoom,
 * swipe sideways to change photo, up for its details, down or back to close.
 */
@Composable
fun MediaViewer(
    vm: CloudViewModel,
    state: ViewerState,
    visibility: AnimatedVisibilityScope,
    onDismiss: () -> Unit
) {
    // Shrinks when a picture is deleted from here
    var photos by remember(state) { mutableStateOf(state.photos) }
    val pager = rememberPagerState(initialPage = state.start, pageCount = { photos.size })
    val page = pager.currentPage.coerceIn(0, (photos.size - 1).coerceAtLeast(0))
    val here = photos.getOrNull(page)?.path.orEmpty()
    val private = here.startsWith("safe:")
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var back by remember { mutableFloatStateOf(0f) }
    val animScale by animateFloatAsState(targetValue = scale, label = "zoom")

    val feel = rememberFeel()
    val context = LocalContext.current
    var chrome by remember { mutableStateOf(true) }
    var details by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var versions by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    var slide by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(4) }
    val showChrome = chrome && !slide && scale <= 1.01f && dragY < 8f
    // With the details open the picture moves up to make room
    val room by animateFloatAsState(if (details) 0.46f else 1f, spring(0.86f, 320f), label = "room")

    // Slideshow: moves on by itself, and stops the moment you zoom in or leave
    LaunchedEffect(slide, seconds) {
        while (slide && photos.size > 1) {
            delay(seconds * 1000L)
            if (scale > 1.01f) { slide = false; break }
            pager.animateScrollToPage((pager.currentPage + 1) % photos.size, animationSpec = tween(700))
        }
    }
    val hostView = LocalView.current
    DisposableEffect(slide) {
        hostView.keepScreenOn = slide
        onDispose { hostView.keepScreenOn = false }
    }

    // Reset zoom when the photo changes, and tell the list which thumbnail to fly back to
    LaunchedEffect(here) {
        if (here.isNotEmpty() && state.current != here) {
            feel(Feel.TICK)
            state.current = here
        }
        scale = 1f
        offset = Offset.Zero
    }

    PredictiveBackHandler(enabled = vm.viewer != null) { events ->
        try {
            events.collect { if (!details) back = it.progress }
            if (details) details = false else onDismiss()
        } catch (e: CancellationException) {
            scope.launch { animate(back, 0f) { value, _ -> back = value } }
            throw e
        }
    }

    fun leaveOut(path: String) {
        val left = photos.filter { it.path != path }
        if (left.isEmpty()) onDismiss() else photos = left
    }

    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
        // Solid black. It only thins out while the picture is being pulled away to close
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = 1f - (dragY / 900f).coerceIn(0f, 0.85f) - back.coerceIn(0f, 1f) * 0.4f }
                .background(Color.Black)
        )

        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxWidth().fillMaxHeight(room.coerceIn(0.1f, 1f)),
            userScrollEnabled = scale <= 1.01f,
            key = { photos.getOrNull(it)?.path ?: it }
        ) { index ->
            val photo = photos.getOrNull(index) ?: return@HorizontalPager
            val video = isVideoFile(photo.name)
            val thumb = rememberRemoteImage(key = vm.imageKey("thumb", photo.path), sample = vm.prefs.thumbQuality.sample) {
                vm.thumbAt(photo.path)
            }
            val full = if (video) null else rememberRemoteImage(key = vm.imageKey("full", photo.path), sample = 2) {
                vm.fullImageAt(photo.path)
            }
            // The thumbnail stands in until the full photo arrives
            val bitmap = full ?: thumb

            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(photo.path) {
                        detectTapGestures(
                            onTap = { if (slide) slide = false else if (!details) { feel(Feel.TICK); chrome = !chrome } },
                            onDoubleTap = { at ->
                                feel(Feel.CLICK)
                                if (scale > 1f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else if (!details) {
                                    // Zooms in on the spot that was tapped
                                    scale = 2.5f
                                    offset = Offset((size.width / 2f - at.x) * 1.5f, (size.height / 2f - at.y) * 1.5f)
                                }
                            }
                        )
                    }
                    .pointerInput(photo.path) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var total = Offset.Zero
                            var decided = false
                            var closing = false
                            var opening = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val fingers = event.changes.count { it.pressed }
                                if (fingers == 0) break
                                val pan = event.calculatePan()
                                if (!closing && !opening && !details && (fingers > 1 || scale > 1f)) {
                                    decided = true
                                    slide = false
                                    scale = (scale * event.calculateZoom()).coerceIn(0.85f, 5f)
                                    if (scale > 1f) {
                                        val maxX = size.width * (scale - 1f) / 2f
                                        val maxY = size.height * (scale - 1f) / 2f
                                        // past the edge the picture follows the finger only a third of the way
                                        fun step(cur: Float, d: Float, max: Float) =
                                            cur + d * (if (abs(cur) > max && (cur > 0) == (d > 0)) 0.3f else 1f)
                                        offset = Offset(step(offset.x, pan.x, maxX), step(offset.y, pan.y, maxY))
                                    } else offset = Offset.Zero
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                } else {
                                    total += pan
                                    if (!decided && total.getDistance() > viewConfiguration.touchSlop) {
                                        decided = true
                                        closing = total.y > abs(total.x)
                                        opening = -total.y > abs(total.x)
                                    }
                                    // Sideways drags are left alone for the pager
                                    if (closing && !details) dragY = total.y.coerceAtLeast(0f)
                                    if (closing || opening) event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            }
                            if (opening) {
                                if (-total.y > 60.dp.toPx() && !details) { feel(Feel.CLICK); details = true; slide = false }
                            } else if (closing && details) {
                                if (total.y > 60.dp.toPx()) { feel(Feel.CLICK); details = false }
                            } else if (closing) {
                                if (dragY > 140.dp.toPx()) onDismiss()
                                else scope.launch { animate(dragY, 0f) { value, _ -> dragY = value } }
                            } else {
                                // let go: past an edge or out of range it springs back
                                val target = scale.coerceIn(1f, 4f)
                                val maxX = size.width * (target - 1f) / 2f
                                val maxY = size.height * (target - 1f) / 2f
                                val from = offset
                                val goal = Offset(from.x.coerceIn(-maxX, maxX), from.y.coerceIn(-maxY, maxY))
                                if (scale != target) scale = target
                                if (goal != from) scope.launch {
                                    animate(0f, 1f, animationSpec = spring(0.7f, 350f)) { t, _ ->
                                        offset = Offset(from.x + (goal.x - from.x) * t, from.y + (goal.y - from.y) * t)
                                    }
                                }
                            }
                        }
                    }
                    .padding((back.coerceIn(0f, 1f) * 36f).dp),
                contentAlignment = Alignment.Center
            ) {
                if (bitmap != null) {
                    val shared = if (index == page && scale <= 1f) Modifier.photoFull(photo.path, visibility) else Modifier
                    Image(
                        bitmap = bitmap,
                        contentDescription = photo.name,
                        modifier = Modifier
                            .offset { IntOffset(0, dragY.roundToInt()) }
                            .then(shared)
                            .aspectRatio(bitmap.width.toFloat() / bitmap.height)
                            .graphicsLayer {
                                // dragging down shrinks the picture as it leaves; only the page in view zooms
                                val shrink = 1f - (dragY / 1800f).coerceIn(0f, 0.25f)
                                val zoom = if (index == page) animScale else 1f
                                scaleX = zoom * shrink
                                scaleY = zoom * shrink
                                if (index == page) {
                                    translationX = offset.x
                                    translationY = offset.y
                                }
                            },
                        contentScale = ContentScale.Crop
                    )
                } else {
                    MorphingLoader()
                }
                if (video) Box(
                    Modifier.size(76.dp).clip(CircleShape).background(Color(0x8C000000))
                        .clickable { feel(Feel.CLICK); vm.video = photo.path },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(46.dp)) }
            }
        }

        // Details fill what the picture left free
        AnimatedVisibility(
            visible = details,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.54f),
            enter = slideInVertically(spring(0.86f, 320f)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(240)) { it } + fadeOut(tween(160))
        ) { DetailsPanel(vm, here) { folder -> onDismiss(); vm.openPath(folder) } }

        AnimatedVisibility(
            visible = showChrome && !details,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = slideInVertically(tween(240)) { -it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(200)) { -it } + fadeOut(tween(160))
        ) {
            Row(
                Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Circle(Icons.AutoMirrored.Filled.ArrowBack, "Close", onClick = onDismiss)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    val media = remember(here, vm.library.media) { findMedia(vm, here) }
                    val taken = media?.modified?.takeIf { it > 0 }?.let { Date((it * 1000).toLong()) }
                    Text(
                        taken?.let { dayTitle(it) } ?: here.substringAfterLast('/'),
                        color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        listOfNotNull(
                            taken?.let { SimpleDateFormat("HH:mm", Locale.getDefault()).format(it) }, "${page + 1}/${photos.size}"
                        ).joinToString("  ·  "),
                        color = Faint, fontSize = 13.sp, maxLines = 1
                    )
                }
                if (!vm.server.isPass && !private) {
                    Circle(Icons.Default.Download, "Save to phone") {
                        vm.download(here)
                        vm.showToast("Saving to this phone")
                    }
                    Spacer(Modifier.width(10.dp))
                }
                Box {
                    Circle(Icons.Default.MoreVert, "More") { menu = true }
                    GlassMenu(menu, { menu = false }) {
                        if (photos.size > 1) {
                            item("Slideshow", Icons.Default.Slideshow) {
                                slide = true
                                vm.showToast("A new picture every $seconds seconds. Tap to stop.")
                            }
                            item("Slideshow speed: $seconds s", Icons.Default.Timer, keep = true) {
                                seconds = when (seconds) { 2 -> 4; 4 -> 7; 7 -> 12; else -> 2 }
                            }
                        }
                        if (vm.server.canWrite && !private) {
                            divider()
                            item("Rename", Icons.Default.DriveFileRenameOutline) { renaming = here }
                            item("Earlier versions", Icons.Default.History) { versions = here }
                            item("Hide in the Safe", Icons.Default.Lock) {
                                val path = here
                                vm.moveToSafe(listOf(path))
                                leaveOut(path)
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showChrome,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(240)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(200)) { it } + fadeOut(tween(160))
        ) {
            Column(Modifier.fillMaxWidth().background(Color.Black).navigationBarsPadding().padding(top = 10.dp, bottom = 14.dp)) {
                if (photos.size > 1 && !details) Filmstrip(vm, photos.map { it.path }, page) { pager.scrollToPage(it) }
                if (!private) Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val movie = isVideoFile(here.substringAfterLast('/'))
                    Circle(Icons.Default.Share, "Share", big = true) { scope.launch { sharePictures(vm, context, listOf(here)) } }
                    Row(
                        Modifier.clip(CircleShape).background(Glassy).padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val marked = if (vm.server.isPass) here in vm.myPicks else here in vm.favorites
                        val beat by animateFloatAsState(if (marked) 1.15f else 1f, spring(0.35f, 500f), label = "heart")
                        if (vm.server.isPass || vm.server.canWrite) BarIcon(
                            if (marked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            if (vm.server.isPass) "Pick" else "Favorite",
                            tint = if (marked) Color(0xFFFF4D5E) else Color.White,
                            modifier = Modifier.graphicsLayer { scaleX = beat; scaleY = beat }
                        ) {
                            feel(if (marked) Feel.SWITCH_OFF else Feel.SWITCH_ON)
                            if (vm.server.isPass) vm.togglePick(here) else vm.toggleFavorite(here)
                        }
                        if (vm.server.canWrite) {
                            if (!movie) BarIcon(Icons.Default.Edit, "Edit") { feel(Feel.CLICK); editing = here }
                            BarIcon(Icons.Default.DeleteOutline, "Delete") {
                                feel(Feel.HEAVY)
                                val path = here
                                vm.delete(listOf(path))
                                leaveOut(path)
                            }
                        }
                    }
                    Circle(Icons.Default.Info, "Details", big = true, lit = details) { details = !details }
                }
            }
        }
        renaming?.let { RenameDialog(vm, it) { renaming = null; onDismiss() } }
        editing?.let { PhotoEditor(vm, it) { editing = null } }
        versions?.let { VersionsDialog(vm, it) { versions = null } }
    }
}

private fun dayTitle(date: Date): String {
    val year = SimpleDateFormat("yyyy", Locale.US)
    val same = year.format(date) == year.format(Date())
    return SimpleDateFormat(if (same) "MMMM d" else "MMMM d, yyyy", Locale.getDefault()).format(date)
}

@Composable
private fun Circle(icon: ImageVector, label: String, big: Boolean = false, lit: Boolean = false, onClick: () -> Unit) {
    val feel = rememberFeel()
    Box(
        Modifier.size(if (big) 54.dp else 46.dp).clip(CircleShape).background(if (lit) Color.White else Glassy)
            .clickable { feel(Feel.CLICK); onClick() },
        contentAlignment = Alignment.Center
    ) { Icon(icon, contentDescription = label, tint = if (lit) Color.Black else Color.White, modifier = Modifier.size(24.dp)) }
}

@Composable
private fun BarIcon(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color = Color.White, onClick: () -> Unit) {
    Box(Modifier.size(width = 62.dp, height = 54.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = tint, modifier = modifier.size(26.dp))
    }
}

/** The neighbouring pictures. The one in the middle is the one shown: drag the strip to run through them. */
@Composable
private fun Filmstrip(vm: CloudViewModel, paths: List<String>, page: Int, onPage: suspend (Int) -> Unit) {
    val feel = rememberFeel()
    val scope = rememberCoroutineScope()
    val strip = rememberLazyListState(initialFirstVisibleItemIndex = page)
    val dragged by strip.interactionSource.collectIsDraggedAsState()
    var scrubbing by remember { mutableStateOf(false) }
    LaunchedEffect(dragged, strip.isScrollInProgress) {
        if (dragged) scrubbing = true else if (!strip.isScrollInProgress) scrubbing = false
    }
    // The strip leads while it is being dragged, and follows the picture the rest of the time
    LaunchedEffect(scrubbing) {
        if (scrubbing) snapshotFlow {
            val info = strip.layoutInfo
            val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - middle) }?.index
        }.collect { if (it != null) onPage(it) }
    }
    LaunchedEffect(page, scrubbing) {
        if (!scrubbing) {
            if (abs(strip.firstVisibleItemIndex - page) > 30) strip.scrollToItem(page) else strip.animateScrollToItem(page)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(58.dp)) {
        LazyRow(
            state = strip, modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(horizontal = (maxWidth - 52.dp) / 2), verticalAlignment = Alignment.CenterVertically
        ) {
            itemsIndexed(paths, key = { _, p -> p }) { index, path ->
                val small = rememberRemoteImage(key = vm.imageKey("thumb", path), sample = vm.prefs.thumbQuality.sample) { vm.thumbAt(path) }
                val pop by animateFloatAsState(if (index == page) 1f else 0f, spring(0.7f, 500f), label = "pop")
                Box(
                    Modifier.width(52.dp).height(58.dp).clickable { feel(Feel.TICK); scope.launch { onPage(index) } },
                    contentAlignment = Alignment.Center
                ) {
                    val p = pop.coerceIn(0f, 1f)
                    Box(
                        Modifier.width((38 + 12 * p).dp).height((46 + 12 * p).dp).clip(RoundedCornerShape(7.dp)).background(Glassy)
                    ) {
                        if (small != null) Image(small, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

/** When it was taken, with what, how big it is and where it lives. */
@Composable
private fun DetailsPanel(vm: CloudViewModel, path: String, onFolder: (String) -> Unit) {
    val context = LocalContext.current
    val media = remember(path, vm.library.media) { findMedia(vm, path) }
    var extra by remember(path) { mutableStateOf<Map<String, String>?>(null) }
    LaunchedEffect(path) { extra = vm.load { api -> api.details(path) }.getOrDefault(emptyList()).toMap() }
    val more = extra
    val folder = path.substringBeforeLast('/', "")
    val albums = vm.albums.albums.filterValues { path in it }.keys

    @Composable
    fun Rule() = HorizontalDivider(Modifier.padding(vertical = 16.dp), thickness = 0.7.dp, color = Color.White.copy(alpha = 0.16f))

    Column(
        Modifier.fillMaxSize().background(Color.Black)
            .verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 130.dp)
    ) {
        Text(
            media?.modified?.takeIf { it > 0 }
                ?.let { SimpleDateFormat("MMMM d, yyyy 'at' HH:mm", Locale.getDefault()).format(Date((it * 1000).toLong())) }
                ?: path.substringAfterLast('/'),
            color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(6.dp))
        Text(path.substringAfterLast('/'), color = Color(0xFFD0D0D4), fontSize = 14.sp)
        Rule()
        Text(
            if (more == null) "Reading…" else more["Camera"].orEmpty().ifEmpty { "No camera information" },
            color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold
        )
        val lens = listOf("Lens", "Focal length", "Aperture", "Shutter", "ISO").mapNotNull { k ->
            more?.get(k)?.let { if (k == "ISO") "ISO $it" else it }
        }
        if (lens.isNotEmpty()) Text(lens.joinToString("  |  "), color = Faint, fontSize = 14.sp, modifier = Modifier.padding(top = 5.dp))
        val facts = listOfNotNull(
            more?.get("Dimensions")?.let { d ->
                val sides = d.split("×").map { it.trim().toLongOrNull() ?: 0L }
                val pixels = if (sides.size == 2) sides[0] * sides[1] else 0L
                if (pixels > 0) "${(pixels / 1_000_000f).roundToInt().coerceAtLeast(1)}MP  |  $d" else d
            },
            media?.size?.takeIf { it > 0 }?.let { Formatter.formatFileSize(context, it) },
            path.substringAfterLast('.', "").uppercase().ifEmpty { null }
        )
        Text(facts.joinToString("  |  "), color = Faint, fontSize = 14.sp, modifier = Modifier.padding(top = 5.dp))
        Rule()
        PanelRow(Icons.Default.CloudDone, "Original on ${vm.server.name}")
        Rule()
        PanelRow(Icons.Default.Folder, folder.ifEmpty { "Top of the drive" }, onClick = { onFolder(folder) })
        albums.forEach { name ->
            Rule()
            PanelRow(Icons.Default.PhotoAlbum, "In the album “$name”")
        }
        if (path in vm.favorites) {
            Rule()
            PanelRow(Icons.Default.Favorite, "In your favorites", tint = Accent)
        }
    }
}

@Composable
private fun PanelRow(icon: ImageVector, text: String, tint: Color = Color.White, onClick: (() -> Unit)? = null) {
    val feel = rememberFeel()
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable { feel(Feel.CLICK); onClick() } else Modifier),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
        Text(text, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 16.dp))
        if (onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Open", tint = Faint)
    }
}
