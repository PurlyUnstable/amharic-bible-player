package com.example.amharicbible

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONException
import androidx.documentfile.provider.DocumentFile
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

class MainActivity : Activity() {
    private val pickFolder = 41
    private lateinit var playButton: Button
    private lateinit var status: TextView
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var hasPlaylist = false
    private var isPlaying = false
    private var pendingFolderUri: Uri? = null
    private var isLoadingFolder = false
    private val progressHandler = Handler(Looper.getMainLooper())
    private val saveProgressRunnable = object : Runnable {
        override fun run() {
            savePlaybackProgress()
            if (isPlaying) progressHandler.postDelayed(this, 15000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
        connectController()
        val saved = getPreferences(MODE_PRIVATE).getString("audio_tree", null)
        if (saved == null) chooseFolder() else loadFolder(Uri.parse(saved))
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 32, 28, 32)
            setBackgroundColor(Color.WHITE)
        }
        val heading = TextView(this).apply {
            text = "መጽሐፍ ቅዱስ"
            textSize = 30f
            setTextColor(Color.rgb(35, 35, 35))
            gravity = Gravity.CENTER
        }
        status = TextView(this).apply {
            text = "የድምፅ ፋይሎችን በመፈለግ ላይ..."
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.DKGRAY)
            setPadding(0, 22, 0, 28)
        }
        playButton = Button(this).apply {
            text = "▶"
            textSize = 42f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.rgb(20, 150, 70)) }
            elevation = 10f
            isEnabled = false
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.rgb(245, 190, 35)) }
            setOnClickListener { togglePlayback() }
        }
        val buttonParams = LinearLayout.LayoutParams(220, 220).apply { gravity = Gravity.CENTER }
        root.addView(heading)
        root.addView(status)
        root.addView(playButton, buttonParams)
        setContentView(root)
    }

    private fun connectController() {
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            try {
                controller = controllerFuture?.get()
                controller?.repeatMode = androidx.media3.common.Player.REPEAT_MODE_ALL
                isPlaying = controller?.isPlaying == true
                if (isPlaying) {
                    playButton.text = "■"
                    setButtonColor(Color.rgb(205, 45, 45))
                    progressHandler.removeCallbacks(saveProgressRunnable)
                    progressHandler.post(saveProgressRunnable)
                }
                // Wait for the media controller before scanning the large audio folder.
                pendingFolderUri?.let { uri ->
                    pendingFolderUri = null
                    loadFolder(uri)
                }
            } catch (_: Exception) {
                status.text = "Could not start audio service."
            }
        }, mainExecutor)
    }

    private fun chooseFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, pickFolder)
    }

    @Deprecated("Using the system folder picker for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == pickFolder && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return
            val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            contentResolver.takePersistableUriPermission(uri, flags)
            getPreferences(MODE_PRIVATE).edit()
                .putString("audio_tree", uri.toString())
                .remove("audio_catalog")
                .apply()
            if (controller == null) {
                pendingFolderUri = uri
                status.text = "Starting audio player..."
            } else {
                loadFolder(uri)
            }
        }
    }

    private fun loadFolder(uri: Uri) {
        if (controller == null) {
            pendingFolderUri = uri
            status.text = "Starting audio player..."
            return
        }
        if (isLoadingFolder) return
        isLoadingFolder = true
        playButton.isEnabled = false
        playButton.text = "…"
        setButtonColor(Color.rgb(245, 190, 35))
        status.text = "Preparing your saved playlist..."

        Thread {
            try {
                val prefs = getPreferences(MODE_PRIVATE)
                val root = DocumentFile.fromTreeUri(this, uri) ?: error("Folder unavailable")

                // Prefer the portable playlist file stored beside the audio recordings.
                // If it is missing or unreadable, fall back to the internal cache, then scan once.
                val files = PlaylistStorage.readPlaylist(contentResolver, root)
                    ?: prefs.getString("audio_catalog", null)?.let { cached ->
                        try { AudioCatalog.decode(cached) } catch (_: Exception) { null }
                    }
                    ?: run {
                        statusOnUi("Building playlist once. This may take a little while...")
                        AudioCatalog.fromTree(root)
                    }

                if (files.isEmpty()) error("No matching MP3 files found")
                prefs.edit().putString("audio_catalog", AudioCatalog.encode(files)).apply()
                // A write failure is non-fatal: playback still works using the internal cache.
                PlaylistStorage.writePlaylist(contentResolver, root, files)
                // Build MediaItems off the UI thread; the player receives a ready-made ordered list.
                val items = files.map { file ->
                    MediaItem.Builder().setUri(file.uri).setMediaId(file.displayName)
                        .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(file.displayName).build()).build()
                }
                runOnUiThread {
                    isLoadingFolder = false
                    val player = controller
                    if (player == null) {
                        pendingFolderUri = uri
                        status.text = "Audio service is starting. Please wait a moment."
                        return@runOnUiThread
                    }
                    player.setMediaItems(items)
                    val externalProgress = PlaylistStorage.readProgress(contentResolver, root)
                    val savedIndex = (externalProgress?.first ?: (prefs.getInt("saved_index", 0) + 1))
                        .minus(1).coerceIn(0, items.lastIndex)
                    val savedPosition = (externalProgress?.second ?: prefs.getLong("saved_position", 0L))
                        .coerceAtLeast(0L)
                    player.seekTo(savedIndex, savedPosition)
                    player.prepare()
                    player.repeatMode = androidx.media3.common.Player.REPEAT_MODE_ALL
                    hasPlaylist = true
                    playButton.text = "▶"
                    setButtonColor(Color.rgb(20, 150, 70))
                    playButton.isEnabled = true
                    status.text = "${files.size} chapters ready.\nPress the green button to play."
                }
            } catch (e: Exception) {
                runOnUiThread {
                    isLoadingFolder = false
                    status.text = "Could not prepare audio playlist. Please select the audio folder again."
                    playButton.isEnabled = false
                    playButton.text = "…"
                    setButtonColor(Color.rgb(245, 190, 35))
                    chooseFolder()
                }
            }
        }.start()
    }

    private fun statusOnUi(message: String) {
        runOnUiThread { status.text = message }
    }

    private fun togglePlayback() {
        val player = controller ?: return
        if (!hasPlaylist) return
        if (isPlaying) {
            player.pause()
            savePlaybackProgress()
            isPlaying = false
            progressHandler.removeCallbacks(saveProgressRunnable)
            playButton.text = "▶"
            setButtonColor(Color.rgb(20, 150, 70))
            status.text = "Playback stopped. Press to continue."
        } else {
            if (player.playbackState == androidx.media3.common.Player.STATE_ENDED) player.seekTo(0, 0)
            player.play()
            isPlaying = true
            playButton.text = "■"
            setButtonColor(Color.rgb(205, 45, 45))
            progressHandler.removeCallbacks(saveProgressRunnable)
            progressHandler.post(saveProgressRunnable)
            status.text = "Playing the Bible..."
        }
    }

    private fun setButtonColor(color: Int) {
        playButton.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
    }

    private fun savePlaybackProgress() {
        val player = controller ?: return
        if (!hasPlaylist) return
        getPreferences(MODE_PRIVATE).edit()
            .putInt("saved_index", player.currentMediaItemIndex.coerceAtLeast(0))
            .putLong("saved_position", player.currentPosition.coerceAtLeast(0L))
            .apply()
        val tree = getPreferences(MODE_PRIVATE).getString("audio_tree", null)?.let(Uri::parse) ?: return
        val root = DocumentFile.fromTreeUri(this, tree) ?: return
        // Keep external progress portable, but do the small file write away from the UI thread.
        val index = player.currentMediaItemIndex.coerceAtLeast(0) + 1 // one-based track number
        val position = player.currentPosition.coerceAtLeast(0L)
        Thread { PlaylistStorage.writeProgress(contentResolver, root, index, position) }.start()
    }

    override fun onPause() {
        savePlaybackProgress()
        super.onPause()
    }

    override fun onDestroy() {
        savePlaybackProgress()
        progressHandler.removeCallbacks(saveProgressRunnable)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onDestroy()
    }
}
