package com.drivecloud.app.ui.theme

import android.content.Context
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecloud.app.R

val Geist = FontFamily(
    Font(R.font.geist_regular, FontWeight.Normal),
    Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
    Font(R.font.geist_bold, FontWeight.Bold)
)

enum class ThemeChoice(val label: String) { BLACK("Black"), DARK("Ocean"), LIGHT("Light") }

enum class AccentChoice(val label: String, val dark: Color, val light: Color) {
    SKY("Sky", Color(0xFF8FD3EA), Color(0xFF1B6F99)),
    VIOLET("Violet", Color(0xFFC0AEFF), Color(0xFF5B46C9)),
    MINT("Mint", Color(0xFF7FE7C4), Color(0xFF10745A)),
    CORAL("Coral", Color(0xFFFF9E8A), Color(0xFFB93F27)),
    GOLD("Gold", Color(0xFFFFD173), Color(0xFF8A5E00)),
    ROSE("Rose", Color(0xFFFF9BC4), Color(0xFFB02E6B)),
    RED("Red", Color(0xFFFF8A8A), Color(0xFFB3261E)),
    ORANGE("Orange", Color(0xFFFFB067), Color(0xFF9C4F00)),
    LIME("Lime", Color(0xFFC6F26B), Color(0xFF4C6B00)),
    TEAL("Teal", Color(0xFF5FE0D6), Color(0xFF00696B)),
    BLUE("Blue", Color(0xFF8AB4FF), Color(0xFF1F55C7)),
    SILVER("Silver", Color(0xFFD7DEE5), Color(0xFF3C4752))
}

/** The moving picture behind the screens. */
enum class BgStyle(val label: String) {
    GLOW("Soft glow"), AURORA("Aurora"), WAVES("Waves"), BUBBLES("Bubbles"), STARS("Stars"),
    FIREFLIES("Fireflies"), LAVA("Lava lamp"), SNOW("Snow"), RAIN("Rain"), RIPPLE("Ripples"), FLOW("Flow"),
    ORBITS("Orbits"), NETWORK("Network"), GRID("Horizon"), PLAIN("Still")
}

/** How fast the background moves. Fast and Turbo also redraw more often, so they look smoother. */
enum class BgSpeed(val label: String, val factor: Float) {
    CALM("Calm", 0.5f), NORMAL("Normal", 1f), FAST("Fast", 2.2f), TURBO("Turbo", 4f)
}

enum class SpeedChoice(val label: String, val factor: Float) {
    SLOW("Very slow", 1.9f),
    RELAXED("Relaxed", 1.35f),
    NORMAL("Normal", 1f),
    SNAPPY("Snappy", 0.7f),
    FAST("Very fast", 0.45f)
}

/** Every color the app draws with, for one theme. */
class Palette(
    val light: Boolean,
    val bg: Color, val bgTop: Color, val bgDeep: Color,
    val surface: Color, val surfaceHigh: Color,
    val text: Color, val muted: Color, val outline: Color,
    val accent: Color, val onAccent: Color,
    val glassTop: Color, val glassBottom: Color, val glassEdge: Color,
    val tile: Color,
    /** Tint laid over the blur behind the dock and transfer card. */
    val barTint: Color, val barSolid: Color, val barEdge: Color, val barPill: Color
)

private fun mix(a: Color, b: Color, k: Float) = androidx.compose.ui.graphics.lerp(a, b, k)

private fun palette(theme: ThemeChoice, accent: AccentChoice, custom: Color? = null, tint: Boolean = false): Palette {
    val base = basePalette(theme, accent)
    val pick = custom ?: return if (tint) tinted(base, base.accent) else base
    val onPick = if (pick.luminance() > 0.5f) Color(0xFF101418) else Color.White
    val withPick = base.copy(accent = pick, onAccent = onPick)
    return if (tint) tinted(withPick, pick) else withPick
}

private fun Palette.copy(accent: Color, onAccent: Color) = Palette(
    light, bg, bgTop, bgDeep, surface, surfaceHigh, text, muted, outline, accent, onAccent,
    glassTop, glassBottom, glassEdge, tile, barTint, barSolid, barEdge, barPill
)

/** Washes the backgrounds with the accent, so the whole app takes on the chosen color. */
private fun tinted(p: Palette, c: Color): Palette {
    val k = if (p.light) 0.07f else 0.14f
    return Palette(
        p.light, mix(p.bg, c, k), mix(p.bgTop, c, k * 1.4f), mix(p.bgDeep, c, k * 0.7f),
        mix(p.surface, c, k), mix(p.surfaceHigh, c, k * 1.2f), p.text, p.muted, p.outline, p.accent, p.onAccent,
        p.glassTop, p.glassBottom, p.glassEdge, p.tile,
        mix(p.barTint, c.copy(alpha = p.barTint.alpha), k), mix(p.barSolid, c, k), p.barEdge, p.barPill
    )
}

