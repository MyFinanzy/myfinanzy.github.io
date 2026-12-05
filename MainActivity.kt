package br.com.finanzy.notifications

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.io.OutputStreamWriter

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var pendingSaveContent: String? = null
    private var pendingSaveMime: String = "text/plain"
    private var pendingSaveName: String = "finanzy-export.txt"

    companion object {
        private const val FINANZY_URL = "https://silviosabinoo.github.io/Controle-Financeiro/"
        private const val REQUEST_FILE = 7101
        private const val REQUEST_SAVE = 7102
    }

    inner class FinanzyBridge {
        @JavascriptInterface fun saveSession(access: String, refresh: String, userId: String) {
            if (access.isBlank() || refresh.isBlank() || userId.isBlank()) return
            SessionStore.save(this@MainActivity, access, refresh, userId)
            BankNotificationListener.flushPending(this@MainActivity)
        }
        @JavascriptInterface fun clearSession() { SessionStore.clear(this@MainActivity) }
        @JavascriptInterface fun setNotificationConsent(value: Boolean) {
            SessionStore.setConsent(this@MainActivity, value)
        }
        @JavascriptInterface fun hasNotificationConsent(): Boolean = SessionStore.consent(this@MainActivity)
        @JavascriptInterface fun hasNotificationAccess(): Boolean = isNotificationListenerEnabled()
        @JavascriptInterface fun openNotificationSettings() {
            runOnUiThread { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
        @JavascriptInterface fun saveTextFile(filename: String, mimeType: String, content: String) {
            runOnUiThread { launchSaveFile(filename, mimeType, content) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        webView = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            addJavascriptInterface(FinanzyBridge(), "FinanzyAndroid")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                    val uri = request.url
                    val allowed = uri.scheme == "https" && uri.host == "silviosabinoo.github.io" && uri.path.startsWith("/Controle-Financeiro/")
                    if (allowed) return false
                    return try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                        true
                    } catch (_: Exception) { true }
                }
                override fun onPageFinished(view: WebView, url: String) {
                    super.onPageFinished(view, url)
                    if (url.startsWith(FINANZY_URL)) {
                        view.evaluateJavascript("window.updateAndroidPermissionUI && window.updateAndroidPermissionUI();", null)
                    }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    this@MainActivity.fileChooserCallback?.onReceiveValue(null)
                    this@MainActivity.fileChooserCallback = filePathCallback
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                    return try {
                        startActivityForResult(intent, REQUEST_FILE)
                        true
                    } catch (_: Exception) {
                        this@MainActivity.fileChooserCallback = null
                        false
                    }
                }
            }
        }
        setContentView(webView)
        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
        } else {
            webView.loadUrl(FINANZY_URL)
        }
    }

    private fun isNotificationListenerEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        val expected = ComponentName(this, BankNotificationListener::class.java).flattenToString()
        return enabled.split(":").any { it.equals(expected, ignoreCase = true) }
    }

    private fun launchSaveFile(filename: String, mimeType: String, content: String) {
        pendingSaveName = filename.substringAfterLast('/').ifBlank { "finanzy-export.txt" }
        pendingSaveMime = mimeType.substringBefore(';').ifBlank { "text/plain" }
        pendingSaveContent = content
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = pendingSaveMime
            putExtra(Intent.EXTRA_TITLE, pendingSaveName)
        }
        try { startActivityForResult(intent, REQUEST_SAVE) }
        catch (_: Exception) { pendingSaveContent = null; Toast.makeText(this, "Não foi possível abrir o salvamento de arquivo.", Toast.LENGTH_LONG).show() }
    }

    @Deprecated("Deprecated in Android API; retained for WebView file picker compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_FILE) {
            val result = if (resultCode == RESULT_OK && data?.data != null) arrayOf(data.data!!) else null
            fileChooserCallback?.onReceiveValue(result)
            fileChooserCallback = null
        } else if (requestCode == REQUEST_SAVE) {
            val uri = if (resultCode == RESULT_OK) data?.data else null
            val content = pendingSaveContent
            pendingSaveContent = null
            if (uri != null && content != null) {
                try {
                    contentResolver.openOutputStream(uri)?.use { stream -> OutputStreamWriter(stream, Charsets.UTF_8).use { it.write(content) } }
                    Toast.makeText(this, "Arquivo salvo.", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Falha ao salvar: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) webView.post { webView.evaluateJavascript("window.updateAndroidPermissionUI && window.updateAndroidPermissionUI();", null) }
    }

    @Deprecated("Deprecated in Android API; use system back navigation")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::webView.isInitialized) webView.saveState(outState)
        super.onSaveInstanceState(outState)
    }
}
