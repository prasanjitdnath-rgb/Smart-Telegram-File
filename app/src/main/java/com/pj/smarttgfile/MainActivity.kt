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
        web.setDownloadListener { url, _, _, mime, _ -> save(url, mime) }
        val port = Python.getInstance().getModule("server")
            .callAttr("start", filesDir.absolutePath, cacheDir.absolutePath,
                assets.open("index.html").bufferedReader().readText(), token).toInt()
        val base = "http://127.0.0.1:$port"
        CookieManager.getInstance().setCookie(base, "k=$token") { web.loadUrl(base) }
    }

    private fun save(url: String, mime: String) {
        val name = Uri.parse(url).getQueryParameter("n") ?: "download"
        Toast.makeText(this, "Downloading $name", Toast.LENGTH_SHORT).show()
        Thread {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, mime)
            }
            val dest = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            val msg = try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.setRequestProperty("Cookie", "k=$token")
                var n = 0L
                c.inputStream.use { i -> contentResolver.openOutputStream(dest!!)!!.use { n = i.copyTo(it) } }
                check(c.contentLengthLong < 0 || n == c.contentLengthLong)
                "Saved to Downloads: $name"
            } catch (e: Exception) {
                dest?.let { contentResolver.delete(it, null, null) }; "Download failed: $name"
            }
            runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
        }.start()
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
