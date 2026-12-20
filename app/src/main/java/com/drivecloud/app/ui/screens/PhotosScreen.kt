@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.drivecloud.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Icon
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import com.drivecloud.app.ui.components.DcTextButton as TextButton
import com.drivecloud.app.ui.components.DcFilterChip as FilterChip
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecloud.app.data.MediaFile
import com.drivecloud.app.smart.Category
import com.drivecloud.app.transfer.Recents
import com.drivecloud.app.transfer.Transfers
import com.drivecloud.app.ui.CloudViewModel
import com.drivecloud.app.ui.Page
import com.drivecloud.app.ui.Photo
import com.drivecloud.app.ui.ViewerState
import com.drivecloud.app.ui.components.*
import com.drivecloud.app.ui.theme.Accent
import com.drivecloud.app.ui.theme.Bright
import com.drivecloud.app.ui.theme.Muted
import com.drivecloud.app.ui.theme.OnAccent
import com.drivecloud.app.ui.theme.Panel2
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A gallery in the phone-gallery sense: a titled set of pictures and videos. */
private class Shelf(val key: String, val title: String, val files: List<MediaFile>)

internal fun isMovie(file: MediaFile) = isVideoFile(file.path.substringAfterLast('/'))

/** Everything on the drive that is a picture or video, newest first. */
@Composable
private fun rememberEverything(vm: CloudViewModel): List<MediaFile> {
    val media = vm.library.media
    return remember(media) {
        (media?.images.orEmpty() + media?.videos.orEmpty()).sortedByDescending { it.modified }
    }
}

private fun shelfFiles(vm: CloudViewModel, context: android.content.Context, all: List<MediaFile>, key: String): List<MediaFile> {
    val byPath = all.associateBy { it.path }
    fun known(paths: List<String>) = paths.filter { it.substringAfterLast('/').let { n -> isImage(n) || isVideoFile(n) } }
        .map { byPath[it] ?: MediaFile(it, 0, 0.0) }
    return when {
        key == "recent" -> Recents.list(context, vm.server.id, vm.server.drive)
            .filter { it.path.substringAfterLast('/').let { n -> isImage(n) || isVideoFile(n) } }
            .map { MediaFile(it.path, 0, it.time / 1000.0) }
            .ifEmpty { all.take(100) }
        key.startsWith("memory:") -> memoriesOf(all).firstOrNull { it.year == key.removePrefix("memory:").toIntOrNull() }?.files.orEmpty()
        key == "fav" -> known(vm.favorites.toList())
        key == "videos" -> all.filter { isMovie(it) }
        key.startsWith("user:") -> known(vm.albums.albums[key.removePrefix("user:")].orEmpty())
        key.startsWith("folder:") -> all.filter { it.path.substringBeforeLast('/', "") == key.removePrefix("folder:") }
        else -> all
    }
}

private fun shelfTitle(key: String): String = when {
    key == "recent" -> "Recent"
    key.startsWith("memory:") -> {
        val ago = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) - (key.removePrefix("memory:").toIntOrNull() ?: 0)
        "On this day · ${if (ago == 1) "1 year" else "$ago years"} ago"
    }
    key == "fav" -> "Favorites"
    key == "videos" -> "Videos"
    key.startsWith("user:") -> key.removePrefix("user:")
    key.startsWith("folder:") -> key.removePrefix("folder:").substringAfterLast('/').ifEmpty { "Drive" }
    else -> "Pictures"
}

/** The Photos tab, laid out like a phone gallery: Pictures, Albums, Collections and More. */
@Composable
fun PhotosScreen(vm: CloudViewModel) {
    LaunchedEffect(vm.server.id, vm.server.drive, vm.online) { vm.sortLibrary() }
    val category = vm.smartCategory
    val album = vm.albumKey
    BackHandler(enabled = category != null || album != null) {
        if (category != null) vm.smartCategory = null else vm.albumKey = null
    }
    when {
        category != null -> CategoryGrid(vm, category)
        album != null -> AlbumPage(vm, album)
        else -> PhotosHome(vm)
    }
}

/** Newest first, without what was deleted a moment ago. */
@Composable
private fun rememberShown(vm: CloudViewModel): List<MediaFile> {
    val all = rememberEverything(vm)
    val gone = vm.gone
    return remember(all, gone) { if (gone.isEmpty()) all else all.filter { it.path !in gone } }
}

