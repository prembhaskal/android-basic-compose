package dev.personal.excalidroid

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File

class MainActivity : AppCompatActivity(), BridgeHost {

    private lateinit var webView: WebView
    private lateinit var bridge: AndroidBridge
    private lateinit var docIo: AndroidDocumentIO
    private lateinit var prefsStore: PrefsStore

    private var pageLoaded = false
    private var pendingIncoming: Pair<Uri, String>? = null
    private var pendingOpenCallback: ((Uri?) -> Unit)? = null
    private var pendingCreateCallback: ((Uri?) -> Unit)? = null
    private var pendingFileChooserCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val cb = pendingFileChooserCallback
            pendingFileChooserCallback = null
            if (cb == null) return@registerForActivityResult
            if (result.resultCode != RESULT_OK || result.data == null) {
                cb.onReceiveValue(null)
                return@registerForActivityResult
            }
            val data = result.data!!
            val uris = mutableListOf<Uri>()
            data.clipData?.let { clip ->
                for (i in 0 until clip.itemCount) {
                    clip.getItemAt(i).uri?.let { uris.add(it) }
                }
            }
            if (uris.isEmpty()) {
                data.data?.let { uris.add(it) }
            }
            cb.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
        }

    private val openDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val cb = pendingOpenCallback
            pendingOpenCallback = null
            if (uri != null) {
                takePersistablePermissions(uri)
            }
            cb?.invoke(uri)
        }

    private val createDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val cb = pendingCreateCallback
            pendingCreateCallback = null
            val uri = if (result.resultCode == RESULT_OK) result.data?.data else null
            if (uri != null) {
                takePersistablePermissions(uri)
            }
            cb?.invoke(uri)
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        docIo = AndroidDocumentIO(contentResolver)
        val fileStore = FileStore(
            io = docIo,
            backupRoot = File(filesDir, "backups"),
            maxBackupsPerFile = 20,
        )
        val recentsStore = RecentsStore(File(filesDir, "recents.json"))
        prefsStore = PrefsStore(
            prefsFile = File(filesDir, "prefs.json"),
            libraryFile = File(filesDir, "library.excalidrawlib"),
        )

        applyKeepScreenOn(prefsStore.loadPrefs().keepScreenOn)

        webView = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            overScrollMode = View.OVER_SCROLL_NEVER
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                allowUniversalAccessFromFileURLs = false
                builtInZoomControls = false
                displayZoomControls = false
                setSupportZoom(false)
            }
        }

        bridge = AndroidBridge(
            webView = webView,
            host = this,
            docIo = docIo,
            fileStore = fileStore,
            recentsStore = recentsStore,
            prefsStore = prefsStore,
        )

        val assetLoader = WebViewAssetLoader.Builder()
            .setDomain(ASSET_DOMAIN)
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView.addJavascriptInterface(bridge, "AndroidBridge")
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?,
            ): Boolean {
                pendingFileChooserCallback?.onReceiveValue(null)
                pendingFileChooserCallback = filePathCallback
                val allowMultiple =
                    fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, allowMultiple)
                }
                return try {
                    fileChooserLauncher.launch(intent)
                    true
                } catch (_: Exception) {
                    pendingFileChooserCallback = null
                    false
                }
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                val url = request.url
                if (url.scheme != "https" || url.host != ASSET_DOMAIN) {
                    return blockedResponse()
                }
                val path = url.path ?: ""
                if (path.startsWith(BLOB_PATH_PREFIX)) {
                    val token = Uri.decode(path.removePrefix(BLOB_PATH_PREFIX))
                    val bytes = bridge.consumeBlob(token)
                        ?: return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                    return WebResourceResponse(
                        "application/json",
                        "utf-8",
                        200,
                        "OK",
                        mapOf("Cache-Control" to "no-store"),
                        ByteArrayInputStream(bytes),
                    )
                }
                return assetLoader.shouldInterceptRequest(url) ?: blockedResponse()
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean {
                // Keep all navigation locked to the bundled asset origin.
                val url = request.url
                return !(url.scheme == "https" && url.host == ASSET_DOMAIN)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                pageLoaded = true
            }
        }

        setContentView(webView)

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (pageLoaded) {
                        bridge.emitEvent("backPressed")
                    } else {
                        finish()
                    }
                }
            },
        )

        captureIncomingIntent(intent, deliverImmediately = false)
        webView.loadUrl("https://$ASSET_DOMAIN/assets/web/index.html")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureIncomingIntent(intent, deliverImmediately = pageLoaded)
    }

    override fun onResume() {
        super.onResume()
        if (pageLoaded) {
            bridge.emitEvent("resumed")
        }
    }

    override fun onDestroy() {
        bridge.shutdown()
        webView.removeJavascriptInterface("AndroidBridge")
        webView.destroy()
        super.onDestroy()
    }

    private fun captureIncomingIntent(intent: Intent?, deliverImmediately: Boolean) {
        val uri = extractIntentUri(intent) ?: return
        takePersistablePermissions(uri)
        bridge.allowUri(uri)
        val name = docIo.queryMetadata(uri).name
        if (deliverImmediately) {
            bridge.emitEvent(
                "incomingIntent",
                JSONObject().put("uri", uri.toString()).put("name", name),
            )
        } else {
            pendingIncoming = uri to name
        }
    }

    private fun extractIntentUri(intent: Intent?): Uri? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data
            Intent.ACTION_SEND -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            }
            else -> null
        }
    }

    private fun takePersistablePermissions(uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            contentResolver.takePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) {
            // Some providers (e.g. ACTION_SEND or read-only providers) don't grant persistable RW.
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                // Non-persistable grant; still usable for current session.
            }
        }
    }

    private fun blockedResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "utf-8",
        403,
        "Blocked",
        emptyMap(),
        ByteArrayInputStream(ByteArray(0)),
    )

    // ---- BridgeHost ----

    override fun launchOpenPicker(onResult: (Uri?) -> Unit) {
        pendingOpenCallback?.invoke(null)
        pendingOpenCallback = onResult
        openDocumentLauncher.launch(arrayOf("*/*"))
    }

    override fun launchCreatePicker(
        suggestedName: String,
        mimeType: String,
        onResult: (Uri?) -> Unit,
    ) {
        pendingCreateCallback?.invoke(null)
        pendingCreateCallback = onResult
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
            putExtra(Intent.EXTRA_TITLE, suggestedName)
        }
        createDocumentLauncher.launch(intent)
    }

    override fun shareBytes(fileName: String, mimeType: String, bytes: ByteArray) {
        val shareDir = File(cacheDir, "exports").apply { mkdirs() }
        val safeName = fileName.replace(Regex("[/\\\\:*?\"<>|]"), "_").ifBlank { "diagram" }
        val outFile = File(shareDir, safeName)
        outFile.writeBytes(bytes)
        val contentUri = FileProvider.getUriForFile(
            this,
            "${applicationContext.packageName}.fileprovider",
            outFile,
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(sendIntent, "Share $safeName"))
    }

    override fun openExternalUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        startActivity(intent)
    }

    override fun applyKeepScreenOn(enabled: Boolean) {
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun exitApp() {
        finish()
    }

    override fun hasPersistedPermission(uri: Uri): Boolean {
        return contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
    }

    override fun persistUriPermission(uri: Uri) {
        takePersistablePermissions(uri)
    }

    override fun consumePendingIncomingIntent(): Pair<Uri, String>? {
        val item = pendingIncoming
        pendingIncoming = null
        return item
    }

    companion object {
        private const val ASSET_DOMAIN = "appassets.androidplatform.net"
        private const val BLOB_PATH_PREFIX = "/__bridge_blob/"
    }
}
