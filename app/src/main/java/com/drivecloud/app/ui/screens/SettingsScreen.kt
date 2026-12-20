package com.drivecloud.app.ui.screens

import com.drivecloud.app.ui.Creator
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateContentSize
import kotlinx.coroutines.launch
import com.drivecloud.app.ui.components.FreeUpSpaceControls
import com.drivecloud.app.data.Online
import android.Manifest
import android.app.KeyguardManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Delete
import com.drivecloud.app.ui.components.DcButton as Button
import androidx.compose.material3.ButtonDefaults
import com.drivecloud.app.ui.components.DcFilterChip as FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.drivecloud.app.ui.components.DcOutlinedButton as OutlinedButton
import androidx.compose.material3.OutlinedTextField
import com.drivecloud.app.ui.components.DcSwitch as Switch
import androidx.compose.material3.Text
import com.drivecloud.app.ui.components.DcTextButton as TextButton
import androidx.compose.runtime.*
import com.drivecloud.app.ui.components.Eggs
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecloud.app.auth.AuthManager
import com.drivecloud.app.data.Server
import com.drivecloud.app.data.Servers
import com.drivecloud.app.transfer.Camera
import com.drivecloud.app.ui.CloudViewModel
import com.drivecloud.app.transfer.LinkService
import com.drivecloud.app.ui.DownloadDest
import com.drivecloud.app.ui.HapticLevel
import com.drivecloud.app.ui.MotionLevel
import com.drivecloud.app.ui.Page
import com.drivecloud.app.ui.PingState
import com.drivecloud.app.ui.SortMode
import com.drivecloud.app.ui.ThumbQuality
import com.drivecloud.app.ui.components.ConfirmDialog
import com.drivecloud.app.ui.components.Feel
import com.drivecloud.app.ui.components.feel
import com.drivecloud.app.ui.components.rememberFeel
import com.drivecloud.app.ui.components.clearPreviewCache
import com.drivecloud.app.ui.components.glass
import com.drivecloud.app.ui.components.BackupHealthCard
import com.drivecloud.app.ui.components.BackupRulesControls
import com.drivecloud.app.ui.components.OcrControls
import com.drivecloud.app.ui.components.rim
import com.drivecloud.app.ui.components.specular
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.graphics.Brush
import com.drivecloud.app.ui.components.previewCacheKb
import com.drivecloud.app.ui.components.rememberRemoteImage
import com.drivecloud.app.ui.theme.Accent
import com.drivecloud.app.ui.theme.AccentChoice
import com.drivecloud.app.ui.theme.BgStyle
import com.drivecloud.app.ui.theme.BgSpeed
import com.drivecloud.app.ui.components.ColorPickerDialog
import com.drivecloud.app.ui.theme.Look
import com.drivecloud.app.ui.theme.SpeedChoice
import com.drivecloud.app.ui.theme.ThemeChoice
import com.google.firebase.auth.FirebaseAuth
import com.drivecloud.app.ui.theme.AppBg
import com.drivecloud.app.ui.theme.Bright
import com.drivecloud.app.ui.theme.Muted

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import com.drivecloud.app.transfer.BackupRules
import com.drivecloud.app.ui.components.BackdropPreview
import com.drivecloud.app.ui.components.GlassBackButton
import com.drivecloud.app.ui.components.LocalMotion
import com.drivecloud.app.ui.theme.Geist

private val Blue = Color(0xFF2F8CFF)
private val Green = Color(0xFF22C03C)
private val Amber = Color(0xFFFFB020)
private val Orange = Color(0xFFFF7A1A)
private val Purple = Color(0xFF9B7BFF)
private val Pink = Color(0xFFFF5C93)

