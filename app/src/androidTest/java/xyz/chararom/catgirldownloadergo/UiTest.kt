package xyz.chararom.catgirldownloadergo

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.*
import java.io.File

@RunWith(AndroidJUnit4::class)
class UiTest {
    @get:Rule val compose = createEmptyComposeRule()
    @Test fun fixtureScreensAndSettings() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("preferences", 0).edit().clear().commit()
        val intent = Intent(context, MainActivity::class.java).putExtra("fixture", true)
        ActivityScenario.launch<MainActivity>(intent).use {
            compose.onNodeWithContentDescription("Downloaded image").assertExists()
            capture("main")
            compose.onNodeWithContentDescription("Menu").performClick()
            compose.onNodeWithText("About Art").assertIsEnabled()
            compose.onNodeWithText("About Catgirl Downloader").assertExists()
            compose.onNodeWithText("Quit").assertExists()
            capture("menu")
            compose.onNodeWithText("Settings").performClick()
            compose.onNodeWithText("Images").assertExists()
            compose.onNodeWithText("Block NSFW").assertExists()
            compose.onNodeWithText("Auto reload interval (seconds)").assertExists()
            compose.onNodeWithText("Close").assertExists()
            capture("settings")
            compose.onNodeWithText("Close").performClick()
            compose.onNodeWithText("Catgirl").performClick()
            compose.onNodeWithText("Waifu").assertExists()
            compose.onNodeWithText("Danbooru").assertExists()
            capture("category")
            compose.onNodeWithText("Danbooru").performClick()
            compose.onNodeWithContentDescription("Source settings").assertExists()
            compose.onNodeWithContentDescription("Save image").assertIsEnabled()
            assertEquals("danbooru", SettingsStore(context).read().source)
        }
        context.getSharedPreferences("preferences", 0).edit().clear().commit()
    }
    private fun capture(name: String) {
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: error("No screenshot")
        val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
