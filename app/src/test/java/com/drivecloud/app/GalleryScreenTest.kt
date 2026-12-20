package com.drivecloud.app

import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.drivecloud.app.data.Server
import com.drivecloud.app.data.Servers
import com.drivecloud.app.ui.CloudViewModel
import com.drivecloud.app.ui.DriveCloudApp
import com.drivecloud.app.ui.theme.BgStyle
import com.drivecloud.app.ui.theme.DriveCloudTheme
import com.drivecloud.app.ui.theme.Look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Runs the real app against a throwaway server on this computer (DC_TOKEN), and saves pictures of it (DC_SHOTS). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi", application = Application::class)
class GalleryScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val token = System.getenv("DC_TOKEN").orEmpty()
    private lateinit var vm: CloudViewModel

    @Before fun start() {
        assumeTrue(token.isNotEmpty())
        rule.mainClock.autoAdvance = false
        val context = rule.activity
        runCatching { androidx.work.WorkManager.initialize(context, androidx.work.Configuration.Builder().build()) }
        Servers.init(context)
        val server = Server("test", "Aveesha's MacBook Air", "http://127.0.0.1:" + (System.getenv("DC_PORT") ?: "8799"), token)
        Servers.save(server); Servers.select("test")
        Look.load(context)
        vm = CloudViewModel(context.application)
        vm.prefs.setConnectAlerts(false)
        vm.prefs.setBackupAsked()
        rule.setContent { DriveCloudTheme { com.drivecloud.app.ui.components.GlassHost { DriveCloudApp(vm) } } }
        run(1500)
    }

    /** Lets both clocks and the network move on. */
    private fun run(ms: Int) {
        repeat(ms / 50) {
            Thread.sleep(8)
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50))
            rule.mainClock.advanceTimeBy(50)
        }
    }

    private fun shot(name: String) {
        val dir = File(System.getenv("DC_SHOTS") ?: return).apply { mkdirs() }
        // A dialog such as the editor is a window of its own
        val window = org.robolectric.shadows.ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window ?: rule.activity.window
        val view = window.decorView
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        // Through the graphics pipeline, so that blur and the lens are really drawn
        val drawn = runCatching {
            var result = -1
            android.view.PixelCopy.request(window, image, { result = it }, android.os.Handler(Looper.getMainLooper()))
            shadowOf(Looper.getMainLooper()).idle()
            check(result == 0) { "copy said $result" }
        }
        drawn.exceptionOrNull()?.let { println("SHOT $name in software: $it"); view.draw(android.graphics.Canvas(image)) }
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun photos() {
        vm.tab = 1
        run(6000)
        assertTrue("no pictures arrived: ${vm.library.error}", (vm.library.media?.images?.size ?: 0) > 100)
    }

    private fun tap(label: String) { rule.onAllNodesWithContentDescription(label).onFirst().performClick(); run(700) }

    @Test fun settings() {
        vm.tab = 4; run(2000); shot("settings")
        for (page in listOf("Computers and friends", "Themes and colors", "Moving background", "Animation and vibration", "Backup", "Backup rules and alerts", "Free up space", "Uploads and downloads", "Search inside files", "Files and previews", "About and updates")) {
            rule.onAllNodesWithText(page).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            run(1500); shot("settings-$page")
            tap("Back")
        }
    }

    @Test fun dragSelectsARun() {
        photos(); shot("photos")
        val grid = rule.onNodeWithContentDescription("Pictures")
        fun at(name: String) = rule.onNodeWithContentDescription(name).fetchSemanticsNode().boundsInRoot.center - rootOffset(grid)
        val one = at("Picture IMG_0001.jpg"); val two = at("Picture IMG_0002.jpg"); val three = at("Picture IMG_0003.jpg")
        fun slide(from: Offset, to: Offset) = grid.performTouchInput { for (i in 1..10) moveTo(from + (to - from) * (i / 10f)) }
        // A long press, then across two pictures and two videos
        grid.performTouchInput { down(one) }
        run(900)
        assertEquals("the pictures moved under the finger", one, at("Picture IMG_0001.jpg"))
        slide(one, three); run(300); shot("photos-dragging")
        rule.onNodeWithText("5 selected").assertExists()
        // Going back lets go of them again
        slide(three, two); run(300)
        rule.onNodeWithText("2 selected").assertExists()
        grid.performTouchInput { up() }
        run(600); shot("photos-picked")
        assertEquals("a picture opened by itself", null, vm.viewer)
        // Once picking, a sideways swipe does it without the long press; on a picked one it clears
        grid.performTouchInput { down(one); for (i in 1..8) moveTo(one + (two - one) * (i / 8f)); up() }
        run(400)
        assertTrue("clearing the last ones ends it", !vm.picking)
        // Held at the bottom edge, the grid runs on and keeps picking
        grid.performTouchInput { down(one) }; run(900)
        slide(one, Offset(one.x, 1700f)); run(2500)
        shot("photos-autoscroll")
        val count = rule.onAllNodes(hasText("selected", substring = true)).onFirst().fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().text.substringBefore(' ').toInt()
        assertTrue("only $count picked", count > 30)
        grid.performTouchInput { up() }; run(400)
        tap("Cancel")
        assertTrue(!vm.picking)
    }

    @Test fun viewerDetailsAndDelete() {
        photos()
        tap("Picture IMG_0003.jpg"); run(2500); shot("viewer")
        assertEquals("Phone Backup/Camera/IMG_0003.jpg", vm.viewer?.current)
        tap("Details"); run(1500); shot("viewer-details"); tap("Details")
        tap("Edit"); run(3000); shot("editor-adjust")
        rule.onNodeWithText("Style").performClick(); run(800); shot("editor-style")
        rule.onNodeWithText("Cancel").performClick(); run(800)
        tap("Delete"); run(1500); shot("viewer-deleted")
        assertTrue("Phone Backup/Camera/IMG_0003.jpg" in vm.gone)
        rule.onNodeWithText("Undo").performClick(); run(3000)
        assertTrue(vm.gone.isEmpty())
    }

    @Test fun glassMenusAndDialogs() {
        photos()
        tap("Filter"); shot("menu-filter")
        rule.onNodeWithText("Edited").assertExists()
        rule.onNodeWithText("Videos").performClick(); run(700)
        rule.onNodeWithText("2 videos").assertExists()
        rule.onNodeWithText("Edited").assertDoesNotExist()
        // Hold on the first line and slide down to another: letting go picks it
        tap("Filter")
        val menu = rule.onNodeWithText("All")
        val down = rule.onNodeWithText("Screenshots & screen recordings").fetchSemanticsNode().boundsInRoot.center - menu.fetchSemanticsNode().boundsInRoot.center
        menu.performTouchInput { down(center); for (i in 1..8) moveBy(down / 8f) }
        run(200); shot("menu-sliding")
        menu.performTouchInput { up() }; run(700)
        rule.onNodeWithText("6 screenshots").assertExists()
        // Touching beside it closes it and picks nothing
        tap("Filter")
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { click(Offset(60f, 1500f)) }; run(700)
        rule.onNodeWithText("Edited").assertDoesNotExist()
        rule.onNodeWithText("6 screenshots").assertExists()
        tap("Filter"); rule.onNodeWithText("All").performClick(); run(700)
        tap("More"); shot("menu-more")
        rule.onNodeWithText("Sort and group").performClick(); run(900); shot("dialog-sort")
        rule.onNodeWithText("Month").performClick(); run(600)
        rule.onNodeWithText("Done").performClick(); run(900); shot("by-month")
        rule.onNodeWithText("Done").assertDoesNotExist()
        Look.set(rule.activity, theme = com.drivecloud.app.ui.theme.ThemeChoice.LIGHT); run(300)
        tap("Filter"); shot("menu-light")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; run(700)
        rule.onNodeWithText("Edited").assertDoesNotExist()
    }

    @Test fun albumsExploreAndBackgrounds() {
        photos()
        rule.onNodeWithText("Albums").performClick(); run(2500); shot("albums")
        vm.albumKey = "folder:Phone Backup/Screenshots"; run(2500); shot("album-screenshots")
        rule.onNodeWithText("6 items").assertExists()
        vm.albumKey = null; run(600)
        rule.onNodeWithText("Explore").performClick(); run(1500); shot("explore")
        vm.tab = 0
        for (style in BgStyle.entries) { Look.set(rule.activity, bgStyle = style); run(600) }
        run(1500); shot("files")
        assertTrue("says offline", vm.online)
    }

    private fun rootOffset(node: SemanticsNodeInteraction) = node.fetchSemanticsNode().boundsInRoot.topLeft
}