/** Every page of Settings. The words help the search find it. */
private enum class SetPage(val title: String, val icon: ImageVector, val color: Color, val words: String) {
    ACCOUNT("Account", Icons.Default.Person, Blue, "google sign out email profile"),
    COMPUTERS("Computers and friends", Icons.Default.Computer, Blue, "pc mac pair connect address friend watch qr reachable test tailscale"),
    BACKUP("Backup", Icons.Default.CloudUpload, Blue, "camera photos folder drive wifi health save"),
    RULES("Backup rules and alerts", Icons.Default.Schedule, Green, "charging quiet hours pause layout month album warn weekly summary notification"),
    SPACE("Free up space", Icons.Default.CleaningServices, Orange, "delete phone keep timer storage remove"),
    MOVING("Uploads and downloads", Icons.Default.SwapVert, Green, "save location folder pictures movies"),
    WORDS("Search inside files", Icons.Default.FindInPage, Purple, "ocr text pdf screenshot words scan"),
    THEME("Themes and colors", Icons.Default.Palette, Orange, "black dark light ocean accent picker custom tint glass blur"),
    BACKGROUND("Moving background", Icons.Default.Wallpaper, Pink, "animation aurora waves bubbles stars snow rain fireflies lava orbits speed wallpaper"),
    MOTION("Animation and vibration", Icons.Default.Vibration, Blue, "motion speed haptic feedback reduced"),
    FILES("Files and previews", Icons.Default.Folder, Amber, "sort order name date size type descending thumbnail cache"),
    ABOUT("About and updates", Icons.Default.Info, Blue, "version upgrade count made by license creator")
}

@Composable
fun SettingsScreen(vm: CloudViewModel) {
    var page by rememberSaveable { mutableStateOf<SetPage?>(null) }
    BackHandler(enabled = page != null) { page = null }
    val still = LocalMotion.current == MotionLevel.OFF
    AnimatedContent(
        targetState = page,
        transitionSpec = {
            val deeper = targetState != null
            if (still) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            else (slideInHorizontally(spring(0.9f, 380f)) { if (deeper) it / 3 else -it / 5 } + fadeIn(tween(200))) togetherWith
                (slideOutHorizontally(spring(0.95f, 420f)) { if (deeper) -it / 5 else it / 3 } + fadeOut(tween(130)))
        },
        label = "settings"
    ) { shown ->
        if (shown == null) SettingsHome(vm) { page = it } else SettingsPage(vm, shown) { page = null }
    }
}

// ---- the first page: a big title, search, the account, and cards of rows

