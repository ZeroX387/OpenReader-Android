package com.openreader

import org.json.JSONArray
import org.json.JSONObject

internal data class LocalBook(
    val uri: String,
    val title: String,
    val format: String = "txt",
    val author: String = "",
    val coverUri: String = "",
    val favorite: Boolean = false,
    val finished: Boolean = false,
    val genre: String = "",
    val collection: String = "",
    val addedAt: Long = 0L,
    val length: Int = 0,
    val series: String = "",
    val number: String = "",
    val review: String = "",
    val manual: Boolean = false
)

internal fun decodeBooks(raw: String): List<LocalBook> {
    val array = JSONArray(raw)
    return (0 until array.length()).map { index ->
        val item = array.getJSONObject(index)
        LocalBook(
            item.getString("uri"), item.getString("title"), item.optString("format", "txt"),
            item.optString("author"), item.optString("coverUri"), item.optBoolean("favorite"),
            item.optBoolean("finished"), item.optString("genre"), item.optString("collection"),
            item.optLong("addedAt"), item.optInt("length"), item.optString("series"),
            item.optString("number"), item.optString("review"), item.optBoolean("manual")
        )
    }
}

internal fun encodeBooks(books: List<LocalBook>): String {
    val array = JSONArray()
    for (book in books) array.put(JSONObject()
        .put("uri", book.uri).put("title", book.title).put("format", book.format)
        .put("author", book.author).put("coverUri", book.coverUri).put("favorite", book.favorite)
        .put("finished", book.finished).put("genre", book.genre).put("collection", book.collection)
        .put("addedAt", book.addedAt).put("length", book.length).put("series", book.series)
        .put("number", book.number).put("review", book.review).put("manual", book.manual))
    return array.toString()
}
