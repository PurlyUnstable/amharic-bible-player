package com.example.amharicbible

import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject

/** A single chapter in the already-sorted audio playlist. */
data class AudioFile(
    val uri: Uri,
    val book: Int,
    val chapter: Int,
    val displayName: String
)

object AudioCatalog {
    private val pattern = Regex("^(\\d{2})(\\d{3})[-_].*\\.mp3$", RegexOption.IGNORE_CASE)

    /** Called only when no saved catalog exists or the user chooses a different folder. */
    fun fromTree(root: DocumentFile): List<AudioFile> {
        val found = mutableListOf<AudioFile>()
        fun walk(folder: DocumentFile) {
            folder.listFiles().forEach { item ->
                if (item.isDirectory) walk(item)
                else if (item.isFile) {
                    val name = item.name ?: return@forEach
                    val match = pattern.find(name) ?: return@forEach
                    val book = match.groupValues[1].toIntOrNull() ?: return@forEach
                    val chapter = match.groupValues[2].toIntOrNull() ?: return@forEach
                    if (book in 1..66 && chapter > 0) {
                        found += AudioFile(item.uri, book, chapter, name)
                    }
                }
            }
        }
        walk(root)
        return found.sortedWith(compareBy<AudioFile> { it.book }.thenBy { it.chapter }.thenBy { it.displayName })
    }

    /** Store the ordered file list so chapter changes never need another folder search. */
    fun encode(files: List<AudioFile>): String {
        val array = JSONArray()
        files.forEach { f ->
            array.put(JSONObject().put("uri", f.uri.toString()).put("book", f.book)
                .put("chapter", f.chapter).put("name", f.displayName))
        }
        return array.toString()
    }

    fun decode(json: String): List<AudioFile> {
        val array = JSONArray(json)
        return buildList(array.length()) {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                add(AudioFile(Uri.parse(item.getString("uri")), item.getInt("book"),
                    item.getInt("chapter"), item.getString("name")))
            }
        }
    }
}
