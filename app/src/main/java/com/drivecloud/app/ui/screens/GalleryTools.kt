@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.drivecloud.app.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import com.drivecloud.app.ui.components.GlassAlertDialog as AlertDialog
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.drivecloud.app.data.MediaFile
import com.drivecloud.app.ui.CloudViewModel
import com.drivecloud.app.ui.components.DcFilterChip
import com.drivecloud.app.ui.components.DcTextButton
import com.drivecloud.app.ui.components.Feel
import com.drivecloud.app.ui.components.rememberFeel
import com.drivecloud.app.ui.components.isVideoFile
import com.drivecloud.app.ui.components.rememberRemoteImage
import com.drivecloud.app.ui.theme.Accent
import com.drivecloud.app.ui.theme.Bright
import com.drivecloud.app.ui.theme.Muted
import com.drivecloud.app.ui.theme.OnAccent
import com.drivecloud.app.ui.theme.SurfaceLow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ---- sorting and grouping -------------------------------------------------------------------

enum class SortBy(val label: String) {
    NEWEST("Newest first"), OLDEST("Oldest first"), NAME("Name"), SIZE("Largest first")
}

enum class GroupBy(val label: String) { DAY("Day"), MONTH("Month"), YEAR("Year"), FOLDER("Folder"), NONE("None") }

object GalleryPrefs {
    private fun sp(c: Context) = c.getSharedPreferences("drivecloud_gallery", Context.MODE_PRIVATE)
    fun sort(c: Context) = runCatching { SortBy.valueOf(sp(c).getString("sort", "")!!) }.getOrDefault(SortBy.NEWEST)
    fun group(c: Context) = runCatching { GroupBy.valueOf(sp(c).getString("group", "")!!) }.getOrDefault(GroupBy.DAY)
    fun columns(c: Context) = sp(c).getInt("columns", 3).coerceIn(2, 7)
    fun hideAlbums(c: Context) = sp(c).getBoolean("hideAlbums", false)
    fun setHideAlbums(c: Context, on: Boolean) = sp(c).edit().putBoolean("hideAlbums", on).apply()
    fun save(c: Context, sort: SortBy, group: GroupBy, columns: Int) =
        sp(c).edit().putString("sort", sort.name).putString("group", group.name).putInt("columns", columns).apply()
}

class Section(val key: String, val label: String, val files: List<MediaFile>)

fun sectionsOf(files: List<MediaFile>, sort: SortBy, group: GroupBy): List<Section> {
    val sorted = when (sort) {
        SortBy.NEWEST -> files.sortedByDescending { it.modified }
        SortBy.OLDEST -> files.sortedBy { it.modified }
        SortBy.NAME -> files.sortedBy { it.path.substringAfterLast('/').lowercase() }
        SortBy.SIZE -> files.sortedByDescending { it.size }
    }
    if (group == GroupBy.NONE) return listOf(Section("all", "", sorted))
    val dayKey = SimpleDateFormat("yyyyMMdd", Locale.US)
    val monthKey = SimpleDateFormat("yyyyMM", Locale.US)
    val yearKey = SimpleDateFormat("yyyy", Locale.US)
    val dayName = SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault())
    val monthName = SimpleDateFormat("MMMM yyyy", Locale.getDefault())
    val today = dayKey.format(Date())
    val yesterday = dayKey.format(Date(System.currentTimeMillis() - 86_400_000L))
    fun date(f: MediaFile) = Date((f.modified * 1000).toLong())
    val grouped = sorted.groupBy {
        when (group) {
            GroupBy.DAY -> dayKey.format(date(it))
            GroupBy.MONTH -> monthKey.format(date(it))
            GroupBy.YEAR -> yearKey.format(date(it))
            else -> it.path.substringBeforeLast('/', "")
        }
    }
    return grouped.map { (key, list) ->
        val label = when (group) {
            GroupBy.DAY -> when (key) { today -> "Today"; yesterday -> "Yesterday"; else -> dayName.format(date(list.first())) }
            GroupBy.MONTH -> monthName.format(date(list.first()))
            GroupBy.YEAR -> key
            else -> key.substringAfterLast('/').ifEmpty { "Drive" }
        }
        Section(key, label, list)
    }
}

