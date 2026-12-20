@file:OptIn(ExperimentalFoundationApi::class)

package com.drivecloud.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecloud.app.data.MediaFile
import com.drivecloud.app.ui.CloudViewModel
import com.drivecloud.app.ui.Photo
import com.drivecloud.app.ui.ViewerState
import com.drivecloud.app.ui.components.*
import com.drivecloud.app.ui.theme.Accent
import com.drivecloud.app.ui.theme.Bright
import com.drivecloud.app.ui.theme.Look
import com.drivecloud.app.ui.theme.Muted
import com.drivecloud.app.ui.theme.OnAccent
import com.drivecloud.app.ui.theme.Panel2
import kotlinx.coroutines.launch
import kotlin.math.abs

/** What the grid shows. Screenshots are kept out of the main view so they don't bury the rest. */
enum class Kind(val label: String, val icon: ImageVector) {
    ALL("All", Icons.Default.PhotoLibrary),
    PHOTOS("Photos", Icons.Default.Photo),
    VIDEOS("Videos", Icons.Default.Movie),
    SCREENSHOTS("Screenshots & screen recordings", Icons.Default.Screenshot),
    FAVORITES("Favorites", Icons.Default.FavoriteBorder),
    EDITED("Edited", Icons.Default.Edit)
}

internal fun isScreenshot(file: MediaFile): Boolean {
    val path = file.path
    val name = path.substringAfterLast('/')
    return name.startsWith("Screenshot", ignoreCase = true) || name.startsWith("Screen_Recording", ignoreCase = true) ||
        name.startsWith("Screenrecord", ignoreCase = true) || name.startsWith("Record_", ignoreCase = true) ||
        path.contains("/Screen recordings/", ignoreCase = true) ||
        path.contains("/Screenshots/", ignoreCase = true) || path.startsWith("Screenshots/", ignoreCase = true)
}

/**
 * The one list behind the header count, the grid and the viewer. [everything] is for an album: what
 * is in it is shown whole, screenshots included.
 */
internal fun galleryFiltered(
    files: List<MediaFile>, kind: Kind, favorites: Collection<String>, query: String, everything: Boolean = false,
    /** Left out of the main view: what is in albums the user made, when that is asked for. */
    hidden: Set<String> = emptySet()
): List<MediaFile> {
    // Someone who types "screenshot" wants to see them
    val shots = everything || query.contains("screenshot", ignoreCase = true)
    return files.filter {
        (kind == Kind.FAVORITES || it.path !in hidden) && when (kind) {
            Kind.ALL -> shots || !isScreenshot(it)
            Kind.PHOTOS -> !isMovie(it) && (shots || !isScreenshot(it))
            Kind.VIDEOS -> isMovie(it)
            Kind.SCREENSHOTS -> isScreenshot(it)
            Kind.FAVORITES -> it.path in favorites
            // What the editor here and the ones on phones add to the name of a copy
            Kind.EDITED -> it.path.substringAfterLast('/').let { n ->
                n.contains("(edited)", true) || n.contains("_edited", true) || n.contains("-edited", true) || n.contains("-EDIT", true)
            }
        } && matchesQuery(it, query, favorites)
    }
}

/** What one gallery page is showing and what is picked in it. */
@Stable
class GalleryState(private val context: android.content.Context, val everything: Boolean) {
    var kind by mutableStateOf(Kind.ALL)
    var query by mutableStateOf("")
    var sort by mutableStateOf(GalleryPrefs.sort(context))
    var group by mutableStateOf(GalleryPrefs.group(context))
    var columns by mutableIntStateOf(GalleryPrefs.columns(context))
    var sorting by mutableStateOf(false)
    var hideAlbums by mutableStateOf(GalleryPrefs.hideAlbums(context))
        private set

    fun flipAlbums() {
        hideAlbums = !hideAlbums
        GalleryPrefs.setHideAlbums(context, hideAlbums)
    }

