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
        root.addView(web); setContentView(root)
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
                startActivityForResult(i, 1); return true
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
        val port = Python.getInstance().getModule("server")
            .callAttr("start", filesDir.absolutePath, cacheDir.absolutePath,
                assets.open("index.html").bufferedReader().readText(), token).toInt()
        base = "http://127.0.0.1:$port"
        CookieManager.getInstance().setCookie(base, "k=$token") { web.loadUrl(base) }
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
                try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(dest, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                catch (e: Exception) { Toast.makeText(this, "No app can open this file", Toast.LENGTH_LONG).show() }
            }
        } catch (e: Exception) {
            dest?.let { contentResolver.delete(it, null, null) }; note("Download failed: $name")
        }
        runOnUiThread { web.keepScreenOn = false }
    }

    override fun onStop() {
        super.onStop()
        js("document.querySelector('video')?.pause()")
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        val clip = data?.clipData
        val uris = if (res != RESULT_OK) null
            else if (clip != null) Array(clip.itemCount) { clip.getItemAt(it).uri }
            else data?.data?.let { arrayOf(it) }
        picker?.onReceiveValue(uris); picker = null
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (full != null) web.webChromeClient?.onHideCustomView()
        else web.evaluateJavascript("back()") { if (it != "true") moveTaskToBack(true) }
    }
}
