package com.pj.smarttgfile

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.webkit.MimeTypeMap
import android.widget.FrameLayout
import android.widget.Toast
import com.chaquo.python.Python
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

class MainActivity : Activity() {
    private lateinit var web: WebView
    private var picker: ValueCallback<Array<Uri>>? = null
    private var full: View? = null
    private val token = UUID.randomUUID().toString()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = FrameLayout(this)
        web = WebView(this)
        val video = org.videolan.libvlc.util.VLCVideoLayout(this)
        root.setBackgroundColor(0xFF000000.toInt())
        root.addView(video); root.addView(web)
        buildLock(); root.addView(lockView); setContentView(root)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        vlc = LibVLC(this, arrayListOf("--network-caching=800"))
        mp = MediaPlayer(vlc); mp.attachViews(video, null, false, true)
        mp.setEventListener { e ->
            when (e.type) {
                MediaPlayer.Event.Buffering -> ev("buffer", e.buffering.toInt())
                MediaPlayer.Event.Playing -> ev("playing")
                MediaPlayer.Event.Paused -> ev("paused")
                MediaPlayer.Event.TimeChanged -> ev("time", e.timeChanged / 1000.0)
                MediaPlayer.Event.LengthChanged -> ev("length", e.lengthChanged / 1000.0)
                MediaPlayer.Event.EndReached -> ev("end")
                MediaPlayer.Event.EncounteredError -> ev("error")
                MediaPlayer.Event.Vout -> mp.currentVideoTrack?.let {
                    ev("size", if (it.orientation >= 4) it.height else it.width, if (it.orientation >= 4) it.width else it.height) }
            }
        }
        web.setBackgroundColor(0)
        web.addJavascriptInterface(Video(), "V")
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.addJavascriptInterface(Bridge(), "App")
        web.webViewClient = WebViewClient()
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                picker?.onReceiveValue(null); picker = cb
                val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                external = true; startActivityForResult(i, 1); return true
            }
            override fun onShowCustomView(v: View, cb: CustomViewCallback) {
                full = v; root.addView(v, ViewGroup.LayoutParams(-1, -1))
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            }
            override fun onHideCustomView() {
                full?.let { root.removeView(it) }; full = null
                window.decorView.systemUiVisibility = 0
            }
        }
        window.statusBarColor = 0xFF0C0A12.toInt()
        window.navigationBarColor = 0xFF0C0A12.toInt()
        web.loadDataWithBaseURL(null, """<body style="margin:0;height:100vh;display:grid;place-content:center;justify-items:center;gap:18px;background:#0c0a12;color:#f5f3fa;font:20px sans-serif">
<style>@keyframes p{50%{transform:scale(1.12)}}@keyframes r{to{transform:rotate(360deg)}}</style>
<div style="width:108px;height:108px;animation:p 1.2s infinite"><svg class="appicon" viewBox="18 18 72 72" width="100%" height="100%" aria-hidden="true"><defs><linearGradient id="lb" x2="1" y2="1"><stop stop-color="#2F2C4A"/><stop offset="1" stop-color="#1C1A30"/></linearGradient><linearGradient id="lc" x2="1" y2="1"><stop stop-color="#B583FF"/><stop offset="1" stop-color="#4B3CB5"/></linearGradient></defs><rect x="18.5" y="18.5" width="71" height="71" rx="17" fill="url(#lb)" stroke="#45416A"/><path d="M38.5,70A9.5,9.5 0 0 1 38.5,51Q41,51 43,49.5A13.3,13.3 0 0 1 68.5,49.5Q69,51 70,51A9.5,9.5 0 0 1 69.5,70Z" fill="url(#lc)" stroke="#C9B5FF" stroke-opacity=".35" stroke-width=".8"/></svg></div>My File
<div style="width:30px;height:30px;border-radius:50%;border:3px solid #8b5cf655;border-top-color:#8b5cf6;animation:r .8s linear infinite"></div></body>""", "text/html", "utf-8", null)
        val page = assets.open("index.html").bufferedReader().readText()
        Thread {
            val port = Python.getInstance().getModule("server")
                .callAttr("start", filesDir.absolutePath, cacheDir.absolutePath, page, token).toInt()
            runOnUiThread {
                base = "http://127.0.0.1:$port"
                CookieManager.getInstance().setCookie(base, "k=$token") { web.loadUrl(base) }
            }
        }.start()
    }

    private var vol = -1f

    inner class Bridge {
        @JavascriptInterface fun orient(o: String) = runOnUiThread {
            requestedOrientation = when (o) { "land" -> 6; "port" -> 7; else -> -1 }
        }
        @JavascriptInterface fun immersive(on: Boolean) = runOnUiThread {
            window.decorView.systemUiVisibility = if (on) 0x1006 else 0
            if (on) window.addFlags(128) else {
                window.clearFlags(128)
                window.attributes = window.attributes.apply { screenBrightness = -1f }
            }
        }
        @JavascriptInterface fun brightness(d: Float) = runOnUiThread {
            window.attributes = window.attributes.apply {
                screenBrightness = ((if (screenBrightness < 0) 0.5f else screenBrightness) + d).coerceIn(0.01f, 1f)
                web.evaluateJavascript("hud('Brightness ${(screenBrightness * 100).toInt()}%')", null)
            }
        }
        @JavascriptInterface fun volume(d: Float) = runOnUiThread {
            val a = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
            val max = a.getStreamMaxVolume(3)
            if (vol < 0 || Math.round(vol * max) != a.getStreamVolume(3)) vol = a.getStreamVolume(3).toFloat() / max
            vol = (vol + d).coerceIn(0f, 1f)
            a.setStreamVolume(3, Math.round(vol * max), 0)
            web.evaluateJavascript("hud('Volume ${(vol * 100).toInt()}%')", null)
        }
        @JavascriptInterface fun download(path: String, open: Boolean) { save(path, open) }
        @JavascriptInterface fun awake(on: Boolean) = runOnUiThread { web.keepScreenOn = on }
        @JavascriptInterface fun pip() = runOnUiThread {
            enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().build())
        }
    }

    private var base = ""
    private lateinit var vlc: LibVLC
    private lateinit var mp: MediaPlayer
    private fun ev(name: String, a: Any = 0, b: Any = 0) = js("window.vlcEvent&&vlcEvent('$name',$a,$b)")

    inner class Video {
        @JavascriptInterface fun play(path: String) = runOnUiThread {
            mp.stop()
            val media = Media(vlc, Uri.parse("$base$path?k=$token"))
            media.setHWDecoderEnabled(true, false); mp.media = media; media.release(); mp.play()
        }
        @JavascriptInterface fun tracks(kind: String): String {
            val out = org.json.JSONArray()
            (if (kind == "audio") mp.audioTracks else mp.spuTracks)?.forEach {
                out.put(org.json.JSONObject().put("id", it.id).put("name", it.name))
            }
            return out.toString()
        }
        @JavascriptInterface fun track(kind: String, id: Int) = runOnUiThread {
            if (kind == "audio") mp.setAudioTrack(id) else mp.setSpuTrack(id)
        }
        @JavascriptInterface fun playAt(path: String, sec: Double) = runOnUiThread {
            mp.stop()
            val media = Media(vlc, Uri.parse("$base$path?k=$token"))
            media.setHWDecoderEnabled(true, false)
            if (sec > 0) media.addOption(":start-time=$sec")
            mp.media = media; media.release(); mp.play()
        }
        @JavascriptInterface fun resume() = runOnUiThread { mp.play() }
        @JavascriptInterface fun pause() = runOnUiThread { mp.pause() }
        @JavascriptInterface fun stop() = runOnUiThread { mp.stop() }
        @JavascriptInterface fun seek(sec: Double) = runOnUiThread { mp.time = (sec * 1000).toLong() }
        @JavascriptInterface fun rate(r: Float) = runOnUiThread { mp.rate = r }
        @JavascriptInterface fun mute(on: Boolean) = runOnUiThread { mp.volume = if (on) 0 else 100 }
        @JavascriptInterface fun fit(fill: Boolean) = runOnUiThread {
            mp.videoScale = if (fill) MediaPlayer.ScaleType.SURFACE_FILL else MediaPlayer.ScaleType.SURFACE_BEST_FIT
        }
    }
    override fun onDestroy() { mp.release(); vlc.release(); super.onDestroy() }
    private val queue = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun js(code: String) = runOnUiThread { web.evaluateJavascript(code, null) }
    private fun note(text: String) = js("note(${org.json.JSONObject.quote(text)})")

    private fun save(path: String, open: Boolean) = queue.execute {
        val name = Uri.parse(base + path).getQueryParameter("n") ?: "download"
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.').lowercase())
            ?: "application/octet-stream"
        var dest: Uri? = null
        runOnUiThread { web.keepScreenOn = true }
        try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, mime)
            }
            dest = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
            val c = URL(base + path).openConnection() as HttpURLConnection
            c.setRequestProperty("Cookie", "k=$token")
            val total = c.contentLengthLong
            var done = 0L; var shown = -1L
            c.inputStream.use { input -> contentResolver.openOutputStream(dest!!)!!.use { out ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n); done += n
                    val pct = if (total > 0) done * 100 / total else 0
                    if (pct != shown) { shown = pct; note("$name: $pct%") }
                }
            } }
            check(total < 0 || done == total)
            note("Saved to Downloads: $name")
            if (open) runOnUiThread {
                try { external = true; startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(dest, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                catch (e: Exception) { Toast.makeText(this, "No app can open this file", Toast.LENGTH_LONG).show() }
            }
        } catch (e: Exception) {
            dest?.let { contentResolver.delete(it, null, null) }; note("Download failed: $name")
        }
        runOnUiThread { web.keepScreenOn = false }
    }

    override fun onStop() {
        super.onStop()
        if (mp.isPlaying) mp.pause()
        stoppedAt = SystemClock.elapsedRealtime()
        if (!external && !asking) lock()
    }

    // App lock: the phone's own fingerprint, face, PIN, pattern or password
    private lateinit var lockView: View
    private var asking = false
    private var external = false
    private var stoppedAt = 0L
    private var lastBack = 0L

    private fun buildLock() {
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setBackgroundColor(0xFF0C0A12.toInt()); isClickable = true
        }
        val icon = android.widget.ImageView(this).apply { setImageResource(R.drawable.logo) }
        val size = (96 * resources.displayMetrics.density).toInt()
        box.addView(icon, size, size)
        box.addView(android.widget.TextView(this).apply {
            text = "Tap to unlock"; textSize = 14f; setTextColor(0xFF9C96AD.toInt())
        }, android.widget.LinearLayout.LayoutParams(-2, -2).apply { topMargin = size / 4 })
        box.setOnClickListener { authenticate() }
        lockView = box
    }

    private fun lock() { lockView.visibility = View.VISIBLE }

    @Suppress("DEPRECATION")
    private fun authenticate() {
        if (asking) return
        val guard = getSystemService(android.app.KeyguardManager::class.java)
        val screen = guard.createConfirmDeviceCredentialIntent("Unlock My File", "Use your phone's screen lock")
        if (screen == null) {
            Toast.makeText(this, "Set a screen lock on your phone to protect this app", Toast.LENGTH_LONG).show()
            lockView.visibility = View.GONE; return
        }
        asking = true
        startActivityForResult(screen, 2)
    }

    private var unlockOnResume = true
    override fun onStart() {
        super.onStart()
        if (external && SystemClock.elapsedRealtime() - stoppedAt > 120_000) lock()
        external = false
        unlockOnResume = lockView.visibility == View.VISIBLE
    }
    override fun onResume() {
        super.onResume()
        if (unlockOnResume) { unlockOnResume = false; authenticate() }
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        if (req == 2) {
            asking = false; unlockOnResume = false   // after Cancel, wait for a tap instead of asking again
            if (res == RESULT_OK) lockView.visibility = View.GONE
            return
        }
        val clip = data?.clipData
        val uris = if (res != RESULT_OK) null
            else if (clip != null) Array(clip.itemCount) { clip.getItemAt(it).uri }
            else data?.data?.let { arrayOf(it) }
        picker?.onReceiveValue(uris); picker = null
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (lockView.visibility == View.VISIBLE) { moveTaskToBack(true); return }
        web.evaluateJavascript("back()") {
            if (it != "true") {
                val now = SystemClock.elapsedRealtime()
                if (now - lastBack < 2000) finish()
                else { lastBack = now; Toast.makeText(this, "Swipe back again to close", Toast.LENGTH_SHORT).show() }
            }
        }
    }
}
