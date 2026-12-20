package com.drivecloud.app.ui.components

import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.drivecloud.app.transfer.Camera
import com.drivecloud.app.transfer.Cleanup
import com.drivecloud.app.transfer.PhoneMedia
import com.drivecloud.app.ui.AppPrefs
import com.drivecloud.app.ui.theme.Accent
import com.drivecloud.app.ui.theme.Bright
import com.drivecloud.app.ui.theme.Muted
import com.drivecloud.app.ui.theme.OnAccent
import com.drivecloud.app.ui.theme.Panel2
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Pick the pictures that must never be removed from this phone, whatever the timer says. */
@Composable
fun KeepPicker(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val feel = rememberFeel()
    val pinned = remember { mutableStateListOf<Long>().apply { addAll(Cleanup.pinned(context)) } }
    val photos by produceState<List<PhoneMedia>?>(null) {
        value = withContext(Dispatchers.IO) {
            Camera.find(context, 0, AppPrefs(context).backupCameraOnly).sortedByDescending { it.added }.take(800)
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF0B0F10)).statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text("Keep on this phone", color = Bright, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("Tap the pictures that must never be removed · ${pinned.size} kept", color = Muted, fontSize = 12.sp)
                }
                DcTextButton(onClick = onDismiss) { Text("Done") }
            }
            val list = photos
            if (list == null) Text("Loading…", color = Muted, modifier = Modifier.padding(16.dp))
            else if (list.isEmpty()) Text("No pictures found on this phone.", color = Muted, modifier = Modifier.padding(16.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(list.orEmpty(), key = { it.id }) { item ->
                    val on = item.id in pinned
                    val thumb by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, item.id) {
                        value = withContext(Dispatchers.IO) {
                            runCatching { context.contentResolver.loadThumbnail(item.source.uri, Size(240, 240), null).asImageBitmap() }.getOrNull()
                        }
                    }
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(Panel2)
                            .clickable {
                                feel(if (on) Feel.SWITCH_OFF else Feel.SWITCH_ON)
                                if (on) pinned.remove(item.id) else pinned.add(item.id)
                                Cleanup.setPinned(context, item.id, !on)
                            }
                    ) {
                        thumb?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(5.dp).size(24.dp).clip(CircleShape)
                                .background(if (on) Accent else Color(0x66000000)),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Default.Star, null, tint = if (on) OnAccent else Color.White, modifier = Modifier.size(16.dp)) }
                    }
                }
            }
        }
    }
}