// ---- search ---------------------------------------------------------------------------------

private val searchDate = SimpleDateFormat("yyyy MMMM MMM d EEEE", Locale.ENGLISH)

/** "march 2025", "video", "screenshot", "favorites", a file or folder name: every word must fit. */
fun matchesQuery(file: MediaFile, query: String, favorites: Collection<String>): Boolean {
    val words = query.lowercase().split(' ', ',').filter { it.isNotBlank() }
    if (words.isEmpty()) return true
    val name = file.path.lowercase()
    val date = if (file.modified > 0) {
        searchDate.format(Date((file.modified * 1000).toLong())).lowercase()
    } else ""
    val movie = isMovie(file)
    return words.all { w ->
        when (w) {
            "video", "videos", "movie", "movies" -> movie
            "photo", "photos", "picture", "pictures", "image", "images" -> !movie
            "favorite", "favorites", "favourite", "favourites" -> file.path in favorites
            else -> name.contains(w) || date.contains(w)
        }
    }
}

// ---- memories ("on this day") ---------------------------------------------------------------

class Memory(val year: Int, val yearsAgo: Int, val files: List<MediaFile>)

fun memoriesOf(all: List<MediaFile>): List<Memory> {
    val now = Calendar.getInstance()
    val thisYear = now.get(Calendar.YEAR)
    val month = now.get(Calendar.MONTH)
    val day = now.get(Calendar.DAY_OF_MONTH)
    val cal = Calendar.getInstance()
    return all.filter { it.modified > 0 }.groupBy {
        cal.timeInMillis = (it.modified * 1000).toLong()
        val near = cal.get(Calendar.MONTH) == month && kotlin.math.abs(cal.get(Calendar.DAY_OF_MONTH) - day) <= 1
        if (near) cal.get(Calendar.YEAR) else -1
    }.filterKeys { it in 1990 until thisYear }
        .map { (year, list) -> Memory(year, thisYear - year, list) }
        .sortedBy { it.yearsAgo }
}

fun findMedia(vm: CloudViewModel, path: String): MediaFile? {
    val media = vm.library.media ?: return null
    return media.images.firstOrNull { it.path == path } ?: media.videos.firstOrNull { it.path == path }
}

// ---- sort and group dialog ------------------------------------------------------------------

@Composable
fun SortGroupDialog(sort: SortBy, group: GroupBy, onSort: (SortBy) -> Unit, onGroup: (GroupBy) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceLow,
        title = { Text("Sort and group", color = Bright) },
        text = {
            Column {
                Text("Sort by", color = Muted, fontSize = 12.sp)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SortBy.entries.forEach { DcFilterChip(selected = sort == it, onClick = { onSort(it) }, label = { Text(it.label) }) }
                }
                Spacer(Modifier.height(10.dp))
                Text("Group by", color = Muted, fontSize = 12.sp)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GroupBy.entries.forEach { DcFilterChip(selected = group == it, onClick = { onGroup(it) }, label = { Text(it.label) }) }
                }
            }
        },
        confirmButton = { DcTextButton(onClick = onDismiss) { Text("Done") } }
    )
}

// ---- fast scrollbar -------------------------------------------------------------------------