    /** The pictures in the user's own albums, while those are kept out of the main view. */
    fun hidden(albums: Map<String, List<String>>): Set<String> =
        if (hideAlbums && !everything) albums.values.flatMapTo(HashSet()) { it } else emptySet()

    /** Picking can be on with nothing picked yet, after "Select" in the menu. */
    var picking by mutableStateOf(false)
    var selected by mutableStateOf<Set<String>>(emptySet())

    fun pick(paths: Set<String>) {
        selected = paths
        if (paths.isNotEmpty()) picking = true
    }

    fun toggle(path: String) {
        pick(if (path in selected) selected - path else selected + path)
        if (selected.isEmpty()) picking = false
    }

    fun done() {
        picking = false
        selected = emptySet()
    }

    fun save() = GalleryPrefs.save(context, sort, group, columns)
}

@Composable
fun rememberGalleryState(everything: Boolean = false): GalleryState {
    val context = LocalContext.current
    return remember(everything) { GalleryState(context, everything) }
}

/**
 * Picking a run of pictures with one finger. It starts with a long press, or with a sideways swipe
 * once picking is on. Everything between the first picture and the finger is picked; going back
 * lets go of it again. Starting on a picture that is already picked clears instead.
 */
internal class DragSelect(private val grid: LazyGridState, private val state: GalleryState, private val feel: (Feel) -> Unit) {
    var active by mutableStateOf(false)
        private set
    var finger = Offset.Zero
        private set
    /** Where the finger was when it started; the edges only scroll once it has really moved. */
    var moved = false
        private set
    var order: List<String> = emptyList()
    var places: Map<String, Int> = emptyMap()
    private var anchor = -1
    private var last = -1
    private var base: Set<String> = emptySet()
    private var adding = true

    fun begin(path: String, at: Offset?) {
        val i = places[path] ?: return
        base = state.selected
        adding = path !in base
        anchor = i
        last = i
        moved = false
        if (at != null) finger = at
        active = true
        apply()
    }

    fun beginAt(at: Offset) {
        val i = indexAt(at) ?: return
        finger = at
        begin(order[i], at)
        moved = true
    }

    fun follow(at: Offset, slop: Float) {
        if (!moved && (at - finger).getDistance() < slop) return
        moved = true
        finger = at
        update()
    }

    /** Looks again at what is under the finger: it moved, or the grid scrolled beneath it. */
    fun update() {
        if (!active) return
        val i = indexAt(finger) ?: return
        if (i == last) return
        last = i
        feel(Feel.TICK)
        apply()
    }

    fun end() {
        if (active && state.selected.isEmpty()) state.picking = false
        active = false
    }

    private fun apply() {
        if (anchor !in order.indices || last !in order.indices) return
        val run = order.subList(minOf(anchor, last), maxOf(anchor, last) + 1)
        state.pick(if (adding) base + run else base - run.toSet())
    }

    /** The picture under [at], or the nearest one when the finger is over a heading or a gap. */
    private fun indexAt(at: Offset): Int? {
        val info = grid.layoutInfo
        val y = at.y + info.viewportStartOffset
        var best: Int? = null
        var near = Float.MAX_VALUE
        for (item in info.visibleItemsInfo) {
            val i = places[item.key as? String ?: continue] ?: continue
            val dx = maxOf(item.offset.x - at.x, 0f, at.x - (item.offset.x + item.size.width))
            val dy = maxOf(item.offset.y - y, 0f, y - (item.offset.y + item.size.height))
            val d = dx * dx + dy * dy * 4f
            if (d < near) { near = d; best = i }
        }
        return best
    }
}