private fun basePalette(theme: ThemeChoice, accent: AccentChoice): Palette =
    if (theme == ThemeChoice.BLACK) Palette(
        // True black with neutral grey cards: easy on an OLED screen and its battery
        light = false,
        bg = Color(0xFF000000), bgTop = Color(0xFF000000), bgDeep = Color(0xFF000000),
        surface = Color(0xFF1B1B1C), surfaceHigh = Color(0xFF2A2A2C),
        text = Color(0xFFF1F1F2), muted = Color(0xFF8E8E93), outline = Color(0x26FFFFFF),
        accent = accent.dark, onAccent = Color(0xFF07262F),
        glassTop = Color(0x2EFFFFFF), glassBottom = Color(0x0FFFFFFF), glassEdge = Color(0x2EFFFFFF),
        tile = Color(0x1FFFFFFF),
        barTint = Color(0xA6161617), barSolid = Color(0xFF1B1B1C), barEdge = Color(0x2EFFFFFF),
        barPill = Color(0x2EFFFFFF)
    ) else if (theme == ThemeChoice.DARK) Palette(
        light = false,
        bg = Color(0xFF0C181B), bgTop = Color(0xFF0F2227), bgDeep = Color(0xFF071012),
        surface = Color(0xFF13252A), surfaceHigh = Color(0xFF1B3339),
        text = Color(0xFFE6EEF0), muted = Color(0xFF9AAEB3), outline = Color(0x2EFFFFFF),
        accent = accent.dark, onAccent = Color(0xFF07262F),
        glassTop = Color(0x2EFFFFFF), glassBottom = Color(0x0FFFFFFF), glassEdge = Color(0x2EFFFFFF),
        tile = Color(0x1AFFFFFF),
        barTint = Color(0x99101D20), barSolid = Color(0xF5142327), barEdge = Color(0x3DFFFFFF),
        barPill = Color(0x2EFFFFFF)
    ) else Palette(
        light = true,
        bg = Color(0xFFEDF0FD), bgTop = Color(0xFFE3E8FF), bgDeep = Color(0xFFF7F4FF),
        surface = Color(0xFFFFFFFF), surfaceHigh = Color(0xFFE4E8F8),
        text = Color(0xFF171925), muted = Color(0xFF565C73), outline = Color(0x1F171925),
        accent = accent.light, onAccent = Color(0xFFFFFFFF),
        glassTop = Color(0xF2FFFFFF), glassBottom = Color(0xCCFFFFFF), glassEdge = Color(0x14171925),
        tile = Color(0x0F171925),
        barTint = Color(0xB3FFFFFF), barSolid = Color(0xF7FFFFFF), barEdge = Color(0x24171925),
        barPill = Color(0x17171925)
    )

/** The user's look: theme, accent color, animation speed and blur. Changes apply at once. */
object Look {
    var theme by mutableStateOf(ThemeChoice.BLACK)
        private set
    var accent by mutableStateOf(AccentChoice.SKY)
        private set
    var speed by mutableStateOf(SpeedChoice.NORMAL)
        private set
    var blur by mutableStateOf(true)
        private set
    /** A color picked by hand, replacing the accent. Null while one of the named colors is used. */
    var custom by mutableStateOf<Color?>(null)
        private set
    var tintBackground by mutableStateOf(false)
        private set
    var bgStyle by mutableStateOf(BgStyle.GLOW)
        private set
    var bgSpeed by mutableStateOf(BgSpeed.NORMAL)
        private set

    var colors by mutableStateOf(palette(ThemeChoice.BLACK, AccentChoice.SKY))
        private set

    private fun store(context: Context) = context.getSharedPreferences("drivecloud_look", Context.MODE_PRIVATE)