@Composable
private fun SettingsHome(vm: CloudViewModel, open: (SetPage) -> Unit) {
    val prefs = vm.prefs
    val context = LocalContext.current
    BackupRules.load(context)
    var query by rememberSaveable { mutableStateOf("") }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) vm.showToast("Notifications are off in Android settings")
    }
    val eggFeel = rememberFeel()

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 44.dp, end = 16.dp, bottom = 190.dp)
    ) {
        Text(
            "Settings", color = Bright, fontSize = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp,
            modifier = Modifier.padding(start = 10.dp)
                .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {
                    Eggs.tap(context, "settings", eggFeel)
                }
        )
        Spacer(Modifier.height(18.dp))
        SearchPill(query) { query = it }
        Spacer(Modifier.height(18.dp))

        val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        if (words.isNotEmpty()) {
            val hits = SetPage.entries.filter { p -> words.all { p.words.contains(it) || p.title.contains(it, true) } }
            if (hits.isEmpty()) Text("Nothing called “${query.trim()}”", color = Muted, modifier = Modifier.padding(10.dp))
            else RowCard { hits.forEachIndexed { i, p -> NavRow(p.icon, p.color, p.title, "", last = i == hits.lastIndex) { open(p) } } }
        } else Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Rise(0) { Profile { open(SetPage.ACCOUNT) } }

            Online.update?.let { found ->
                val scope = rememberCoroutineScope()
                RowCard {
                    NavRow(Icons.Default.SystemUpdate, Green, "Version ${found.version} is ready", "Update", last = true) {
                        vm.showToast("Downloading the update")
                        scope.launch { Online.install(context, found)?.let { vm.showToast(it) } }
                    }
                }
            }

            @Composable
            fun Go(p: SetPage, value: String = "", last: Boolean = false) = NavRow(p.icon, p.color, p.title, value, last) { open(p) }

            Rise(1) {
                RowCard {
                    if (prefs.backupOn) SwitchRow(Icons.Default.PauseCircle, Amber, "Pause backup", null, BackupRules.paused) {
                        BackupRules.setPaused(context, it)
                    }
                    Go(SetPage.COMPUTERS, vm.server.name)
                    Go(SetPage.BACKUP, if (!prefs.backupOn) "Off" else if (BackupRules.paused) "Paused" else "On")
                    SwitchRow(Icons.Default.NotificationsActive, Blue, "Tell me when my PC starts", null, prefs.connectAlerts, last = true) { on ->
                        prefs.setConnectAlerts(on)
                        LinkService.update(context)
                        if (on && Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
            Rise(2) {
                RowCard {
                    Go(SetPage.THEME, Look.theme.label)
                    Go(SetPage.BACKGROUND, Look.bgStyle.label)
                    Go(SetPage.MOTION, last = true)
                }
            }
            Rise(3) {
                RowCard {
                    Go(SetPage.RULES)
                    Go(SetPage.SPACE)
                    Go(SetPage.MOVING)
                    Go(SetPage.WORDS, last = true)
                }
            }
            Rise(4) {
                RowCard {
                    Go(SetPage.FILES)
                    SwitchRow(Icons.Default.Fingerprint, Green, "App lock", null, prefs.appLock) { on ->
                        val secured = context.getSystemService(KeyguardManager::class.java).isDeviceSecure
                        if (on && !secured) vm.showToast("Set a screen lock in Android settings first") else prefs.setAppLock(on)
                    }
                    SwitchRow(
                        Icons.Default.CameraAlt, Purple, "Creator mode", "Camera details, and sorting folders by day", Creator.on, last = true
                    ) { Creator.set(context, it) }
                }
            }
            Rise(5) { RowCard { Go(SetPage.ABOUT, Online.version(context), last = true) } }
        }
    }
}

// ---- the pages behind the rows

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsPage(vm: CloudViewModel, page: SetPage, onBack: () -> Unit) {
    val prefs = vm.prefs
    val context = LocalContext.current
    val view = LocalView.current
    val uriHandler = LocalUriHandler.current
    var urlDraft by remember(vm.server.id, vm.server.url) { mutableStateOf(vm.server.url) }
    var folderDraft by remember(prefs.uploadFolder) { mutableStateOf(prefs.uploadFolder) }
    var cacheKb by remember { mutableIntStateOf(previewCacheKb()) }
    var removing by remember { mutableStateOf<Server?>(null) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassBackButton(onClick = onBack)
            Spacer(Modifier.width(14.dp))
            Text(page.title, color = Bright, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 190.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            when (page) {
                SetPage.ACCOUNT -> Account()

                SetPage.COMPUTERS -> Section("Your PCs", "Files go straight between this phone and your own computer.") {
                    Servers.all.forEach { server ->
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.switchServer(server.id) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                                if (server.id == vm.server.id) {
                                    Icon(Icons.Default.Check, contentDescription = "In use", tint = Accent)
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(server.name, color = Bright, fontWeight = FontWeight.Medium)
                                Text(
                                    server.url.removePrefix("http://") + when {
                                        server.token.isEmpty() -> " · not paired"
                                        !server.canWrite -> " · read-only"
                                        else -> ""
                                    },
                                    color = Muted,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { removing = server }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove", tint = Muted)
                            }
                        }
                    }
                    Primary("Connect a PC (QR code)") { vm.page = Page.CONNECT }
                    Primary("Watch a friend's drive (QR or pass code)") { vm.page = Page.CONNECT }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val dot = when (vm.pingState) {
                            PingState.OK -> Color(0xFF6EE7A0)
                            PingState.TESTING -> Color(0xFFFFD166)
                            PingState.FAIL -> Color(0xFFFF6B6B)
                            PingState.IDLE -> Muted
                        }
                        Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            when (vm.pingState) {
                                PingState.OK -> "Reachable"
                                PingState.TESTING -> "Testing…"
                                PingState.FAIL -> "Not reachable"
                                PingState.IDLE -> if (vm.online) "Connected" else "Not tested"
                            },
                            color = Bright,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = { vm.testConnection() }) { Text("Test") }
                    }
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = { urlDraft = it },
                        label = { Text("Address of the PC in use") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (urlDraft.trim() != vm.server.url) Primary("Save address") { vm.saveServerUrl(urlDraft) }
                }

                SetPage.BACKUP -> {
                    Section("Backup") { BackupControls(vm) }
                    Section("Health") { BackupHealthCard(vm) }
                }

                SetPage.RULES -> Section("Rules and alerts") { BackupRulesControls() }

                SetPage.SPACE -> Section("This phone") { FreeUpSpaceControls() }

                SetPage.MOVING -> {
                    Section("Upload") {
                        OutlinedTextField(
                            value = folderDraft,
                            onValueChange = { folderDraft = it },
                            label = { Text("Upload folder on the drive") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (folderDraft != prefs.uploadFolder) {
                            Primary("Save folder") {
                                prefs.setUploadFolder(folderDraft)
                                folderDraft = prefs.uploadFolder
                            }
                        }
                    }
                    Section("Save downloads to") {
                        ChoiceRow(
                            options = DownloadDest.entries.map { it to it.label },
                            selected = prefs.downloadDest,
                            onSelect = { prefs.setDownloadDest(it) }
                        )
                    }
                }

                SetPage.WORDS -> Section("On your PC") { OcrControls(vm) }

                SetPage.THEME -> {
                    Section("Theme") {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf(
                                Triple(ThemeChoice.BLACK, Icons.Default.DarkMode, "Saves battery"),
                                Triple(ThemeChoice.DARK, Icons.Default.Water, "Deep teal"),
                                Triple(ThemeChoice.LIGHT, Icons.Default.LightMode, "Bright")
                            ).forEach { (choice, icon, note) ->
                                ModeCard(icon, choice.label, note, Look.theme == choice, Modifier.weight(1f)) { Look.set(context, theme = choice) }
                            }
                        }
                    }
                    Section("Accent color") {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            AccentChoice.entries.forEach { choice ->
                                val color = if (Look.colors.light) choice.light else choice.dark
                                Box(
                                    Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(color)
                                        .clickable {
                                            view.feel(Feel.TICK, prefs.haptics)
                                            Look.set(context, accent = choice, custom = null)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (Look.accent == choice && Look.custom == null) {
                                        Icon(Icons.Default.Check, contentDescription = choice.label, tint = Look.colors.onAccent)
                                    }
                                }
                            }
                        }
                        var picking by remember { mutableStateOf(false) }
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .clickable { view.feel(Feel.CLICK, prefs.haptics); picking = true }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(40.dp).clip(CircleShape).background(
                                    Look.custom?.let { Brush.linearGradient(listOf(it, it)) }
                                        ?: Brush.sweepGradient((0..6).map { Color.hsv(it * 60f, 0.85f, 1f) })
                                ),
                                contentAlignment = Alignment.Center
                            ) { if (Look.custom != null) Icon(Icons.Default.Check, null, tint = Look.colors.onAccent) }
                            Column(Modifier.padding(start = 12.dp)) {
                                Text("Pick your own color", color = Bright)
                                Text("Any shade, with a color wheel", color = Muted, fontSize = 12.sp)
                            }
                        }
                        if (picking) ColorPickerDialog(
                            start = Look.custom ?: Look.colors.accent,
                            onPick = { Look.set(context, custom = it) },
                            onDismiss = { picking = false }
                        )
                        Toggle("Tint the whole app with it", Look.tintBackground) { Look.set(context, tint = it) }
                    }
                    Section("Bars") {
                        Toggle("Frosted glass bars", Look.blur) { Look.set(context, blur = it) }
                    }
                }

                SetPage.BACKGROUND -> {
                    Section("Style", "Tap one to use it behind the whole app.") {
                        BgStyle.entries.chunked(3).forEach { line ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                line.forEach { style -> BackdropCard(style, Modifier.weight(1f)) { Look.set(context, bgStyle = style) } }
                                repeat(3 - line.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    Section("Speed") {
                        ChoiceRow(BgSpeed.entries.map { it to it.label }, Look.bgSpeed) { Look.set(context, bgSpeed = it) }
                        Text(
                            when (prefs.motion) {
                                MotionLevel.OFF -> "Motion is off in “Animation and vibration”, so backgrounds stand still."
                                MotionLevel.REDUCED -> "Motion is reduced, so backgrounds move at half speed."
                                else -> "They pause while a photo or video covers the screen, and when you leave the app."
                            },
                            color = Muted, fontSize = 12.sp
                        )
                    }
                }

                SetPage.MOTION -> {
                    Section("Animation speed") {
                        ChoiceRow(SpeedChoice.entries.map { it to it.label }, Look.speed) { Look.set(context, speed = it) }
                    }
                    Section("Motion") {
                        ChoiceRow(
                            listOf(MotionLevel.FULL to "Full", MotionLevel.REDUCED to "Reduced", MotionLevel.OFF to "Off"), prefs.motion
                        ) { prefs.setMotion(it) }
                    }
                    Section("Vibration") {
                        ChoiceRow(HapticLevel.entries.map { it to it.label }, prefs.haptics) {
                            prefs.setHaptics(it)
                            view.feel(Feel.SUCCESS, it)  // a sample of the new setting
                        }
                    }
                }

                SetPage.FILES -> {
                    Section("Sort files by") {
                        ChoiceRow(
                            listOf(SortMode.NAME to "Name", SortMode.DATE to "Date", SortMode.SIZE to "Size", SortMode.TYPE to "Type"),
                            prefs.sortMode
                        ) { prefs.setSortMode(it) }
                        Toggle("Descending", prefs.sortDesc) { prefs.setSortDesc(it) }
                    }
                    Section("Previews") {
                        Text("Thumbnail quality", color = Bright)
                        ChoiceRow(ThumbQuality.entries.map { it to it.label }, prefs.thumbQuality) { prefs.setThumbQuality(it) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Preview cache: ${if (cacheKb < 1024) "$cacheKb KB" else "%.1f MB".format(cacheKb / 1024f)}",
                                color = Muted,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(onClick = {
                                clearPreviewCache()
                                cacheKb = previewCacheKb()
                            }) {
                                Text("Clear")
                            }
                        }
                    }
                }

                SetPage.ABOUT -> {
                    Section("App updates") {
                        val context = androidx.compose.ui.platform.LocalContext.current
                        val scope = androidx.compose.runtime.rememberCoroutineScope()
                        var status by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
                        Text("You have Drive Cloud ${Online.version(context)}", color = Bright, fontSize = 14.sp)
                        val found = Online.update
                        if (found != null) {
                            Text("Version ${found.version} is ready on GitHub.", color = Accent, fontSize = 14.sp)
                            Primary("Update to ${found.version}") {
                                status = "Downloading…"
                                scope.launch { status = Online.install(context, found) ?: "Follow Android's install screen" }
                            }
                        } else {
                            Primary("Check for updates") {
                                status = "Checking…"
                                scope.launch {
                                    status = if (!Online.checkForUpdate(context)) "Couldn't check. Is the internet on?"
                                    else if (Online.update == null) "You have the latest version" else ""
                                }
                            }
                        }
                        if (status.isNotEmpty()) Text(status, color = Muted, fontSize = 13.sp)
                    }
                    Section("About") {
                        val context = androidx.compose.ui.platform.LocalContext.current
                        val scope = androidx.compose.runtime.rememberCoroutineScope()
                        var counted by androidx.compose.runtime.remember {
                            androidx.compose.runtime.mutableStateOf(Online.counting(context))
                        }
                        Online.usersNow?.let { Text("$it using Drive Cloud now", color = Accent, fontSize = 14.sp) }
                        Toggle("Count me in the anonymous user total", counted) {
                            counted = it
                            Online.setCounting(context, it)
                        }
                        Text("Drive Cloud for Android ${Online.version(context)}", color = Bright)
                        Text("Made by Aveesha Senevirathne and Senal Gunarathna with Claude", color = Bright, fontSize = 14.sp)
                        OutlinedButton(onClick = { uriHandler.openUri("https://x.com/AveeshaSen") }) {
                            Text("@AveeshaSen on X")
                        }
                        Text("Geist font is licensed under the SIL Open Font License.", color = Muted, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    removing?.let { server ->
        ConfirmDialog(
            title = "Remove ${server.name}?",
            text = "This phone will forget it. To block the phone, also remove it on the PC.",
            confirm = "Remove",
            onConfirm = { vm.removeServer(server.id) },
            onDismiss = { removing = null }
        )
    }
}

// ---- pieces

/** Things slide up one after another the first time the page is shown. */
@Composable
private fun Rise(index: Int, content: @Composable () -> Unit) {
    val still = LocalMotion.current == MotionLevel.OFF
    var seen by rememberSaveable { mutableStateOf(still) }
    val shown = remember { Animatable(if (seen) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!seen) {
            kotlinx.coroutines.delay(index * 45L)
            seen = true
        }
        shown.animateTo(1f, spring(0.82f, 260f))
    }
    Box(
        Modifier.graphicsLayer {
            alpha = shown.value.coerceIn(0f, 1f)
            translationY = (1f - shown.value) * 40.dp.toPx()
        }
    ) { content() }
}

/** The flat grey card the rows sit in. */
@Composable
private fun RowCard(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Look.colors.surface), content = content
)

@Composable
private fun SearchPill(value: String, onChange: (String) -> Unit) {
    val feel = rememberFeel()
    Row(
        Modifier.fillMaxWidth().height(50.dp).clip(CircleShape).background(Look.colors.surface)
            .border(1.dp, Bright.copy(alpha = 0.08f), CircleShape).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Search, contentDescription = null, tint = Muted, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text("Search", color = Muted, fontSize = 16.sp)
            BasicTextField(
                value, onChange, singleLine = true, modifier = Modifier.fillMaxWidth(),
                textStyle = TextStyle(color = Bright, fontSize = 16.sp, fontFamily = Geist), cursorBrush = SolidColor(Accent)
            )
        }
        if (value.isNotEmpty()) Icon(
            Icons.Default.Close, contentDescription = "Clear", tint = Muted,
            modifier = Modifier.clip(CircleShape).clickable { feel(Feel.TICK); onChange("") }.padding(4.dp).size(20.dp)
        )
    }
}

@Composable
private fun RowShell(icon: ImageVector, color: Color, last: Boolean, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 18.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(18.dp))
            content()
        }
        if (!last) HorizontalDivider(Modifier.padding(start = 62.dp, end = 16.dp), thickness = 0.7.dp, color = Bright.copy(alpha = 0.10f))
    }
}

/** A row that opens something: what is chosen now in grey, and an arrow. */
@Composable
private fun NavRow(icon: ImageVector, color: Color, title: String, value: String, last: Boolean = false, onClick: () -> Unit) {
    val feel = rememberFeel()
    RowShell(icon, color, last, { feel(Feel.CLICK); onClick() }) {
        Text(title, color = Bright, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) Text(
            value, color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp).widthIn(max = 130.dp)
        )
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
            tint = Muted.copy(alpha = 0.7f), modifier = Modifier.size(22.dp)
        )
    }
}

/** A row with a switch. The whole row can be tapped. */
@Composable
private fun SwitchRow(
    icon: ImageVector, color: Color, title: String, note: String?, on: Boolean, last: Boolean = false, onChange: (Boolean) -> Unit
) {
    val feel = rememberFeel()
    RowShell(icon, color, last, { feel(if (on) Feel.SWITCH_OFF else Feel.SWITCH_ON); onChange(!on) }) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = Bright, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (note != null) Text(note, color = Muted, fontSize = 12.sp)
        }
        Switch(checked = on, onCheckedChange = onChange)
    }
}