@Composable
internal fun PictureGrid(
    vm: CloudViewModel,
    files: List<MediaFile>,
    emptyText: String,
    state: GalleryState,
    memories: List<Memory> = emptyList()
) {
    val context = LocalContext.current
    val feel = rememberFeel()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val collapsed = remember { mutableStateListOf<String>() }
    var asking by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var album by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var comparing by remember { mutableStateOf<Pair<String, String>?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    val columns = state.columns
    val group = state.group
    val picking = state.picking

    val favorites = vm.favorites.toList()
    val shown = remember(files, state.kind, favorites, state.query, state.hideAlbums, vm.albums) {
        galleryFiltered(files, state.kind, favorites.toSet(), state.query, state.everything, state.hidden(vm.albums.albums))
    }
    val sections = remember(shown, state.sort, group) { sectionsOf(shown, state.sort, group) }
    // In the order they are on screen: the viewer swipes through exactly these
    val ordered = remember(sections) { sections.flatMap { it.files } }
    val showMemories = memories.isNotEmpty() && state.query.isBlank() && state.kind == Kind.ALL
    val collapsedKeys = collapsed.toList()
    val marks = remember(sections, collapsedKeys, group, showMemories) {
        var i = if (showMemories) 1 else 0
        sections.map { s ->
            val at = i
            i += (if (group == GroupBy.NONE) 0 else 1) + (if (s.key in collapsedKeys) 0 else s.files.size)
            at to s.label
        } to i
    }
    val gridState = rememberLazyGridState()
    val drag = remember(gridState, state) { DragSelect(gridState, state, feel) }
    remember(sections, collapsedKeys) {
        drag.order = sections.filter { it.key !in collapsedKeys }.flatMap { s -> s.files.map { it.path } }
        drag.places = drag.order.withIndex().associate { (i, p) -> p to i }
        0
    }

    // The bottom bar of the app makes room while pictures are being picked
    DisposableEffect(picking) {
        vm.picking = picking
        onDispose { vm.picking = false }
    }
    BackHandler(enabled = picking) { state.done() }
    // What was deleted or moved elsewhere can't stay picked
    LaunchedEffect(ordered) {
        if (state.selected.isNotEmpty()) {
            val here = ordered.mapTo(HashSet()) { it.path }
            if (!here.containsAll(state.selected)) state.selected = state.selected.filterTo(LinkedHashSet()) { it in here }
        }
    }
    // Holding the finger near the top or bottom keeps the grid moving, faster towards the edge
    LaunchedEffect(drag.active) {
        val zone = with(density) { 96.dp.toPx() }
        val most = with(density) { 22.dp.toPx() }
        while (drag.active) {
            withFrameNanos { }
            val height = gridState.layoutInfo.viewportSize.height.toFloat()
            val low = height - zone * 1.6f
            val y = drag.finger.y
            val speed = when {
                !drag.moved || height <= 0f -> 0f
                y < zone -> -((zone - y) / zone).coerceIn(0f, 1f) * most
                y > low -> ((y - low) / zone).coerceIn(0f, 1f) * most
                else -> 0f
            }
            if (speed != 0f) {
                gridState.scrollBy(speed)
                drag.update()
            }
        }
    }

    fun open(file: MediaFile) {
        feel(Feel.CLICK)
        vm.viewer = ViewerState(
            ordered.map { Photo(it.path.substringAfterLast('/'), it.path) },
            ordered.indexOfFirst { it.path == file.path }.coerceAtLeast(0)
        )
    }

    // Pinching the grid: spread to make pictures bigger, squeeze for smaller. Past either end the
    // headings change too, so squeezing far enough turns days into months and months into years.
    fun finer() {
        when {
            state.columns > 2 -> { state.columns--; feel(Feel.TICK) }
            state.group == GroupBy.YEAR -> { state.group = GroupBy.MONTH; feel(Feel.CLICK) }
            state.group == GroupBy.MONTH -> { state.group = GroupBy.DAY; feel(Feel.CLICK) }
        }
        state.save()
    }
    fun coarser() {
        when {
            state.columns < 7 -> { state.columns++; feel(Feel.TICK) }
            state.group == GroupBy.DAY -> { state.group = GroupBy.MONTH; feel(Feel.CLICK) }
            state.group == GroupBy.MONTH -> { state.group = GroupBy.YEAR; feel(Feel.CLICK) }
        }
        state.save()
    }

    // What the bar of actions looks through; only kept while it is there
    val under = rememberLiquidSource()
    under.active = picking
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(columns),
            modifier = Modifier
                .fillMaxSize()
                .liquidSource(under)
                .semantics { contentDescription = "Pictures" }
                .pointerInput(drag) {
                    awaitEachGesture {
                        // Watched before the pictures and the scrolling see it, so a run can take over
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var zoom = 1f
                        var decided = false
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) {
                                    if (drag.active) event.changes.forEach { it.consume() }
                                    break
                                }
                                if (pressed.size >= 2) {
                                    decided = true
                                    zoom *= event.calculateZoom()
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    if (zoom > 1.3f) { finer(); zoom = 1f } else if (zoom < 0.75f) { coarser(); zoom = 1f }
                                    continue
                                }
                                val finger = pressed.first()
                                if (!drag.active && !decided && state.picking) {
                                    val d = finger.position - down.position
                                    if (d.getDistance() > viewConfiguration.touchSlop) {
                                        decided = true
                                        if (abs(d.x) > abs(d.y) * 1.3f) drag.beginAt(down.position)
                                    }
                                }
                                if (drag.active) {
                                    drag.follow(finger.position, viewConfiguration.touchSlop)
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        } finally {
                            drag.end()
                        }
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(bottom = 200.dp)
        ) {
            if (showMemories) {
                item(key = "memories", span = { GridItemSpan(maxLineSpan) }) { Memories(vm, memories) }
            }
            if (shown.isEmpty()) {
                item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        when {
                            state.query.isNotBlank() -> "Nothing matches “${state.query}”."
                            state.kind == Kind.ALL -> emptyText
                            else -> "Nothing in ${state.kind.label.lowercase()} here."
                        },
                        color = Muted, modifier = Modifier.padding(20.dp)
                    )
                }
            }
            sections.forEach { section ->
                val closed = section.key in collapsedKeys
                if (group != GroupBy.NONE) {
                    item(key = "head-${section.key}", span = { GridItemSpan(maxLineSpan) }) {
                        Heading(section, closed, picking, section.files.all { it.path in state.selected }, onTap = {
                            feel(Feel.TICK)
                            if (closed) collapsed.remove(section.key) else collapsed.add(section.key)
                        }, onPick = { all ->
                            feel(if (picking) Feel.TICK else Feel.HOLD)
                            val paths = section.files.map { it.path }
                            state.pick(if (all) state.selected + paths else state.selected - paths.toSet())
                        })
                    }
                }
                if (!closed) {
                    items(section.files, key = { it.path }) { file ->
                        Cell(
                            vm, file, picking = picking, picked = file.path in state.selected, big = columns <= 4,
                            onClick = { if (picking) { feel(Feel.TICK); state.toggle(file.path) } else open(file) },
                            onLong = { feel(Feel.HOLD); drag.begin(file.path, null) },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }
        // The heading of what is under the top edge stays visible while scrolling
        val first by remember(marks) {
            derivedStateOf {
                val at = gridState.firstVisibleItemIndex
                if (at > 0) marks.first.lastOrNull { it.first <= at }?.second.orEmpty() else ""
            }
        }
        if (group != GroupBy.NONE && first.isNotEmpty() && !picking) {
            Text(
                first, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 8.dp)
                    .clip(CircleShape).background(Color(0xB3000000)).padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }
        if (!drag.active) FastScroll(gridState, marks.first, marks.second, Modifier.align(Alignment.TopEnd))

        AnimatedVisibility(
            visible = picking,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(spring(0.78f, 380f)) { it } + fadeIn(tween(160)),
            exit = slideOutVertically(tween(200)) { it } + fadeOut(tween(140))
        ) {
            val count = state.selected.size
            val one = state.selected.singleOrNull()
            ActionBar(under) {
                ActionButton(Icons.Default.Share, "Share", count > 0) {
                    val paths = state.selected.toList(); state.done()
                    scope.launch { sharePictures(vm, context, paths) }
                }
                if (!vm.server.isPass) ActionButton(Icons.Default.Download, "Save", count > 0) {
                    state.selected.forEach { vm.download(it) }
                    vm.showToast("Saving $count to this phone")
                    state.done()
                }
                if (vm.server.canWrite) {
                    ActionButton(Icons.Default.LibraryAdd, "Album", count > 0) { album = true }
                    ActionButton(Icons.Default.DeleteOutline, "Delete", count > 0) {
                        // A few can be brought back with Undo; a lot asks first
                        if (count > 20) asking = true else { feel(Feel.HEAVY); vm.delete(state.selected.toList()); state.done() }
                    }
                }
                Box {
                    ActionButton(Icons.Default.MoreHoriz, "More", count > 0) { menu = true }
                    GlassMenu(menu, { menu = false }) {
                        val movie = one != null && isVideoFile(one.substringAfterLast('/'))
                        if (vm.server.canWrite) {
                            val all = state.selected.all { it in vm.favorites }
                            item(if (all) "Remove from favorites" else "Add to favorites", if (all) Icons.Default.HeartBroken else Icons.Default.FavoriteBorder) {
                                vm.changeLibrary(if (all) "Removed from favorites" else "Added to favorites", "favorite", state.selected.toList(), on = !all)
                                state.done()
                            }
                        }
                        if (one != null) item("Details", Icons.Default.Info) { info = one }
                        if (count == 2 && state.selected.none { isVideoFile(it.substringAfterLast('/')) }) {
                            item("Compare", Icons.Default.Compare) { val (a, b) = state.selected.toList(); comparing = a to b }
                        }
                        if (vm.server.canWrite) {
                            if (one != null) {
                                item("Rename", Icons.Default.DriveFileRenameOutline) { renaming = one }
                                if (!movie) item("Edit", Icons.Default.Edit) { editing = one }
                            }
                            item("Hide in the Safe", Icons.Default.Lock) { vm.moveToSafe(state.selected.toList()); state.done() }
                        }
                        divider()
                        item("Invert the selection", Icons.Default.Flip) {
                            state.selected = ordered.mapNotNullTo(LinkedHashSet()) { f -> f.path.takeIf { it !in state.selected } }
                        }
                    }
                }
            }
        }
    }

    if (state.sorting) {
        SortGroupDialog(state.sort, group, { state.sort = it; state.save() }, { state.group = it; state.save() }) { state.sorting = false }
    }
    if (album) AlbumPicker(vm, state.selected.toList()) { album = false; state.done() }
    renaming?.let { RenameDialog(vm, it) { renaming = null; state.done() } }
    comparing?.let { (a, b) -> CompareDialog(vm, a, b) { comparing = null } }
    editing?.let { PhotoEditor(vm, it) { editing = null; state.done() } }
    info?.let { InfoSheet(vm, it) { info = null } }
    if (asking) {
        ConfirmDialog(
            title = "Delete ${state.selected.size} items?",
            text = "They move to the drive's trash, where you can put them back.",
            confirm = "Delete",
            onConfirm = { vm.delete(state.selected.toList()); state.done() },
            onDismiss = { asking = false }
        )
    }
}

@Composable
private fun Heading(section: Section, closed: Boolean, picking: Boolean, all: Boolean, onTap: () -> Unit, onPick: (Boolean) -> Unit) {
    val turn by animateFloatAsState(if (closed) -90f else 0f, spring(0.7f, 420f), label = "turn")
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = { if (picking) onPick(!all) else onTap() }, onLongClick = { onPick(!all) })
            .padding(start = 18.dp, end = 14.dp, top = 20.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(section.label, color = Bright, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        Text("  ${section.files.size}", color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (picking) Tick(all) else Icon(
            Icons.Default.ExpandMore, if (closed) "Open" else "Close", tint = Muted,
            // As big as the tick that takes its place, so the heading keeps its height
            modifier = Modifier.size(24.dp).graphicsLayer { rotationZ = turn }
        )
    }
}

/** The round mark that says whether something is picked. */
@Composable
private fun Tick(on: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier.size(24.dp).clip(CircleShape).background(if (on) Accent else Color(0x59000000))
            .border(1.6.dp, if (on) Accent else Color.White.copy(alpha = 0.85f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(visible = on, enter = scaleIn(spring(0.5f, 600f)), exit = scaleOut()) {
            Icon(Icons.Default.Check, null, tint = OnAccent, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun Cell(
    vm: CloudViewModel,
    file: MediaFile,
    picking: Boolean,
    picked: Boolean,
    big: Boolean,
    onClick: () -> Unit,
    onLong: () -> Unit,
    modifier: Modifier
) {
    val source = remember { MutableInteractionSource() }
    // A picked picture shrinks a little and its corners round, then springs back
    val inset by animateDpAsState(if (picked) 9.dp else 0.dp, spring(0.62f, 520f), label = "inset")
    val corner by animateDpAsState(if (picked) 14.dp else 0.dp, spring(0.8f, 520f), label = "corner")
    val picture = rememberRemoteImage(key = vm.imageKey("thumb", file.path), sample = vm.prefs.thumbQuality.sample) {
        vm.thumbAt(file.path)
    }
    val movie = isMovie(file)
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .background(if (picked) Accent.copy(alpha = 0.22f) else Panel2)
            .semantics {
                selected = picked
                contentDescription = (if (movie) "Video " else "Picture ") + file.path.substringAfterLast('/')
            }
            .combinedClickable(interactionSource = source, indication = null, onClick = onClick, onLongClick = onLong)
    ) {
        Box(Modifier.fillMaxSize().padding(inset.coerceAtLeast(0.dp)).clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))) {
            if (picture != null) Image(
                picture, null, contentScale = ContentScale.Crop,
                modifier = Modifier.photoThumb(file.path, visible = vm.viewer?.current != file.path).fillMaxSize().pressFeedback(source)
            )
            if (movie) Box(
                Modifier.align(Alignment.BottomStart).padding(6.dp).clip(CircleShape).background(Color(0x8C000000)).padding(3.dp)
            ) { Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(if (big) 18.dp else 12.dp)) }
            if (big && file.path in vm.favorites) Icon(
                Icons.Default.Favorite, null, tint = Color.White, modifier = Modifier.align(Alignment.BottomEnd).padding(7.dp).size(15.dp)
            )
        }
        if (picking) Tick(picked, Modifier.align(Alignment.TopEnd).padding(6.dp).then(if (big) Modifier else Modifier.graphicsLayer { scaleX = 0.7f; scaleY = 0.7f }))
    }
}

/** "On this day": pictures from earlier years around today's date. */
@Composable
private fun Memories(vm: CloudViewModel, memories: List<Memory>) {
    val feel = rememberFeel()
    Column(Modifier.padding(top = 8.dp)) {
        Text("On this day", color = Bright, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.padding(start = 18.dp, bottom = 10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            memories.forEach { memory ->
                val cover = memory.files.firstOrNull { !isMovie(it) } ?: memory.files.first()
                val picture = rememberRemoteImage(key = vm.imageKey("thumb", cover.path), sample = vm.prefs.thumbQuality.sample) {
                    vm.thumbAt(cover.path)
                }
                Box(
                    Modifier.size(width = 120.dp, height = 150.dp).clip(RoundedCornerShape(22.dp)).background(Panel2)
                        .clickable { feel(Feel.CLICK); vm.albumKey = "memory:${memory.year}" }
                ) {
                    if (picture != null) Image(picture, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xB3000000))))
                    Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                        Text(
                            if (memory.yearsAgo == 1) "1 year ago" else "${memory.yearsAgo} years ago",
                            color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp
                        )
                        Text("${memory.files.size} · ${memory.year}", color = Color(0xFFE0E0E0), fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

// ---- the round buttons and floating bars shared by the gallery and the viewer

@Composable
internal fun RoundButton(
    icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color = Bright, enabled: Boolean = true, onClick: () -> Unit
) {
    val feel = rememberFeel()
    Box(
        modifier.size(46.dp).graphicsLayer { alpha = if (enabled) 1f else 0.4f }.barStyle(CircleShape)
            .clickable(enabled = enabled) { feel(Feel.CLICK); onClick() },
        contentAlignment = Alignment.Center
    ) { Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(23.dp)) }
}

@Composable
internal fun ActionBar(under: LiquidSource, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.navigationBarsPadding().padding(horizontal = 14.dp, vertical = 12.dp).fillMaxWidth()
            .frosted(RoundedCornerShape(34.dp), under).padding(horizontal = 6.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically, content = content
    )
}

@Composable
internal fun ActionButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val feel = rememberFeel()
    Column(
        Modifier.width(62.dp).height(58.dp).graphicsLayer { alpha = if (enabled) 1f else 0.35f }.clip(RoundedCornerShape(24.dp))
            .clickable(enabled = enabled) { feel(Feel.CLICK); onClick() },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = Bright, modifier = Modifier.size(23.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = Bright, fontSize = 11.sp, maxLines = 1)
    }
}

/**
 * Puts the picking header over the usual one. The usual one keeps its place underneath, because the
 * pictures must not move while a finger is already on them.
 */
@Composable
internal fun PickOver(state: GalleryState, shown: List<MediaFile>, usual: @Composable ColumnScope.() -> Unit) {
    Box {
        Column(content = usual)
        androidx.compose.animation.AnimatedVisibility(
            visible = state.picking, modifier = Modifier.matchParentSize(), enter = fadeIn(tween(160)), exit = fadeOut(tween(140))
        ) {
            Box(
                // Touches must not reach the buttons it covers
                Modifier.fillMaxSize().background(Look.colors.bg).clickable(remember { MutableInteractionSource() }, indication = null) { }
            ) { PickHeader(state, shown) }
        }
    }
}

/** The header while picking: cancel, how many and how big, and all or none. */
@Composable
internal fun PickHeader(state: GalleryState, shown: List<MediaFile>) {
    val feel = rememberFeel()
    val bytes = remember(state.selected, shown) { shown.filter { it.path in state.selected }.sumOf { it.size } }
    val all = shown.isNotEmpty() && state.selected.size >= shown.size
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RoundButton(Icons.Default.Close, "Cancel") { state.done() }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            AnimatedContent(
                state.selected.size, label = "count",
                transitionSpec = {
                    val up = targetState > initialState
                    (slideInVertically(tween(160)) { if (up) it / 2 else -it / 2 } + fadeIn(tween(160))) togetherWith
                        (slideOutVertically(tween(120)) { if (up) -it / 2 else it / 2 } + fadeOut(tween(90)))
                }
            ) { n -> Text(if (n == 0) "Select items" else "$n selected", color = Bright, fontSize = 21.sp, fontWeight = FontWeight.SemiBold) }
            Text(
                if (bytes > 0) formatSize(bytes) else "Swipe across pictures to pick many",
                color = Muted, fontSize = 12.sp, maxLines = 1
            )
        }
        DcTextButton(onClick = {
            feel(Feel.CLICK)
            if (all) state.selected = emptySet() else state.pick(shown.mapTo(LinkedHashSet()) { it.path })
        }) { Text(if (all) "None" else "All", color = Accent) }
    }
}
