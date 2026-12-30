package com.openreader

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.*

class TransferTest {
    @Test fun roundTrip() {
        if (InstrumentationRegistry.getArguments().getString("phase") != "transfer") return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("openreader",0)
        val file = File(context.filesDir,"private_name.txt")
        file.writeText("Secret paragraph".repeat(50))
        fun book() = LocalBook(Uri.fromFile(file).toString(),"Private title")
        val first = book()
        val hash = first.uri.hashCode()
        prefs.edit().putString("bookmarks_$hash","[3,4]").putInt("page_char_$hash",17).commit()
        val out = ByteArrayOutputStream()
        Transfer(context,listOf(first)).export(out)
        val data = out.toByteArray()
        for (token in listOf("private_name","Secret paragraph","Private title","file://"))
            assertFalse(data.decodeToString().contains(token))
        val next = first.copy(uri = Uri.fromFile(File(context.filesDir,"moved.txt").also { file.copyTo(it,true) }).toString())
        val dest = Transfer(context,listOf(next))
        val key = next.uri.hashCode()
        prefs.edit().putString("bookmarks_$key","[4,5]").putInt("page_char_$key",2).commit()
        val plan = dest.inspect(data.inputStream())
        assertEquals(1,plan.matched)
        assertEquals(2,prefs.getInt("page_char_$key",0))
        assertTrue(runCatching { dest.inspect(data.copyOf(data.size-1).inputStream()) }.isFailure)
        val wrongVersion = data.copyOf()
        wrongVersion[32 + 2 + "OpenReader/".length] = '2'.code.toByte()
        java.security.MessageDigest.getInstance("SHA-256").digest(wrongVersion.copyOfRange(32,wrongVersion.size)).copyInto(wrongVersion)
        assertTrue(runCatching { dest.inspect(wrongVersion.inputStream()) }.isFailure)
        assertEquals(2,prefs.getInt("page_char_$key",0))
        assertEquals(0, Transfer(context,listOf(first,next)).inspect(data.inputStream()).matched)
        plan.apply()
        dest.inspect(data.inputStream()).apply()
        assertEquals("[3,4,5]",prefs.getString("bookmarks_$key",""))
        assertEquals(17,prefs.getInt("page_char_$key",0))
        val starts = List(50000) { it * 12 }
        val probes = List(500) { it * 1200 + 7 }
        val a = System.nanoTime()
        val old = probes.map { p -> starts.indexOfLast { it <= p } }
        val b = System.nanoTime()
        val fast = probes.map { pageAt(starts,it) }
        val c = System.nanoTime()
        assertEquals(old,fast)
        android.util.Log.i("ORMeasure","lookup500 linearNs=${b-a} binaryNs=${c-b}")
    }
}
