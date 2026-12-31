package org.tmimim.merkaz

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.print.PrintAttributes
import android.print.PrintManager
import android.util.Base64
import android.view.KeyEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private val FILE_CHOOSER_REQUEST = 1001

    private val appUrl: String get() = BuildConfig.APP_URL

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this)
        setContentView(webView)
        configureWebView(webView)

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
        } else {
            webView.loadUrl(appUrl)
        }

        // Check for a newer APK (native wrapper) in the background.
        UpdateManager(this).checkAsync()
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun configureWebView(wv: WebView) {
        val s: WebSettings = wv.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.javaScriptCanOpenWindowsAutomatically = true
        s.setSupportMultipleWindows(true)
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.allowFileAccess = true
        s.allowContentAccess = true
        s.mediaPlaybackRequiresUserGesture = true
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        s.userAgentString = s.userAgentString + " MerkazHanihulApp"

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

        wv.addJavascriptInterface(AndroidBridge(), "Android")

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                return handleExternalScheme(url)
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                view.evaluateJavascript(INJECT_JS, null)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                super.onReceivedError(view, request, error)
                if (request.isForMainFrame) {
                    view.loadUrl("file:///android_asset/offline.html")
                }
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            // Support window.open() used by the app's print pages.
            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message
            ): Boolean {
                val popup = WebView(this@MainActivity)
                configurePopup(popup)
                (resultMsg.obj as WebView.WebViewTransport).webView = popup
                resultMsg.sendToTarget()
                return true
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                fileChooserCallback?.onReceiveValue(null)
                fileChooserCallback = filePathCallback
                return try {
                    val intent = fileChooserParams.createIntent()
                    startActivityForResult(intent, FILE_CHOOSER_REQUEST)
                    true
                } catch (e: ActivityNotFoundException) {
                    fileChooserCallback = null
                    false
                }
            }
        }

        wv.setDownloadListener(DownloadListener { url, _, contentDisposition, mimeType, _ ->
            handleDownload(url, contentDisposition, mimeType)
        })
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configurePopup(popup: WebView) {
        val s = popup.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.javaScriptCanOpenWindowsAutomatically = true
        popup.addJavascriptInterface(AndroidBridge(), "Android")
        popup.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                view.evaluateJavascript(INJECT_JS, null)
            }
        }
        popup.webChromeClient = object : WebChromeClient() {
            override fun onCloseWindow(window: WebView) {
                (window.parent as? ViewGroup)?.removeView(window)
                window.destroy()
            }
        }
    }

    // Open mailto:, tel:, whatsapp:, and other external schemes outside the WebView.
    private fun handleExternalScheme(url: String): Boolean {
        val lower = url.lowercase()
        val external = lower.startsWith("mailto:") || lower.startsWith("tel:") ||
                lower.startsWith("sms:") || lower.startsWith("whatsapp:") ||
                lower.startsWith("intent:") || lower.startsWith("geo:") ||
                lower.startsWith("market:")
        if (external) {
            return try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                true
            } catch (e: Exception) {
                true
            }
        }
        return false
    }

    private fun handleDownload(url: String, contentDisposition: String?, mimeType: String?) {
        if (url.startsWith("blob:")) {
            // Routed instead through the injected JS -> AndroidBridge.saveBase64.
            webView.evaluateJavascript(blobReaderJs(url, mimeType ?: "application/octet-stream"), null)
            return
        }
        if (url.startsWith("data:")) {
            try {
                val comma = url.indexOf(',')
                val meta = url.substring(5, comma)
                val isB64 = meta.contains(";base64")
                val mime = meta.substringBefore(';').ifEmpty { mimeType ?: "application/octet-stream" }
                val dataPart = url.substring(comma + 1)
                val bytes = if (isB64) Base64.decode(dataPart, Base64.DEFAULT)
                else Uri.decode(dataPart).toByteArray()
                saveAndOpen(bytes, suggestName(mime), mime)
            } catch (e: Exception) { /* ignore */ }
            return
        }
        // http(s): hand to the system DownloadManager.
        try {
            val req = DownloadManager.Request(Uri.parse(url))
            req.setMimeType(mimeType)
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            val name = suggestName(mimeType ?: "")
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(req)
        } catch (e: Exception) { /* ignore */ }
    }

    private fun suggestName(mime: String): String {
        val ts = System.currentTimeMillis()
        val ext = when {
            mime.contains("pdf") -> "pdf"
            mime.contains("png") -> "png"
            mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
            mime.contains("csv") -> "csv"
            else -> "bin"
        }
        return "merkaz_$ts.$ext"
    }

    private fun saveAndOpen(bytes: ByteArray, filename: String, mime: String) {
        try {
            val dir = File(cacheDir, "downloads")
            if (!dir.exists()) dir.mkdirs()
            val f = File(dir, filename)
            FileOutputStream(f).use { it.write(bytes) }
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
            val view = Intent(Intent.ACTION_VIEW)
            view.setDataAndType(uri, mime)
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                startActivity(view)
            } catch (e: ActivityNotFoundException) {
                val share = Intent(Intent.ACTION_SEND)
                share.type = mime
                share.putExtra(Intent.EXTRA_STREAM, uri)
                share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(Intent.createChooser(share, "שיתוף").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        } catch (e: Exception) { /* ignore */ }
    }

    private fun printCurrentPage(view: WebView) {
        try {
            val printManager = getSystemService(Context.PRINT_SERVICE) as PrintManager
            val jobName = "מרכז הניהול"
            val adapter = view.createPrintDocumentAdapter(jobName)
            printManager.print(jobName, adapter, PrintAttributes.Builder().build())
        } catch (e: Exception) { /* ignore */ }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == FILE_CHOOSER_REQUEST) {
            val result = if (resultCode == RESULT_OK && data != null) {
                WebChromeClient.FileChooserParams.parseResult(resultCode, data)
            } else null
            fileChooserCallback?.onReceiveValue(result)
            fileChooserCallback = null
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && webView.canGoBack()) {
            webView.goBack()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    // ---- JS bridge exposed to the page as window.Android ----
    inner class AndroidBridge {
        @JavascriptInterface
        fun retry() {
            runOnUiThread { webView.loadUrl(appUrl) }
        }

        @JavascriptInterface
        fun printPage() {
            runOnUiThread { printCurrentPage(webView) }
        }

        @JavascriptInterface
        fun saveBase64(base64: String, filename: String, mime: String) {
            try {
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                val name = if (filename.isBlank()) suggestName(mime) else filename
                runOnUiThread { saveAndOpen(bytes, name, mime) }
            } catch (e: Exception) { /* ignore */ }
        }
    }

    private fun blobReaderJs(blobUrl: String, mime: String): String {
        // Fetch the blob, convert to base64, hand back to Android.saveBase64.
        return """
            (function(){
              fetch('$blobUrl').then(function(r){return r.blob();}).then(function(b){
                var fr = new FileReader();
                fr.onloadend = function(){
                  var d = fr.result || '';
                  var i = d.indexOf(',');
                  var b64 = i>=0 ? d.substring(i+1) : '';
                  var m = (b.type||'$mime');
                  var ext = m.indexOf('pdf')>=0?'pdf':(m.indexOf('png')>=0?'png':(m.indexOf('csv')>=0?'csv':'bin'));
                  Android.saveBase64(b64, 'merkaz_'+Date.now()+'.'+ext, m);
                };
                fr.readAsDataURL(b);
              }).catch(function(e){});
            })();
        """.trimIndent()
    }

    companion object {
        // Injected after each page load: flag the native app, shim window.print,
        // and route blob/data anchor downloads through the native bridge.
        private val INJECT_JS = """
            (function(){
              try { window.__MERKAZ_ANDROID__ = true; } catch(e){}
              try {
                window.print = function(){ if(window.Android && Android.printPage) Android.printPage(); };
              } catch(e){}
              try {
                document.addEventListener('click', function(ev){
                  var a = ev.target && ev.target.closest ? ev.target.closest('a[download]') : null;
                  if(!a) return;
                  var href = a.getAttribute('href')||'';
                  if(href.indexOf('blob:')===0 || href.indexOf('data:')===0){
                    // let the native DownloadListener / data handler take it
                  }
                }, true);
              } catch(e){}
            })();
        """.trimIndent()
    }
}
