package com.example.amharicbible

import android.content.ContentResolver
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject

/** Small portable files stored in the selected audio folder. */
object PlaylistStorage {
    private const val PLAYLIST_FILE = "playlist.json"
    private const val PROGRESS_FILE = "progress.json"

    fun readPlaylist(resolver: ContentResolver, root: DocumentFile): List<AudioFile>? {
        return try {
            val file = root.findFile(PLAYLIST_FILE) ?: return null
            val json = resolver.openInputStream(file.uri)?.bufferedReader()?.use { it.readText() } ?: return null
            val array = JSONArray(json)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    add(AudioFile(
                        android.net.Uri.parse(item.getString("uri")),
                        item.getInt("book"),
                        item.getInt("chapter"),
                        item.getString("name")
                    ))
                }
            }.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    fun writePlaylist(resolver: ContentResolver, root: DocumentFile, files: List<AudioFile>): Boolean {
        return try {
            val array = JSONArray()
            files.forEach { audio ->
                array.put(JSONObject()
                    .put("uri", audio.uri.toString())
                    .put("book", audio.book)
                    .put("chapter", audio.chapter)
                    .put("name", audio.displayName))
            }
            writeText(resolver, root, PLAYLIST_FILE, array.toString())
        } catch (_: Exception) {
            false
        }
    }

    /** Returns one-based playlist track number and playback position in milliseconds. */
    fun readProgress(resolver: ContentResolver, root: DocumentFile): Pair<Int, Long>? {
        return try {
            val file = root.findFile(PROGRESS_FILE) ?: return null
            val json = resolver.openInputStream(file.uri)?.bufferedReader()?.use { it.readText() } ?: return null
            val obj = JSONObject(json)
            Pair(obj.optInt("currentTrack", 1).coerceAtLeast(1), obj.optLong("positionMs", 0L).coerceAtLeast(0L))
        } catch (_: Exception) {
            null
        }
    }

    fun writeProgress(resolver: ContentResolver, root: DocumentFile, track: Int, positionMs: Long): Boolean {
        return try {
            val json = JSONObject()
                .put("currentTrack", track.coerceAtLeast(1))
                .put("positionMs", positionMs.coerceAtLeast(0L))
                .toString()
            writeText(resolver, root, PROGRESS_FILE, json)
        } catch (_: Exception) {
            false
        }
    }

    private fun writeText(resolver: ContentResolver, root: DocumentFile, name: String, text: String): Boolean {
        val file = root.findFile(name) ?: root.createFile("application/json", name) ?: return false
        resolver.openOutputStream(file.uri, "wt")?.bufferedWriter()?.use { it.write(text) } ?: return false
        return true
    }
}
