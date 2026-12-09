package tv.paperplane.castprobe

import android.app.Activity
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.net.Uri
import android.graphics.Color
import android.util.Log
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

internal fun obj(vararg pairs: Pair<String, Any?>) = JSONObject().apply { pairs.forEach { put(it.first, it.second) } }
internal const val LAB = "Paperplane Cast Lab"
internal fun event(message: String) { Log.i("PaperplaneCast", message) }

class ProbeActivity : Activity(), SurfaceHolder.Callback {
    private lateinit var surface: SurfaceView
    private lateinit var label: TextView
    private lateinit var receiver: ProbeReceiver
    private var player: MediaPlayer? = null
    private var ready = false
    private var autoplay = true
    private var item = 0
    private var media: JSONObject? = null
    private var state = "IDLE"
    private var idleReason = "CANCELLED"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.rgb(20, 26, 29)) }
        surface = SurfaceView(this).also { it.holder.addCallback(this) }
        root.addView(surface, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        label = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 28f
            text = LAB
        }
        root.addView(label, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        receiver = ProbeReceiver(this)
        receiver.start()
    }

    internal fun note(message: String) = runOnUiThread {
        if (player == null) label.text = "$LAB\n$message"
    }

    internal fun status(): JSONArray {
        if (media == null) return JSONArray()
        val seconds = if (ready) (player?.currentPosition ?: 0) / 1000.0 else 0.0
        val info = obj("mediaSessionId" to item, "playerState" to state, "currentTime" to seconds,
            "playbackRate" to 1, "media" to media, "supportedMediaCommands" to 3,
            "volume" to obj("level" to 1, "muted" to false))
        if (state == "IDLE") info.put("idleReason", idleReason)
        return JSONArray().put(info)
    }

    internal fun command(type: String, data: JSONObject): Boolean {
        if (type == "LOAD") {
            val info = data.optJSONObject("media") ?: return false
            val url = Uri.parse(info.optString("contentUrl").ifBlank { info.optString("contentId") })
            if (url.scheme !in listOf("http", "https") || url.host.isNullOrBlank() || url.userInfo != null) {
                event("LOAD unsupported content identifier")
                return false
            }
            release()
            item++
            autoplay = data.optBoolean("autoplay", true)
            val start = (data.optDouble("currentTime", 0.0) * 1000).toLong().coerceAtLeast(0)
            media = info
            state = "BUFFERING"
            val instance = MediaPlayer()
            player = instance
            label.visibility = View.VISIBLE
            label.text = "Загружаем…"
            return try {
                instance.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                if (surface.holder.surface.isValid) instance.setDisplay(surface.holder)
                instance.setOnVideoSizeChangedListener { p, w, h ->
                    if (player === p && w > 0 && h > 0) {
                        val container = surface.parent as FrameLayout
                        val scale = minOf(container.width.toDouble() / w, container.height.toDouble() / h)
                        surface.layoutParams = FrameLayout.LayoutParams((w * scale).toInt(), (h * scale).toInt(), Gravity.CENTER)
                    }
                }
                instance.setOnPreparedListener { p ->
                    if (player === p) {
                        ready = true
                        if (start > 0) p.seekTo(start, MediaPlayer.SEEK_CLOSEST)
                        if (p.duration > 0) info.put("duration", p.duration / 1000.0)
                        if (autoplay) p.start()
                        state = if (autoplay) "PLAYING" else "PAUSED"
                        label.text = "Музыка с iPhone"
                        label.visibility = if (p.videoWidth > 0) View.GONE else View.VISIBLE
                        event("MEDIA prepared state=$state video=${p.videoWidth}x${p.videoHeight}")
                        receiver.updated()
                    }
                }
                instance.setOnInfoListener { p, what, _ ->
                    if (player === p && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                        label.visibility = View.GONE
                        event("MEDIA first video frame")
                    }
                    false
                }
                instance.setOnCompletionListener { if (it === player) finishItem("FINISHED") }
                instance.setOnErrorListener { p, what, extra ->
                    if (p === player) { event("MEDIA error what=$what extra=$extra"); finishItem("ERROR") }
                    true
                }
                instance.setDataSource(this, url)
                instance.prepareAsync()
                true
            } catch (e: Exception) {
                event("MEDIA open failed ${e.javaClass.simpleName}")
                finishItem("ERROR")
                false
            }
        }
        if (data.optInt("mediaSessionId", item) != item) return false
        val p = player ?: return false
        if (type == "STOP") { finishItem("CANCELLED"); return true }
        if (!ready) return false
        when (type) {
            "PAUSE" -> { p.pause(); state = "PAUSED" }
            "PLAY" -> { p.start(); state = "PLAYING" }
            "SEEK" -> {
                val seconds = data.optDouble("currentTime", -1.0)
                if (!seconds.isFinite() || seconds < 0) return false
                p.seekTo((seconds * 1000).toLong(), MediaPlayer.SEEK_CLOSEST)
            }
            else -> return false
        }
        return true
    }

    private fun finishItem(reason: String) {
        release()
        state = "IDLE"
        idleReason = reason
        label.visibility = View.VISIBLE
        label.text = if (reason == "ERROR") "Не удалось воспроизвести медиа" else LAB
        receiver.updated()
    }
    internal fun reset() {
        release()
        media = null
        state = "IDLE"
        label.visibility = View.VISIBLE
        label.text = LAB
    }
    private fun release() { ready = false; player?.release(); player = null }
    override fun surfaceCreated(holder: SurfaceHolder) { player?.setDisplay(holder) }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
    override fun surfaceDestroyed(holder: SurfaceHolder) { player?.setDisplay(null) }
    override fun onDestroy() { receiver.close(); release(); super.onDestroy() }
}