/** The Google account this phone is signed in with. */
@Composable
private fun Profile(onClick: () -> Unit) {
    val feel = rememberFeel()
    val user = remember { runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull() } ?: return
    RowCard {
        Row(Modifier.fillMaxWidth().clickable { feel(Feel.CLICK); onClick() }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(user.displayName ?: user.email ?: "?", 60)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    user.displayName ?: "Signed in", color = Bright, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Text("Account and sign-in", color = Muted, fontSize = 13.sp)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Muted, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun Avatar(name: String, size: Int) = Box(
    Modifier.size(size.dp).clip(CircleShape).background(Accent), contentAlignment = Alignment.Center
) { Text(name.take(1).uppercase(), color = Look.colors.onAccent, fontSize = (size * 0.42f).sp, fontWeight = FontWeight.Bold) }

@Composable
private fun Account() {
    val context = LocalContext.current
    val user = remember { runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull() }
    var leaving by remember { mutableStateOf(false) }
    Section("Google account", "Your paired PCs stay on this phone when you sign out.") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(user?.displayName ?: user?.email ?: "?", 52)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(user?.displayName ?: "Not signed in", color = Bright, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                Text(user?.email.orEmpty(), color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        OutlinedButton(onClick = { leaving = true }) { Text("Sign out") }
    }
    if (leaving) ConfirmDialog(
        title = "Sign out?",
        text = "You'll need to sign in with Google again to use the app. Your paired PCs stay on this phone.",
        confirm = "Sign out",
        onConfirm = {
            AuthManager.signOut(context)
            (context as? android.app.Activity)?.recreate()
        },
        onDismiss = { leaving = false }
    )
}

/** A choice with a picture: the chosen one is outlined and lit in the accent color. */
@Composable
private fun ModeCard(icon: ImageVector, label: String, note: String, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val feel = rememberFeel()
    val shape = RoundedCornerShape(20.dp)
    val fill by animateColorAsState(if (chosen) Accent.copy(alpha = 0.18f) else Look.colors.surfaceHigh, label = "fill")
    val tint by animateColorAsState(if (chosen) Accent else Bright, label = "tint")
    val grow by animateFloatAsState(if (chosen) 1.12f else 1f, spring(0.45f, 420f), label = "grow")
    Column(
        modifier.clip(shape).background(fill).border(1.5.dp, if (chosen) Accent else Color.Transparent, shape)
            .clickable { feel(Feel.TICK); onClick() }.padding(vertical = 16.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(30.dp).graphicsLayer { scaleX = grow; scaleY = grow })
        Spacer(Modifier.height(10.dp))
        Text(label, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Text(note, color = Muted, fontSize = 11.sp, maxLines = 1)
    }
}

/** A live little window on one background. */
@Composable
private fun BackdropCard(style: BgStyle, modifier: Modifier, onClick: () -> Unit) {
    val feel = rememberFeel()
    val chosen = Look.bgStyle == style
    val shape = RoundedCornerShape(18.dp)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.72f).clip(shape).background(AppBg)
                .border(if (chosen) 2.dp else 1.dp, if (chosen) Accent else Bright.copy(alpha = 0.12f), shape)
                .clickable { feel(Feel.TICK); onClick() }
        ) {
            BackdropPreview(style, Modifier.fillMaxSize())
            if (chosen) Box(
                Modifier.align(Alignment.BottomEnd).padding(8.dp).size(22.dp).clip(CircleShape).background(Accent),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Default.Check, contentDescription = "In use", tint = Look.colors.onAccent, modifier = Modifier.size(15.dp)) }
        }
        Spacer(Modifier.height(6.dp))
        Text(style.label, color = if (chosen) Accent else Muted, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val feel = rememberFeel()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable { feel(if (checked) Feel.SWITCH_OFF else Feel.SWITCH_ON); onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Bright, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Primary(label: String, onClick: () -> Unit) {
    Button(onClick = onClick, colors = ButtonDefaults.buttonColors(containerColor = Bright, contentColor = AppBg)) {
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}

/** A quiet label, a card of controls, and an optional note underneath. */
@Composable
private fun Section(title: String, note: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(title, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Look.colors.surface)
                .animateContentSize(spring(0.85f, 420f)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), content = content
        )
        if (note != null) Text(note, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
    }
}

/** One of a few: a sliding grey pill when they fit on a line, chips when they don't. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    val feel = rememberFeel()
    if (options.size > 4) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, label) ->
                FilterChip(selected = selected == value, onClick = { onSelect(value) }, label = { Text(label) })
            }
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth().clip(CircleShape).background(Look.colors.surfaceHigh).padding(4.dp)) {
        val slot = maxWidth / options.size
        val index = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
        val x by animateDpAsState(slot * index, spring(0.72f, 420f), label = "choice")
        Box(
            Modifier.offset(x = x).width(slot).height(40.dp).clip(CircleShape)
                .background(Bright.copy(alpha = if (Look.colors.light) 0.14f else 0.24f))
        )
        Row {
            options.forEach { (value, label) ->
                Box(
                    Modifier.weight(1f).height(40.dp).clip(CircleShape).clickable { if (value != selected) feel(Feel.TICK); onSelect(value) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = if (value == selected) Bright else Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}