/** A handle on the right edge: drag it and a bubble names the month or day you are over. */
@Composable
fun FastScroll(state: LazyGridState, marks: List<Pair<Int, String>>, total: Int, modifier: Modifier = Modifier) {
    val feel = rememberFeel()
    val scope = rememberCoroutineScope()
    var trackH by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var dragTop by remember { mutableFloatStateOf(0f) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(state.isScrollInProgress, dragging) {
        if (state.isScrollInProgress || dragging) visible = true else { delay(1400); visible = false }
    }
    val marksNow by rememberUpdatedState(marks)
    val totalNow by rememberUpdatedState(total)
    val first by remember { derivedStateOf { state.firstVisibleItemIndex } }
    val seen by remember { derivedStateOf { state.layoutInfo.visibleItemsInfo.size } }
    val label = marks.lastOrNull { it.first <= first }?.second.orEmpty()
    val thumb = with(androidx.compose.ui.platform.LocalDensity.current) { 52.dp.toPx() }
    val span = (trackH - thumb).coerceAtLeast(1f)
    val top = if (dragging) dragTop else (first / (total - seen).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f) * span
    // Ends above the bar at the bottom of the screen
    Box(modifier.fillMaxHeight().padding(top = 12.dp, bottom = 130.dp).width(220.dp).onSizeChanged { trackH = it.height }) {
        AnimatedVisibility(visible = visible && total > 60, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                // Only the handle itself takes touches, so the pictures beside it can still be tapped
                androidx.compose.foundation.layout.Column(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset { IntOffset(0, top.toInt()) }
                        .padding(end = 6.dp)
                        .size(width = 34.dp, height = 52.dp)
                        .clip(CircleShape)
                        .background(if (dragging) Accent else Color(0xD9262628))
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragStart = { dragTop = top; dragging = true; feel(Feel.HOLD) },
                                onDragEnd = { dragging = false },
                                onDragCancel = { dragging = false }
                            ) { change, d ->
                                change.consume()
                                val room = (trackH - thumb).coerceAtLeast(1f)
                                dragTop = (dragTop + d).coerceIn(0f, room)
                                val index = (dragTop / room * (totalNow - 1)).toInt().coerceIn(0, (totalNow - 1).coerceAtLeast(0))
                                val was = marksNow.lastOrNull { it.first <= state.firstVisibleItemIndex }?.second
                                if (marksNow.lastOrNull { it.first <= index }?.second != was) feel(Feel.TICK)
                                scope.launch { state.scrollToItem(index) }
                            }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    val ink = if (dragging) OnAccent else Color.White
                    androidx.compose.material3.Icon(Icons.Default.ArrowDropUp, "Scroll quickly", tint = ink, modifier = Modifier.size(24.dp))
                    androidx.compose.material3.Icon(Icons.Default.ArrowDropDown, null, tint = ink, modifier = Modifier.size(24.dp))
                }
                if (dragging && label.isNotEmpty()) Text(
                    label, color = OnAccent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1,
                    modifier = Modifier.align(Alignment.TopEnd).offset { IntOffset(-52.dp.roundToPx(), top.toInt() + 6.dp.roundToPx()) }
                        .clip(CircleShape).background(Accent).padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }
    }
}

// ---- info, rename, share --------------------------------------------------------------------

@Composable
fun InfoSheet(vm: CloudViewModel, path: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val media = remember(path) { findMedia(vm, path) }
    var extra by remember(path) { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(path) {
        extra = vm.load { api -> api.details(path) }.getOrDefault(emptyList())
    }
    com.drivecloud.app.ui.components.GlassSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            Text(path.substringAfterLast('/'), color = Bright, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            Spacer(Modifier.height(12.dp))
            val rows = buildList {
                if (media != null && media.modified > 0) {
                    add("Date" to SimpleDateFormat("EEE, d MMM yyyy · HH:mm", Locale.getDefault()).format(Date((media.modified * 1000).toLong())))
                }
                if (media != null && media.size > 0) add("Size" to Formatter.formatFileSize(context, media.size))
                add("Folder" to path.substringBeforeLast('/', "").ifEmpty { "Drive" })
                add("Type" to path.substringAfterLast('.', "").uppercase())
                addAll(extra)
            }
            rows.forEach { (label, value) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text(label, color = Muted, modifier = Modifier.width(110.dp))
                    Text(value, color = Bright, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun RenameDialog(vm: CloudViewModel, path: String, onDismiss: () -> Unit) {
    val name = path.substringAfterLast('/')
    val dot = name.lastIndexOf('.')
    val ext = if (dot > 0) name.substring(dot) else ""
    var text by remember { mutableStateOf(if (dot > 0) name.substring(0, dot) else name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceLow,
        title = { Text("Rename", color = Bright) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it.take(120) }, singleLine = true,
                suffix = { Text(ext, color = Muted) }, modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            DcTextButton(
                onClick = { vm.rename(path, text.trim() + ext); onDismiss() },
                enabled = text.isNotBlank() && !text.contains('/') && !text.contains('\\')
            ) { Text("Rename") }
        },
        dismissButton = { DcTextButton(onClick = onDismiss) { Text("Cancel", color = Muted) } }
    )
}

/** Fetches the pictures into the cache and opens Android's share sheet. */
suspend fun sharePictures(vm: CloudViewModel, context: Context, paths: List<String>) {
    val pictures = paths.filter { !isVideoFile(it.substringAfterLast('/')) }.take(25)
    if (pictures.isEmpty()) {
        vm.showToast("Videos are large: save to the phone first, then share from there")
        return
    }
    vm.showToast("Getting ${pictures.size} to share…")
    val uris = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "share").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        pictures.mapNotNull { p ->
            val bytes = vm.fullImageAt(p) ?: return@mapNotNull null
            val file = File(dir, p.substringAfterLast('/')).apply { writeBytes(bytes) }
            FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        }
    }
    if (uris.isEmpty()) { vm.showToast("Couldn't get them from your PC"); return }
    val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        type = "image/*"
        if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris[0])
        else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

// ---- compare two pictures -------------------------------------------------------------------

@Composable
fun CompareDialog(vm: CloudViewModel, a: String, b: String, onDismiss: () -> Unit) {
    val feel = rememberFeel()
    var slide by remember { mutableStateOf(true) }
    var split by remember { mutableFloatStateOf(0.5f) }
    val first = rememberRemoteImage(key = vm.imageKey("full", a), sample = 2) { vm.fullImageAt(a) }
    val second = rememberRemoteImage(key = vm.imageKey("full", b), sample = 2) { vm.fullImageAt(b) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                DcTextButton(onClick = onDismiss) { Text("Close") }
                Spacer(Modifier.weight(1f))
                DcFilterChip(selected = slide, onClick = { feel(Feel.TICK); slide = true }, label = { Text("Slide") })
                Spacer(Modifier.width(8.dp))
                DcFilterChip(selected = !slide, onClick = { feel(Feel.TICK); slide = false }, label = { Text("Side by side") })
            }
            if (slide) {
                BoxWithConstraints(
                    Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            split = (change.position.x / size.width).coerceIn(0f, 1f)
                        }
                    }
                ) {
                    first?.let { Image(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                    second?.let {
                        Image(
                            it, null, contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().drawWithContent {
                                clipRect(left = size.width * split) { this@drawWithContent.drawContent() }
                            }
                        )
                    }
                    Box(
                        Modifier.fillMaxHeight().width(2.dp).background(Color.White)
                            .align(Alignment.CenterStart)
                            .offset { IntOffset((split * constraints.maxWidth).toInt(), 0) }
                    )
                }
            } else {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    first?.let { Image(it, null, contentScale = ContentScale.Fit, modifier = Modifier.weight(1f).fillMaxHeight()) }
                    second?.let { Image(it, null, contentScale = ContentScale.Fit, modifier = Modifier.weight(1f).fillMaxHeight()) }
                }
            }
            Text(
                if (slide) "Drag across to compare" else "${a.substringAfterLast('/')}  ·  ${b.substringAfterLast('/')}",
                color = Muted, fontSize = 12.sp, modifier = Modifier.padding(12.dp).align(Alignment.CenterHorizontally)
            )
        }
    }
}

