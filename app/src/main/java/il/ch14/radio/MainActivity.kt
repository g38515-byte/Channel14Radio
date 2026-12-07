package il.ch14.radio

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

class MainActivity : AppCompatActivity() {

    companion object {
        /** כתובת השידור החי של ערוץ 14 (ניתנת לשינוי מתוך האפליקציה) */
        const val DEFAULT_STREAM_URL =
            "https://r.il.cdn-redge.media/livehls/oil/ch14/live/ch14/live.livx/playlist.m3u8"
        private const val PREFS = "settings"
        private const val KEY_URL = "stream_url"
    }

    private lateinit var playButton: ImageButton
    private lateinit var statusText: TextView

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val controller: MediaController?
        get() = controllerFuture?.takeIf { it.isDone && !it.isCancelled }?.let {
            try { it.get() } catch (e: Exception) { null }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        playButton = findViewById(R.id.playButton)
        statusText = findViewById(R.id.statusText)

        playButton.setOnClickListener { togglePlay() }
        findViewById<TextView>(R.id.settingsButton).setOnClickListener { showUrlDialog() }

        requestNotificationPermission()
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            controller?.let { c ->
                c.addListener(playerListener)
                updateUi(c)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onStop() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        super.onStop()
    }

    // ---------- ניגון ----------

    private fun togglePlay() {
        val c = controller ?: return
        if (c.playWhenReady && c.playbackState != Player.STATE_IDLE) {
            c.pause()
            return
        }

        val url = streamUrl()
        val currentUri = c.currentMediaItem?.localConfiguration?.uri?.toString()
        if (c.mediaItemCount == 0 || currentUri != url) {
            c.setMediaItem(buildMediaItem(url))
        }
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        c.seekToDefaultPosition()   // תמיד חוזרים לשידור החי
        c.play()
    }

    private fun buildMediaItem(url: String): MediaItem =
        MediaItem.Builder()
            .setUri(url)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(getString(R.string.channel_name))
                    .setArtist(getString(R.string.live))
                    .build()
            )
            .build()

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            updateUi(player)
        }

        override fun onPlayerError(error: PlaybackException) {
            statusText.setText(R.string.status_error)
        }
    }

    private fun updateUi(player: Player) {
        val active = player.playWhenReady && player.playbackState != Player.STATE_IDLE
        playButton.setImageResource(if (active) R.drawable.ic_stop else R.drawable.ic_play)
        playButton.contentDescription =
            getString(if (active) R.string.stop else R.string.play)

        statusText.setText(
            when {
                player.playerError != null -> R.string.status_error
                player.isPlaying -> R.string.status_playing
                active && player.playbackState == Player.STATE_BUFFERING -> R.string.status_connecting
                else -> R.string.status_stopped
            }
        )
    }

    // ---------- הגדרות כתובת ----------

    private fun streamUrl(): String =
        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_URL, DEFAULT_STREAM_URL) ?: DEFAULT_STREAM_URL

    private fun showUrlDialog() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(streamUrl())
            textDirection = android.view.View.TEXT_DIRECTION_LTR
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val wrapper = android.widget.FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.url_title)
            .setMessage(R.string.url_message)
            .setView(wrapper)
            .setPositiveButton(R.string.save) { _, _ ->
                saveUrl(input.text.toString().trim().ifEmpty { DEFAULT_STREAM_URL })
            }
            .setNeutralButton(R.string.reset) { _, _ -> saveUrl(DEFAULT_STREAM_URL) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun saveUrl(url: String) {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_URL, url).apply()
        controller?.let { c ->
            if (c.playWhenReady) {
                c.setMediaItem(buildMediaItem(url))
                c.prepare()
                c.play()
            } else {
                c.stop()
                c.clearMediaItems()
            }
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1
            )
        }
    }
}
