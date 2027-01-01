package com.openreader

import androidx.compose.ui.test.*
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*

class LocaleRouteTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun chooseLanguageOnSmallScreen() {
        val phase = InstrumentationRegistry.getArguments().getString("phase")
        if (phase != "languages" && phase != "legal") return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        if (phase == "legal") {
            check(context.resources.configuration.fontScale >= 1.3f)
            check(context.getSystemService(android.net.ConnectivityManager::class.java).activeNetwork == null)
        }
        assertEquals("OpenLekt",context.applicationInfo.loadLabel(context.packageManager).toString())
        val bundled = context.assets.open("dependency_notices.txt").bufferedReader().use { it.readText() }
        assertTrue(bundled.contains("Apache Commons Codec"))
        assertEquals(BuildConfig.HAS_TRANSLATION, bundled.contains("com.google.mlkit:translate"))
        val prefs = context.getSharedPreferences("openreader", 0)
        val file = java.io.File(context.filesDir, "locale.txt").apply { writeText("Chapter 1\nTest page.") }
        val fixture = LocalBook(android.net.Uri.fromFile(file).toString(), "LocaleFixture")
        prefs.edit().putString("books", encodeBooks(listOf(fixture))).putString("language", "ru").putString("last_seen_version",
            context.packageManager.getPackageInfo(context.packageName, 0).versionName).commit()
        fun waitFor(matcher: SemanticsMatcher) {
            ui.waitUntil(20000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            for (code in listOf("en", "es", "de", "fr", "zh", "ja", "ru", "system")) {
                waitFor(hasTestTag("librarySettings"))
                ui.onNodeWithTag("librarySettings").performClick()
                if (phase != "legal" && code == "en") {
                    if (BuildConfig.STORE) {
                        check(!BuildConfig.HAS_TRANSLATION && !monochrome)
                        repeat(2) { ui.onNodeWithText("E-Ink").performScrollTo().performClick()
                            ui.waitForIdle()
                            check(monochrome == (it == 0))
                        }
                    }
                    if (SUPPORT_EMAIL.isNotBlank()) {
                    ui.onNodeWithTag("supportAddress").performScrollTo().assertTextEquals("OpenLekt.app@yandex.ru").assertHasClickAction()
                    ui.onNodeWithTag("copyAddress").performScrollTo().performClick()
                    ui.runOnIdle {
                        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                        assertEquals(SUPPORT_EMAIL,clipboard.primaryClip?.getItemAt(0)?.text?.toString())
                    }
                    val mail = supportMail("Test","Synthetic draft")
                    assertEquals(android.content.Intent.ACTION_SENDTO,mail.action)
                    assertEquals("mailto",mail.data?.scheme)
                    assertEquals(SUPPORT_EMAIL,mail.data?.schemeSpecificPart)
                    assertEquals("Synthetic draft",mail.getStringExtra(android.content.Intent.EXTRA_TEXT))
                    assertNull(mail.clipData)
                    } else {
                        ui.onNodeWithTag("supportAddress").assertDoesNotExist()
                        ui.onNodeWithTag("openMail").assertDoesNotExist()
                    }
                    ui.onNodeWithTag("issue").performScrollTo().performClick()
                    waitFor(hasTestTag("issueBody"))
                    ui.onNodeWithTag("issueBody").assertTextContains("Android API", substring = true)
                    ui.onNodeWithTag("issueBody").performTextReplacement("Synthetic draft")
                    if (SUPPORT_EMAIL.isNotBlank()) {
                    ui.onNodeWithTag("draftMail").assertHasClickAction()
                    // Exercise unavailable mail handlers without launching any external service.
                    val monitor = (
                        object : android.app.Instrumentation.ActivityMonitor() {
                            override fun onStartActivity(intent: android.content.Intent): android.app.Instrumentation.ActivityResult? {
                                if (intent.action == android.content.Intent.ACTION_SENDTO) {
                                    assertEquals(SUPPORT_EMAIL,intent.data?.schemeSpecificPart)
                                    assertEquals("Synthetic draft",intent.getStringExtra(android.content.Intent.EXTRA_TEXT))
                                    throw android.content.ActivityNotFoundException()
                                }
                                return null
                            }
                        }
                    )
                    InstrumentationRegistry.getInstrumentation().addMonitor(monitor)
                    try {
                        ui.onNodeWithTag("draftMail").performClick()
                        waitFor(hasTestTag("draftMissing"))
                        ui.onNodeWithTag("issueBody").assertTextContains("Synthetic draft")
                    } finally { InstrumentationRegistry.getInstrumentation().removeMonitor(monitor) }
                    } else ui.onNodeWithTag("draftMail").assertDoesNotExist()
                    ui.onNodeWithTag("closeIssue").performClick()
                }
                ui.onNodeWithTag("chooseLanguage").performScrollTo().performClick()
                waitFor(hasTestTag("lang_$code"))
                ui.onNodeWithTag("lang_$code").performScrollTo().performClick()
                ui.waitUntil(10000) { prefs.getString("language", "") == code }
                val labels = context.readerLabels()
                ui.onNodeWithTag("supportTitle").performScrollTo().assertTextEquals(labels.getString(R.string.support_project))
                ui.onNodeWithTag("supportVersion").assertTextContains("OpenLekt",substring=true)
                for (kind in listOf("terms", "privacy")) {
                    ui.onNodeWithTag("legal_$kind").performScrollTo().assertHasClickAction().performClick()
                    waitFor(hasTestTag("legalBody"))
                    val edition = when {
                        BuildConfig.STORE -> "Store"
                        BuildConfig.HAS_TRANSLATION -> "Phone"
                        else -> "E-Ink"
                    }
                    if (kind == "privacy") ui.onNodeWithTag("legalBody").assertTextContains("$edition —", substring = true)
                    for (language in listOf("ru","en")) {
                        val toggle = ui.onNodeWithTag("legalLang_$language")
                        if (isEnabled().matches(toggle.fetchSemanticsNode())) toggle.performClick()
                        val heading = when (kind) {
                            "privacy" -> if (language == "ru") "Конфиденциальность" else "Privacy"
                            else -> if (language == "ru") if (BuildConfig.STORE || BuildConfig.HAS_TRANSLATION) "Условия бесплатного использования" else "Условия использования OpenLekt" else if (BuildConfig.STORE || BuildConfig.HAS_TRANSLATION) "Free use terms" else "OpenLekt terms of use"
                        }
                        waitFor(hasTestTag("legalBody") and hasText(heading, substring = true))
                        if (kind == "privacy") ui.onNodeWithTag("legalBody").assertTextContains("90 ", substring = true)
                    }
                    ui.onNodeWithTag("legalClose").performClick()
                }
                if (phase == "legal") {
                    ui.onNodeWithText(labels.getString(R.string.ui_done)).performClick()
                    continue
                }
                ui.onNodeWithTag("supportDocs").performScrollTo().assertHasClickAction().performClick()
                waitFor(hasTestTag("supportBack"))
                ui.onNodeWithTag("supportBack").performClick()
                ui.onNodeWithTag("issue").performScrollTo().assertHasClickAction().assertTextEquals(labels.getString(R.string.report_issue))
                val done = labels.getString(R.string.ui_done)
                waitFor(hasText(done))
                ui.onNodeWithText(done).performClick()
                waitFor(hasText(labels.getString(R.string.nav_add)))
                ui.onNodeWithText(labels.getString(R.string.nav_add)).performScrollTo().assertIsDisplayed()
                assertEquals(code, prefs.getString("language", ""))
                waitFor(hasText("LocaleFixture"))
                ui.onNodeWithText("LocaleFixture", useUnmergedTree = true).performScrollTo().performTouchInput { click() }
                waitFor(hasText(labels.getString(R.string.reader_about_this_book)))
                ui.onNodeWithText(labels.getString(R.string.ui_read)).assertIsDisplayed()
                ui.onNodeWithText(labels.getString(R.string.reader_back)).performClick()
                android.util.Log.i("ORMeasure", "locale library/settings/details $code")
            }
            if (phase == "legal") return@use
            scenario.recreate()
            waitFor(hasText(context.readerLabels().getString(R.string.nav_add)))
            val selected = java.util.concurrent.atomic.AtomicInteger(0)
            scenario.onActivity { activity ->
                activity.setContent {
                    UiLanguage {
                        com.openreader.ui.ReaderBottomBar(1100, 12000, { selected.decrementAndGet() },
                            { selected.incrementAndGet() }, {}, androidx.compose.ui.Modifier.width(300.dp))
                    }
                }
            }
            for (code in listOf("fr", "ja", "en", "es", "de", "zh", "ru", "system")) {
                prefs.edit().putString("language", code).commit()
                val labels = context.readerLabels()
                val next = labels.getString(R.string.rc_next)
                val previous = labels.getString(R.string.rc_previous)
                waitFor(hasContentDescription(next))
                ui.onNodeWithText("1101 / 12000").assertIsDisplayed()
                ui.onNodeWithContentDescription(next).assertIsDisplayed().performClick()
                assertEquals(1, selected.get())
                ui.onNodeWithContentDescription(previous).assertIsDisplayed().performClick()
                assertEquals(0, selected.get())
            }
        }
    }
}