    fun load(context: Context) {
        val sp = store(context)
        fun <T : Enum<T>> read(key: String, values: List<T>, fallback: T) =
            values.firstOrNull { it.name == sp.getString(key, null) } ?: fallback
        // The black look arrived in 3.7: phones on the old dark theme move over once and can go back
        if (!sp.getBoolean("blackOffered", false)) {
            val edit = sp.edit().putBoolean("blackOffered", true)
            if (sp.getString("theme", "DARK") == "DARK") edit.putString("theme", "BLACK")
            edit.apply()
        }
        theme = read("theme", ThemeChoice.entries, ThemeChoice.BLACK)
        accent = read("accent", AccentChoice.entries, AccentChoice.SKY)
        speed = read("speed", SpeedChoice.entries, SpeedChoice.NORMAL)
        blur = sp.getBoolean("blur", true)
        custom = sp.getInt("custom", 0).takeIf { it != 0 }?.let { Color(it) }
        tintBackground = sp.getBoolean("tint", false)
        bgStyle = read("bgStyle", BgStyle.entries, BgStyle.GLOW)
        bgSpeed = read("bgSpeed", BgSpeed.entries, BgSpeed.NORMAL)
        colors = palette(theme, accent, custom, tintBackground)
    }

    fun set(
        context: Context,
        theme: ThemeChoice = this.theme,
        accent: AccentChoice = this.accent,
        speed: SpeedChoice = this.speed,
        blur: Boolean = this.blur,
        custom: Color? = this.custom,
        tint: Boolean = this.tintBackground,
        bgStyle: BgStyle = this.bgStyle,
        bgSpeed: BgSpeed = this.bgSpeed
    ) {
        this.theme = theme
        this.accent = accent
        this.speed = speed
        this.blur = blur
        this.custom = custom
        this.tintBackground = tint
        this.bgStyle = bgStyle
        this.bgSpeed = bgSpeed
        colors = palette(theme, accent, custom, tint)
        store(context).edit()
            .putString("theme", theme.name)
            .putString("accent", accent.name)
            .putString("speed", speed.name)
            .putBoolean("blur", blur)
            .putInt("custom", custom?.toArgb() ?: 0)
            .putBoolean("tint", tint)
            .putString("bgStyle", bgStyle.name)
            .putString("bgSpeed", bgSpeed.name)
            .apply()
        // The home-screen widget wears the same theme and accent
        val app = context.applicationContext
        kotlin.concurrent.thread { runCatching { com.drivecloud.app.DriveWidget.refresh(app, fetch = false) } }
    }
}

// Shorthands used throughout the screens. They follow the current theme.
val AppBg: Color get() = Look.colors.bg
val AppBgDeep: Color get() = Look.colors.bgDeep
val SurfaceLow: Color get() = Look.colors.surface
val SurfaceHigh: Color get() = Look.colors.surfaceHigh
val Accent: Color get() = Look.colors.accent
val OnAccent: Color get() = Look.colors.onAccent
val TextPrimary: Color get() = Look.colors.text
val TextMuted: Color get() = Look.colors.muted
val Outline: Color get() = Look.colors.outline
val Panel: Color get() = SurfaceLow
val Panel2: Color get() = SurfaceHigh
val Line: Color get() = Outline
val Muted: Color get() = TextMuted
val Bright: Color get() = TextPrimary

private val AppTypography = Typography(
    headlineMedium = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp),
    titleLarge = TextStyle(fontFamily = Geist, fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
    titleMedium = TextStyle(fontFamily = Geist, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    bodyLarge = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Normal, fontSize = 16.sp),
    bodyMedium = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Normal, fontSize = 14.sp),
    labelLarge = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = 14.sp),
    labelSmall = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = 11.sp)
)

@Composable
fun DriveCloudTheme(content: @Composable () -> Unit) {
    val c = Look.colors
    val base = if (c.light) lightColorScheme() else darkColorScheme()
    MaterialTheme(
        colorScheme = base.copy(
            primary = c.accent,
            onPrimary = c.onAccent,
            secondary = c.muted,
            onSecondary = c.bg,
            secondaryContainer = c.surfaceHigh,
            onSecondaryContainer = c.text,
            background = c.bg,
            onBackground = c.text,
            surface = c.surface,
            onSurface = c.text,
            surfaceVariant = c.surfaceHigh,
            onSurfaceVariant = c.muted,
            surfaceContainer = c.surface,
            surfaceContainerHigh = c.barSolid,
            surfaceContainerHighest = c.surfaceHigh,
            surfaceContainerLow = c.surface,
            outline = c.outline
        ),
        typography = AppTypography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(18.dp), small = RoundedCornerShape(18.dp),
            medium = RoundedCornerShape(22.dp), large = RoundedCornerShape(26.dp),
            extraLarge = RoundedCornerShape(30.dp)
        ),
        content = {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.foundation.LocalIndication provides com.drivecloud.app.ui.components.LiquidIndication,
                content = content
            )
        }
    )
}
