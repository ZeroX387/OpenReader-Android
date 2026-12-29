package com.openreader

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*

class LocaleRouteTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun chooseLanguageOnSmallScreen() {
        if (InstrumentationRegistry.getArguments().getString("phase") != "languages") return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("openreader", 0)
        prefs.edit().putString("language", "ru").putString("last_seen_version",
            context.packageManager.getPackageInfo(context.packageName, 0).versionName).commit()
        fun waitFor(matcher: SemanticsMatcher) {
            ui.waitUntil(20000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            for (code in listOf("en", "es", "de", "fr", "zh", "ja", "ru", "system")) {
                waitFor(hasTestTag("librarySettings"))
                ui.onNodeWithTag("librarySettings").performClick()
                ui.onNodeWithTag("chooseLanguage").performScrollTo().performClick()
                waitFor(hasTestTag("lang_$code"))
                ui.onNodeWithTag("lang_$code").performScrollTo().performClick()
                ui.waitUntil(10000) { prefs.getString("language", "") == code }
                val labels = context.readerLabels()
                val done = labels.getString(R.string.ui_done)
                waitFor(hasText(done))
                ui.onNodeWithText(done).performClick()
                waitFor(hasText(labels.getString(R.string.nav_add)))
                ui.onNodeWithText(labels.getString(R.string.nav_add)).performScrollTo().assertIsDisplayed()
                assertEquals(code, prefs.getString("language", ""))
            }
            scenario.recreate()
            waitFor(hasText(context.readerLabels().getString(R.string.nav_add)))
        }
    }
}
