package com.mrunited.onepisu

import android.annotation.SuppressLint
import android.app.Dialog
import android.app.DownloadManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.view.ViewGroup
import android.webkit.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.mrunited.onepisu.data.CookieVault
import com.mrunited.onepisu.data.NetworkTunnel
import com.mrunited.onepisu.data.TunnelMode
import com.mrunited.onepisu.ui.theme.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class BrowserActivity : ComponentActivity() {

    companion object {
        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }

    private lateinit var vault: CookieVault
    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val visitedOrigins = LinkedHashSet<String>()

    private var slotId: String = ""
    private var slotName: String = ""
    private var baseUrl: String = ""

    private var mainWebView: WebView? = null
    private var splitWebView: WebView? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback ?: return@registerForActivityResult
        var results: Array<Uri>? = null
        if (result.resultCode == RESULT_OK && result.data != null) {
            val data = result.data!!
            if (data.clipData != null) {
                val count = data.clipData!!.itemCount
                results = Array(count) { i -> data.clipData!!.getItemAt(i).uri }
            } else if (data.data != null) {
                results = arrayOf(data.data!!)
            }
        }
        callback.onReceiveValue(results)
        filePathCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        vault = CookieVault(this)

        slotId = intent.getStringExtra("slot_id") ?: ""
        slotName = intent.getStringExtra("slot_name") ?: "Onepisu Browser"
        baseUrl = intent.getStringExtra("service_url") ?: "https://www.google.com"
        visitedOrigins.add(vault.normalizeOrigin(baseUrl))

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val wv = mainWebView
                if (wv != null && wv.canGoBack()) {
                    wv.goBack()
                } else {
                    saveCookiesAndClose()
                }
            }
        })

        setContent {
            OnepisuTheme {
                var isDesktop by remember { mutableStateOf(baseUrl.contains("whatsapp.com")) }
                var isSplit by remember { mutableStateOf(false) }
                var isFullscreen by remember { mutableStateOf(false) }
                var progress by remember { mutableIntStateOf(0) }
                var currentTitle by remember { mutableStateOf(slotName) }
                var pillOffsetX by remember { mutableFloatStateOf(0f) }
                var pillOffsetY by remember { mutableFloatStateOf(0f) }

                LaunchedEffect(isFullscreen) {
                    val controller = WindowCompat.getInsetsController(window, window.decorView)
                    controller.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    if (isFullscreen) {
                        controller.hide(WindowInsetsCompat.Type.systemBars())
                    } else {
                        controller.show(WindowInsetsCompat.Type.systemBars())
                    }
                }

                val rootMod = if (isFullscreen) {
                    Modifier.fillMaxSize().background(NavyBg).imePadding()
                } else {
                    Modifier.fillMaxSize().background(NavyBg).statusBarsPadding().navigationBarsPadding().imePadding()
                }

                Box(modifier = rootMod) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (!isFullscreen) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(NavyCard)
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                IconButton(onClick = { saveCookiesAndClose() }) {
                                    Icon(Icons.Default.ArrowBack, contentDescription = "Tutup", tint = GoldAccent)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(slotName, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(currentTitle, color = TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                ToolbarChip("Full", false) { isFullscreen = true }
                                Spacer(Modifier.width(4.dp))
                                ToolbarChip("Split", isSplit) { isSplit = !isSplit }
                                Spacer(Modifier.width(4.dp))
                                ToolbarChip("PC", isDesktop) {
                                    isDesktop = !isDesktop
                                    mainWebView?.let { wv ->
                                        wv.settings.userAgentString = if (isDesktop) DESKTOP_UA else MOBILE_UA
                                        wv.settings.useWideViewPort = true
                                        wv.settings.loadWithOverviewMode = isDesktop
                                        wv.reload()
                                    }
                                    Toast.makeText(this@BrowserActivity, if (isDesktop) "Mode Desktop" else "Mode Mobile", Toast.LENGTH_SHORT).show()
                                }
                                IconButton(onClick = { mainWebView?.reload() }) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Reload", tint = GoldAccent)
                                }
                                IconButton(onClick = { mainWebView?.loadUrl(baseUrl) }) {
                                    Icon(Icons.Default.Home, contentDescription = "Home", tint = TextSecondary)
                                }
                            }
                        }

                        if (progress in 1..99) {
                            LinearProgressIndicator(
                                progress = { progress / 100f },
                                color = GoldAccent,
                                trackColor = NavyBg,
                                modifier = Modifier.fillMaxWidth().height(2.dp)
                            )
                        }

                        Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            AndroidView(
                                factory = { ctx ->
                                    WebView(ctx).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                    }.also { wv ->
                                        mainWebView = wv
                                        setupWebView(wv, { progress = it }, { if (it.isNotBlank()) currentTitle = it })
                                        NetworkTunnel.applyToWebView(ctx) { wv.loadUrl(baseUrl) }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().weight(if (isSplit) 0.55f else 1f)
                            )

                            if (isSplit) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth().background(NavyCardInner).padding(horizontal = 10.dp, vertical = 2.dp)
                                ) {
                                    Text("Split Google (Berbagi Sesi Cookie)", color = GoldAccent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { isSplit = false }, modifier = Modifier.size(26.dp)) {
                                        Icon(Icons.Default.Close, contentDescription = "Tutup Split", tint = TextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                }
                                AndroidView(
                                    factory = { ctx ->
                                        WebView(ctx).apply {
                                            layoutParams = ViewGroup.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT
                                            )
                                        }.also { wv ->
                                            splitWebView = wv
                                            setupWebView(wv, {}, {})
                                            wv.loadUrl("https://www.google.com")
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().weight(0.45f)
                                )
                            }
                        }
                    }

                    // Tombol mini melayang (bisa digeser) saat mode Fullscreen aktif
                    if (isFullscreen) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 36.dp, end = 12.dp)
                                .offset { IntOffset(pillOffsetX.roundToInt(), pillOffsetY.roundToInt()) }
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color(0xCC0F172A))
                                .border(1.dp, GoldAccent.copy(alpha = 0.75f), RoundedCornerShape(20.dp))
                                .pointerInput(Unit) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        pillOffsetX += dragAmount.x
                                        pillOffsetY += dragAmount.y
                                    }
                                }
                                .clickable { isFullscreen = false }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("Menu ▾", color = GoldAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun ToolbarChip(label: String, active: Boolean, onClick: () -> Unit) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (active) GoldAccent else NavyCardInner)
                .border(1.dp, if (active) GoldAccent else NavyBorder, RoundedCornerShape(8.dp))
                .clickable { onClick() }
                .padding(horizontal = 7.dp, vertical = 5.dp)
        ) {
            Text(label, color = if (active) Color(0xFF0F172A) else TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView(webView: WebView, onProgress: (Int) -> Unit, onTitle: (String) -> Unit) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            useWideViewPort = true
            loadWithOverviewMode = false
            mediaPlaybackRequiresUserGesture = false
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = if (baseUrl.contains("whatsapp.com")) DESKTOP_UA else MOBILE_UA
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            try {
                val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                val req = DownloadManager.Request(Uri.parse(url)).apply {
                    setMimeType(mimeType)
                    val cookies = CookieManager.getInstance().getCookie(url)
                    if (!cookies.isNullOrBlank()) addRequestHeader("Cookie", cookies)
                    addRequestHeader("User-Agent", userAgent)
                    val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                    setTitle(fileName)
                    setDescription("Mengunduh lewat Onepisu...")
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                }
                dm.enqueue(req)
                Toast.makeText(this@BrowserActivity, "Mengunduh ke folder Download...", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {}
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    visitedOrigins.add(vault.normalizeOrigin(url))
                    return false
                }
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    true
                } catch (_: Exception) {
                    true
                }
            }

            override fun onReceivedHttpAuthRequest(view: WebView?, handler: HttpAuthHandler?, host: String?, realm: String?) {
                val p = NetworkTunnel.load(this@BrowserActivity)
                if (p.mode == TunnelMode.PROXY && p.proxyUser.isNotBlank()) {
                    handler?.proceed(p.proxyUser, p.proxyPass)
                } else {
                    super.onReceivedHttpAuthRequest(view, handler, host, realm)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!url.isNullOrBlank() && (url.startsWith("http://") || url.startsWith("https://"))) {
                    visitedOrigins.add(vault.normalizeOrigin(url))
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) = onProgress(newProgress)

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) onTitle(title)
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@BrowserActivity.filePathCallback?.onReceiveValue(null)
                this@BrowserActivity.filePathCallback = filePathCallback
                val intent = try {
                    fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                } catch (_: Exception) {
                    Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                }
                return try {
                    fileChooserLauncher.launch(intent)
                    true
                } catch (_: Exception) {
                    this@BrowserActivity.filePathCallback = null
                    false
                }
            }

            override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
                val popupDialog = Dialog(this@BrowserActivity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
                val popupWebView = WebView(this@BrowserActivity)
                setupWebView(popupWebView, {}, {})
                popupWebView.webChromeClient = object : WebChromeClient() {
                    override fun onCloseWindow(window: WebView?) {
                        popupDialog.dismiss()
                        popupWebView.destroy()
                    }
                }
                popupDialog.setContentView(
                    popupWebView,
                    ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                )
                popupDialog.setOnDismissListener { popupWebView.destroy() }
                popupDialog.show()
                val transport = resultMsg?.obj as? WebView.WebViewTransport
                transport?.webView = popupWebView
                resultMsg?.sendToTarget()
                return true
            }
        }
    }

    private fun saveCookiesAndClose() {
        uiScope.launch {
            CookieManager.getInstance().flush()
            if (slotId.isNotBlank()) vault.snapshotActiveCookiesToAccount(slotId, visitedOrigins)
            finish()
        }
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
        if (slotId.isNotBlank()) {
            uiScope.launch { vault.snapshotActiveCookiesToAccount(slotId, visitedOrigins) }
        }
    }

    override fun onDestroy() {
        mainWebView?.destroy()
        splitWebView?.destroy()
        uiScope.cancel()
        super.onDestroy()
    }
}
