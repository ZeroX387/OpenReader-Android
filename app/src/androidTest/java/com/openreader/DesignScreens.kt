package com.openreader

import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import android.graphics.pdf.PdfDocument
import com.openreader.pdf.SimplePdfActivity
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DesignScreens {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun capture() {
        if (InstrumentationRegistry.getArguments().getString("phase") != "design") return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("openreader", Context.MODE_PRIVATE)
        check(prefs.all.isEmpty())
        val file = File(context.filesDir, "fixture.txt")
        val story = """Глава 1. Далёкий берег
За ночь ветер переменился. Ещё вчера он приносил с моря запах водорослей и соль, а сегодня в открытое окно тянуло тёплой хвоей.
Я спустилась к пристани раньше обычного. Вода была такой прозрачной, что у самого дна можно было разглядеть каждую белую ракушку. На последней ступеньке сидел мальчик в синей куртке и складывал из старой карты бумажный кораблик.
— Ты куда его отправишь?
Он поднял глаза и показал на тонкую полоску земли у горизонта.
— Туда. Видите дом с красной крышей? Там живёт мой дедушка. Я ему обещал, что напишу.
Кораблик качнулся на волне и медленно поплыл вдоль причала. Мы долго шли за ним по мокрым доскам, пока тропинка не свернула к маяку.
Глава 2. Письмо
На следующий день под дверью лежал круглый камешек, обёрнутый в лист бумаги. На обороте простым карандашом был нарисован наш берег.
Глава 3. Старая пристань
К полудню над бухтой поднялся туман. С другого берега доносился тихий звон колокола.
Глава 4. Обратный путь
К вечеру туман рассеялся, и над водой снова зажглись огни."""
        val books = listOf("Далёкий берег","Атлас облаков и ветров","За полярным кругом","Письма из сада","Тихие улицы","Медленный поезд").mapIndexed { i,title ->
            val f=File(context.filesDir,"demo$i.txt").apply { writeText(story) }
            val b=android.graphics.Bitmap.createBitmap(300,450,android.graphics.Bitmap.Config.ARGB_8888)
            val c=android.graphics.Canvas(b)
            c.drawColor(android.graphics.Color.parseColor(listOf("#19585C","#48507A","#874929","#516934","#663946","#25425B")[i]))
            val ink=android.graphics.Paint(1).apply { color=0xffffdda1.toInt() }
            c.drawCircle(190f,192f,65f,ink)
            ink.color=0xfffaf3dc.toInt()
            ink.strokeWidth=4f
            ink.style=android.graphics.Paint.Style.STROKE
            repeat(18){c.drawCircle((i%3)*90f,590f,200f+it*9,ink)}
            ink.style=android.graphics.Paint.Style.FILL
            ink.textSize=29f
            ink.typeface=android.graphics.Typeface.SERIF
            title.split(" ",limit=2).forEachIndexed { j,line -> c.drawText(line,20f,48f+j*36,ink) }
            val cover=File(context.filesDir,"art$i.png")
            cover.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
            LocalBook(Uri.fromFile(f).toString(),title,author=listOf("Анна Ветрова","Ян Лесной","Лев Снегов","Ирина Липина","Ася Клёнова","Егор Тихий")[i],format="txt",coverUri=Uri.fromFile(cover).toString())
        }
        val version=context.packageManager.getPackageInfo(context.packageName,0).versionName
        prefs.edit().putString("language","ru").putString("last_seen_version",version).putFloat("font_size",19f).putString("reader_theme","sepia").putString("books",encodeBooks(books)).commit()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun await(matcher: SemanticsMatcher) {
                ui.waitUntil(30000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
            }
            fun shot(name: String) {
                ui.waitForIdle()
                Thread.sleep(650)
                val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                File(context.filesDir, "$name.png").outputStream().use {
                    check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                }
                bitmap.recycle()
            }
            await(hasTestTag("readCover"))
            shot("library")
            ui.onAllNodesWithContentDescription("Библиотека")[0].performClick()
            shot("navigation")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            ui.waitForIdle()
            ui.onAllNodesWithTag("readCover")[0].performClick()
            await(hasText("За ночь ветер",substring=true))
            shot("reading")
            ui.onNodeWithTag("readingArea").performTouchInput { click() }
            shot("controls")
            ui.onNodeWithContentDescription("Настройки").performClick()
            shot("settings")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            ui.onNodeWithContentDescription("Оглавление").performClick()
            shot("chapters")
        }
    }
}