@Composable
private fun PhotosHome(vm: CloudViewModel) {
    val feel = rememberFeel()
    val context = LocalContext.current
    val library = vm.library
    val all = rememberShown(vm)
    val state = rememberGalleryState()
    var searching by rememberSaveable { mutableStateOf(false) }
    var filtering by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val memories = remember(all) { memoriesOf(all) }
    val favorites = vm.favorites.toList()
    val shown = remember(all, state.kind, state.query, favorites, state.hideAlbums, vm.albums) {
        galleryFiltered(all, state.kind, favorites.toSet(), state.query, hidden = state.hidden(vm.albums.albums))
    }
    val tab = vm.photoTab.coerceIn(0, 2)
    LaunchedEffect(tab) { if (tab != 0) state.done() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        PickOver(state, shown) {
        Row(Modifier.padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Photos", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Bright,
                    modifier = Modifier.clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {
                        Eggs.tap(context, "photos", feel)
                    }
                )
                Text(
                    when {
                        library.running && library.total > library.done -> "Your PC is sorting · ${library.done} of ${library.total}"
                        library.error != null -> library.error.orEmpty()
                        else -> "${shown.size} ${if (state.kind == Kind.ALL) "items" else state.kind.label.substringBefore(" &").lowercase()}"
                    },
                    color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            RoundButton(Icons.Default.Search, "Search", tint = if (searching) Accent else Bright) {
                searching = !searching
                if (searching) vm.photoTab = 0 else state.query = ""
            }
            Spacer(Modifier.width(10.dp))
            Box {
                RoundButton(Icons.Default.FilterList, "Filter", tint = if (state.kind != Kind.ALL) Accent else Bright) { filtering = true }
                GlassMenu(filtering, { filtering = false }) {
                    Kind.entries.forEachIndexed { i, k ->
                        item(k.label, k.icon, checked = k == state.kind) { state.kind = k; vm.photoTab = 0 }
                        if (i == 0) divider()
                    }
                    if (vm.albums.albums.isNotEmpty()) {
                        divider()
                        item(if (state.hideAlbums) "Show custom albums" else "Hide custom albums", Icons.Default.PhotoAlbum, checked = state.hideAlbums) {
                            state.flipAlbums()
                        }
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Box {
                RoundButton(Icons.Default.MoreVert, "More") { menu = true }
                GlassMenu(menu, { menu = false }) {
                    item("Select", Icons.Default.Checklist) { vm.photoTab = 0; state.picking = true }
                    item("Sort and group", Icons.Default.SwapVert) { vm.photoTab = 0; state.sorting = true }
                    item("${state.columns} in a row", Icons.Default.GridView, keep = true) {
                        state.columns = if (state.columns >= 7) 2 else state.columns + 1
                        state.save()
                    }
                    if (!library.running) item("Look again", Icons.Default.Refresh) { vm.sortLibrary(fresh = true) }
                }
            }
        }
        AnimatedVisibility(visible = searching, enter = expandVertically(spring(0.8f, 500f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            androidx.compose.material3.OutlinedTextField(
                value = state.query, onValueChange = { state.query = it.take(60) }, singleLine = true, shape = CircleShape,
                placeholder = { Text("Try “video”, “march 2024”, a name or a folder", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            )
        }
        PillTabs(
            labels = listOf("Photos", "Albums", "Explore"),
            selected = tab,
            onSelect = { vm.photoTab = it },
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
        )
        }
        AnimatedContent(
            targetState = tab,
            modifier = Modifier.weight(1f),
            transitionSpec = {
                val forward = targetState > initialState
                (slideInHorizontally(tween(260)) { if (forward) it / 6 else -it / 6 } + fadeIn(tween(240))) togetherWith
                    (slideOutHorizontally(tween(180)) { if (forward) -it / 6 else it / 6 } + fadeOut(tween(120)))
            },
            label = "photo-tab"
        ) { now ->
            when (now) {
                0 -> PictureGrid(vm, all, "No pictures or videos found yet.", state, memories)
                1 -> Box(Modifier.padding(horizontal = 12.dp)) { AlbumsTab(vm, all) }
                else -> Box(Modifier.padding(horizontal = 12.dp)) { ExploreTab(vm) }
            }
        }
    }
}

// ---- albums

@Composable
private fun AlbumsTab(vm: CloudViewModel, all: List<MediaFile>) {
    val context = LocalContext.current
    val landed = Transfers.landedCount
    val shelves = remember(all, vm.albums, vm.favorites.size, landed) {
        buildList {
            add(Shelf("recent", "Recent", shelfFiles(vm, context, all, "recent")))
            if (vm.favorites.isNotEmpty()) add(Shelf("fav", "Favorites", shelfFiles(vm, context, all, "fav")))
            val videos = all.filter { isMovie(it) }
            if (videos.isNotEmpty()) add(Shelf("videos", "Videos", videos))
            vm.albums.albums.keys.forEach { add(Shelf("user:$it", it, shelfFiles(vm, context, all, "user:$it"))) }
            all.groupBy { it.path.substringBeforeLast('/', "") }
                .map { (folder, files) -> Shelf("folder:$folder", folder.substringAfterLast('/').ifEmpty { "Drive" }, files) }
                .sortedByDescending { it.files.first().modified }
                .forEach { add(it) }
        }.filter { it.files.isNotEmpty() }
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize().fadingEdges(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 200.dp, start = 4.dp, end = 4.dp)
    ) {
        items(shelves, key = { it.key }) { shelf ->
            AlbumTile(vm, shelf, Modifier.animateItem())
        }
        if (vm.server.canWrite) {
            item(key = "manage") {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(0.9f).clip(RoundedCornerShape(24.dp)).background(Panel2)
                        .clickable { vm.page = Page.ALBUMS },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Collections, null, tint = Accent, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.height(6.dp))
                        Text("Make or edit albums", color = Bright, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumTile(vm: CloudViewModel, shelf: Shelf, modifier: Modifier) {
    val feel = rememberFeel()
    val cover = shelf.files.firstOrNull { !isMovie(it) } ?: shelf.files.first()
    val picture = rememberRemoteImage(key = vm.imageKey("thumb", cover.path), sample = vm.prefs.thumbQuality.sample) {
        vm.thumbAt(cover.path)
    }
    Box(
        modifier.fillMaxWidth().aspectRatio(0.9f).clip(RoundedCornerShape(24.dp)).background(Panel2)
            .clickable { feel(Feel.CLICK); vm.albumKey = shelf.key }
    ) {
        if (picture != null) Image(picture, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)), startY = 250f)
            )
        )
        Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
            Text(shelf.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${shelf.files.size}", color = Color(0xFFE0E0E0), fontSize = 12.sp)
        }
    }
}

@Composable
private fun AlbumPage(vm: CloudViewModel, key: String) {
    val context = LocalContext.current
    val all = rememberShown(vm)
    val landed = Transfers.landedCount
    val files = remember(all, key, landed, vm.albums, vm.favorites.size, vm.gone) {
        shelfFiles(vm, context, all, key).filter { it.path !in vm.gone }
    }
    val state = rememberGalleryState(everything = true)
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        PickOver(state, files) {
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassBackButton(onClick = { vm.albumKey = null })
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(shelfTitle(key), fontSize = 21.sp, fontWeight = FontWeight.SemiBold, color = Bright, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${files.size} items", color = Muted, fontSize = 13.sp)
            }
            RoundButton(Icons.Default.SwapVert, "Sort and group") { state.sorting = true }
            Spacer(Modifier.width(10.dp))
            RoundButton(Icons.Default.Checklist, "Select") { state.picking = true }
        }
        }
        PictureGrid(vm, files, "Nothing in this album yet.", state)
    }
}

// ---- explore: shortcuts, then what the pictures show

@Composable
private fun ExploreTab(vm: CloudViewModel) {
    val feel = rememberFeel()
    class Entry(val icon: androidx.compose.ui.graphics.vector.ImageVector, val color: Color, val label: String, val go: () -> Unit)
    val entries = buildList {
        add(Entry(Icons.Default.Movie, Color(0xFF9B7BFF), "Videos") { vm.albumKey = "videos" })
        add(Entry(Icons.Default.Favorite, Color(0xFFFF4D5E), "Favorites") { vm.albumKey = "fav" })
        add(Entry(Icons.Default.Schedule, Color(0xFF2F8CFF), "Recently added") { vm.albumKey = "recent" })
        add(Entry(Icons.Default.PictureAsPdf, Color(0xFFFF7A1A), "PDFs") { vm.smartCategory = Category.PDFS })
        if (vm.server.canWrite) {
            add(Entry(Icons.Default.DeleteOutline, Color(0xFF8E8E93), "Recently deleted") { vm.page = Page.TRASH })
            add(Entry(Icons.Default.CleaningServices, Color(0xFF22C03C), "Clean up") { vm.page = Page.CLEAN })
        }
    }
    val shown = Category.entries.filter { it != Category.VIDEOS && it != Category.PDFS && vm.library.filesIn(it).isNotEmpty() }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 200.dp, start = 4.dp, end = 4.dp)
    ) {
        items(entries, key = { it.label }) { entry ->
            Row(
                Modifier.clip(RoundedCornerShape(20.dp)).background(com.drivecloud.app.ui.theme.Panel)
                    .clickable { feel(Feel.CLICK); entry.go() }.padding(horizontal = 14.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(entry.icon, contentDescription = null, tint = entry.color, modifier = Modifier.size(24.dp))
                Text(entry.label, color = Bright, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp))
            }
        }
        item(key = "head", span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(start = 6.dp, top = 14.dp, bottom = 4.dp)) {
                Text("What's in your photos", color = Bright, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                if (shown.isEmpty()) Text(
                    if (vm.library.running) "Your PC is sorting your photos…" else "Nothing sorted yet. Use “Look again” in the menu at the top.",
                    color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
        itemsIndexed(shown, key = { _, c -> c.name }) { index, category -> CategoryTile(vm, category, index, Modifier.animateItem()) }
    }
}
