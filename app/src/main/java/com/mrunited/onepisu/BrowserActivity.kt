package com.mrunited.onepisu

import android.annotation.SuppressLint
import android.app.Dialog
import android.app.DownloadManager
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import java.io.ByteArrayInputStream
import android.os.Build
import android.os.Bundle
import android.content.ContentValues
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import java.io.File
import java.io.FileOutputStream
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.mrunited.onepisu.data.CookieVault
import com.mrunited.onepisu.ui.theme.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt

class BrowserActivity : ComponentActivity() {

    companion object {
        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        // v1.4: WebRTC bisa membocorkan IP asli di luar tunnel/proxy WebView,
        // jadi dimatikan untuk SEMUA layanan, bukan cuma Muse.
        // v1.7 POOL: 3 akun terakhir tetap hidup. Buka ulang = halaman
        // langsung tampil, tanpa reload dari nol (ini cara aplikasi
        // multi-akun lain terasa instan). WebView dibuat dengan
        // applicationContext supaya tidak membocorkan Activity.
        private const val POOL_MAX = 3
        private val webViewPool = LinkedHashMap<String, WebView>(8, 0.75f, true)
        @Volatile private var spareWebView: WebView? = null
        private val bgScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

        @Synchronized fun poolTake(slotId: String): WebView? = webViewPool.remove(slotId)
        @Synchronized fun poolContains(slotId: String): Boolean = webViewPool.containsKey(slotId)

        @Synchronized
        fun poolPut(slotId: String, wv: WebView) {
            if (slotId.isBlank()) { try { wv.destroy() } catch (_: Exception) {}; return }
            webViewPool.remove(slotId)?.let { if (it !== wv) try { it.destroy() } catch (_: Exception) {} }
            webViewPool[slotId] = wv
            while (webViewPool.size > POOL_MAX) {
                val eldestKey = webViewPool.keys.first()
                val eldest = webViewPool.remove(eldestKey)
                try { eldest?.destroy() } catch (_: Exception) {}
            }
        }

        @Synchronized fun takeSpare(): WebView? {
            val s = spareWebView; spareWebView = null; return s
        }

        // Panaskan mesin WebView/Chromium + pasang proxy sejak dashboard,
        // supaya buka akun pertama tidak membayar biaya start mesin.
        fun prewarm(context: android.content.Context) {
            try {
                val appCtx = context.applicationContext
                if (spareWebView == null) {
                    spareWebView = WebView(appCtx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                }
            } catch (_: Exception) {}
        }

        const val WEBRTC_OFF_JS =
            "(function(){try{window.RTCPeerConnection=undefined;" +
            "window.webkitRTCPeerConnection=undefined;" +
            "window.mozRTCPeerConnection=undefined;}catch(e){}})();"
    }

    private lateinit var vault: CookieVault
    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val visitedOrigins = LinkedHashSet<String>()

    private var slotId: String = ""
    private var slotName: String = ""
    private var baseUrl: String = ""
    @Volatile private var resumedFromPool: Boolean = false
    private var currentFullscreen: Boolean = false

    private var mainWebView: WebView? = null
    @Volatile private var lastPageSnapshotAt: Long = 0L
    @Volatile private var sawLoginPage: Boolean = false

    private fun isLoginUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val u = url.lowercase()
        return u.contains("accounts.google.com") ||
            u.contains("/login") || u.contains("signin") ||
            u.contains("/oauth") || u.contains("checkpoint")
    }

    private fun isGoogleServiceUrl(url: String): Boolean =
        url.contains("google.com") || url.contains("youtube.com")

    /** Snapshot cookie di latar belakang (terkunci di CookieVault,
     *  aman dari balapan ganti akun). Dipakai setelah halaman selesai
     *  muat dan saat aplikasi dijeda, supaya login yang baru selesai
     *  langsung tersimpan walau aplikasi kemudian dimatikan. */
    private fun snapshotCookiesSoon(force: Boolean = false) {
        if (slotId.isBlank()) return
        val now = System.currentTimeMillis()
        if (!force && now - lastPageSnapshotAt < 5_000L) return
        lastPageSnapshotAt = now
        val originsCopy = LinkedHashSet(visitedOrigins)
        val v = vault
        val id = slotId
        bgScope.launch {
            try { v.snapshotActiveCookiesToAccount(id, originsCopy) } catch (_: Exception) {}
        }
    }
    private var splitWebView: WebView? = null
    private var webrtcScriptHandlers = mutableListOf<ScriptHandler>()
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
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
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
                    // Jangan pernah mendarat lagi di halaman login lama:
                    // riwayat WebView sesudah login berisi halaman
                    // login/redirect, tombol back HP dulu membawa user
                    // ke sana sehingga terasa "login ulang terus".
                    val list = try { wv.copyBackForwardList() } catch (_: Exception) { null }
                    val prevUrl = if (list != null && list.currentIndex > 0) {
                        list.getItemAtIndex(list.currentIndex - 1)?.url
                    } else null
                    if (isLoginUrl(prevUrl)) {
                        saveCookiesAndClose()
                    } else {
                        wv.goBack()
                    }
                } else {
                    saveCookiesAndClose()
                }
            }
        })

        setContent {
            OnepisuTheme {
                // Gmail/Drive/WhatsApp: tampilan desktop jauh lebih
                // gampang login dan dipakai daripada versi mobile
                // dasar; UA desktop juga stabil antar sesi.
                var isDesktop by remember {
                    mutableStateOf(
                        baseUrl.contains("whatsapp.com") ||
                        baseUrl.contains("mail.google.com") ||
                        baseUrl.contains("drive.google.com")
                    )
                }
                var currentUrl by remember { mutableStateOf("") }
                var isSplit by remember { mutableStateOf(false) }
                var isFullscreen by remember { mutableStateOf(false) }
                var progress by remember { mutableIntStateOf(0) }
                var currentTitle by remember { mutableStateOf(slotName) }
                var pillOffsetX by remember { mutableFloatStateOf(0f) }
                var pillOffsetY by remember { mutableFloatStateOf(0f) }

                // v1.7 mode normal: buka akun = tampil/muat SEKARANG.
                // Tanpa cek IP, tanpa gate, tanpa tunggu tunnel.
                fun loadAccountPage(reloadOnly: Boolean = false) {
                    val wv = mainWebView ?: return
                    val pooledUrl = wv.url ?: ""
                    // Halaman pool yang berhenti di layar login (mis.
                    // accounts.google.com) jangan ditampilkan lagi:
                    // cookie sesi baru saja di-inject ulang, muat dari
                    // alamat layanan supaya langsung masuk.
                    val pooledOnLoginPage = pooledUrl.contains("accounts.google.com") ||
                        pooledUrl.contains("/login") || pooledUrl.contains("signin")
                    val pooledPageReady = resumedFromPool && !reloadOnly && !pooledOnLoginPage &&
                        pooledUrl.isNotBlank() && pooledUrl != "about:blank"
                    if (reloadOnly) wv.reload()
                    else if (!pooledPageReady) wv.loadUrl(baseUrl)
                }

                LaunchedEffect(isFullscreen) {
                    currentFullscreen = isFullscreen
                    applySystemBars(isFullscreen)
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
                                // Area sentuh besar (52dp) + ikon jelas:
                                // panah kecil dulu susah ditekan.
                                Box(
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(NavyCardInner)
                                        .clickable { saveCookiesAndClose() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.ArrowBack,
                                        contentDescription = "Kembali ke dashboard",
                                        tint = GoldAccent,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    val titleTop = slotName
                                    Text(titleTop, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                                IconButton(onClick = {
                                    mainWebView?.reload()
                                }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Reload", tint = GoldAccent, modifier = Modifier.size(26.dp))
                                }
                                IconButton(onClick = {
                                    mainWebView?.loadUrl(baseUrl)
                                }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Default.Home, contentDescription = "Home", tint = TextSecondary, modifier = Modifier.size(26.dp))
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
                                    val pooled = poolTake(slotId)
                                    val wv = when {
                                        pooled != null -> {
                                            resumedFromPool = true
                                            (pooled.parent as? ViewGroup)?.removeView(pooled)
                                            pooled.onResume()
                                            pooled
                                        }
                                        else -> (takeSpare() ?: WebView(ctx.applicationContext)).apply {
                                            layoutParams = ViewGroup.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT
                                            )
                                        }
                                    }
                                    wv.also {
                                        mainWebView = it
                                        setupWebView(it, { progress = it }, { if (it.isNotBlank()) currentTitle = it }, isResume = resumedFromPool, onUrl = { currentUrl = it })
                                        loadAccountPage(reloadOnly = false)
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

                    // Petunjuk passkey: WebView tidak selalu bisa
                    // memakai passkey; jalur password/kode tetap ada
                    // lewat "Coba cara lain" di halaman Google.
                    if (currentUrl.contains("accounts.google.com")) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xE60F172A))
                                .border(1.dp, GoldAccent.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                "Diminta passkey? Ketuk \"Coba cara lain\" lalu pilih password atau kode verifikasi.",
                                color = TextPrimary, fontSize = 12.sp, textAlign = TextAlign.Center
                            )
                        }
                    }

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
                .padding(horizontal = 11.dp, vertical = 11.dp)
        ) {
            Text(label, color = if (active) Color(0xFF0F172A) else TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView(webView: WebView, onProgress: (Int) -> Unit, onTitle: (String) -> Unit, isResume: Boolean = false, onUrl: (String) -> Unit = {}) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        // v1.7.1: cookie pihak ketiga MENYALA. Dulu mati dan saklarnya
        // ikut hilang bersama menu Jaringan, jadi selalu mati: sesi
        // Google lintas domain (accounts <-> mail/drive) putus dan
        // Gmail minta login berulang. Mode normal tanpa VPN tidak
        // butuh pemblokiran ini.
        cm.setAcceptThirdPartyCookies(webView, true)
        // Pasang pemati WebRTC sejak awal dokumen untuk semua layanan.
        if (!isResume && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            try {
                webrtcScriptHandlers.add(
                    WebViewCompat.addDocumentStartJavaScript(webView, WEBRTC_OFF_JS, setOf("*"))
                )
            } catch (_: Exception) {}
        }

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
            userAgentString = if (
                baseUrl.contains("whatsapp.com") ||
                baseUrl.contains("mail.google.com") ||
                baseUrl.contains("drive.google.com")
            ) DESKTOP_UA else MOBILE_UA
            if (userAgentString == DESKTOP_UA) loadWithOverviewMode = true
            // v1.7 ngebut: cache penuh, gambar langsung, pre-raster.
            cacheMode = WebSettings.LOAD_DEFAULT
            loadsImagesAutomatically = true
            blockNetworkImage = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                offscreenPreRaster = true
            }
        }
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
            } catch (_: Exception) {}
        }
        if (!isResume) webView.addJavascriptInterface(DownloadJsBridge(), "OnepisuDL")

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            val guessedName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            if (url.startsWith("data:")) {
                saveBase64ToDownloads(url, guessedName, mimeType ?: "application/octet-stream")
                return@setDownloadListener
            }
            if (url.startsWith("blob:")) {
                val uJson = org.json.JSONObject.quote(url)
                val fJson = org.json.JSONObject.quote(guessedName)
                val js = "(function(){fetch(" + uJson + ").then(function(r){return r.blob();}).then(function(b){var fr=new FileReader();fr.onloadend=function(){OnepisuDL.saveBase64(fr.result," + fJson + ",b.type||'application/octet-stream');};fr.readAsDataURL(b);}).catch(function(e){OnepisuDL.onError(''+e);});})();"
                webView.evaluateJavascript(js, null)
                return@setDownloadListener
            }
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

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (isLoginUrl(url)) sawLoginPage = true
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    // Cadangan pemati WebRTC untuk semua layanan.
                    view?.evaluateJavascript(WEBRTC_OFF_JS, null)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!url.isNullOrBlank()) onUrl(url)
                if (!url.isNullOrBlank() && (url.startsWith("http://") || url.startsWith("https://"))) {
                    visitedOrigins.add(vault.normalizeOrigin(url))
                    // Simpan cookie segera setelah halaman selesai,
                    // terutama sesudah login Google selesai dan
                    // mendarat di Gmail/Drive.
                    snapshotCookiesSoon()
                    // Baru saja melewati halaman login dan sekarang
                    // sampai halaman layanan: bersihkan riwayat
                    // login/redirect supaya tombol back HP tidak
                    // membawa kembali ke layar login.
                    if (sawLoginPage && !isLoginUrl(url)) {
                        sawLoginPage = false
                        try { view?.clearHistory() } catch (_: Exception) {}
                    }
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

    inner class DownloadJsBridge {
        @JavascriptInterface
        fun saveBase64(dataUrl: String, fileName: String, mimeType: String) {
            runOnUiThread { saveBase64ToDownloads(dataUrl, fileName, mimeType) }
        }

        @JavascriptInterface
        fun onError(msg: String) {
            runOnUiThread {
                Toast.makeText(this@BrowserActivity, "Gagal unduh blob: $msg", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun saveBase64ToDownloads(dataUrl: String, rawName: String, mimeType: String) {
        try {
            val b64 = dataUrl.substringAfter("base64,", "")
            if (b64.isBlank()) return
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            var safeName = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "onepisu_file" }
            if (!safeName.contains(".")) {
                val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: "bin"
                safeName = "$safeName.$ext"
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val cv = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    Toast.makeText(this, "Tersimpan di Download/$safeName", Toast.LENGTH_SHORT).show()
                }
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.exists()) dir.mkdirs()
                val outFile = File(dir, safeName)
                FileOutputStream(outFile).use { it.write(bytes) }
                Toast.makeText(this, "Tersimpan di Download/$safeName", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal simpan file: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && currentFullscreen) applySystemBars(true)
    }

    @Suppress("DEPRECATION")
    private fun applySystemBars(fullscreen: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (fullscreen) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                window.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        or View.SYSTEM_UI_FLAG_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
            }
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                window.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
            }
        }
    }

    private fun saveCookiesAndClose() {
        // v1.7: tutup SEKARANG (tidak menunggu snapshot cookie),
        // WebView masuk pool, snapshot jalan di latar belakang.
        val wv = mainWebView
        if (wv != null && slotId.isNotBlank()) {
            try { (wv.parent as? ViewGroup)?.removeView(wv) } catch (_: Exception) {}
            try { wv.onPause() } catch (_: Exception) {}
            poolPut(slotId, wv)
        }
        if (slotId.isNotBlank()) {
            val originsCopy = LinkedHashSet(visitedOrigins)
            val v = vault
            val id = slotId
            bgScope.launch {
                try { v.snapshotActiveCookiesToAccount(id, originsCopy) } catch (_: Exception) {}
            }
        }
        finish()
    }

    override fun onPause() {
        super.onPause()
        // v1.7.1: snapshot ringan di latar belakang tiap jeda supaya
        // sesi login tidak hilang kalau Android mematikan proses.
        // Terkunci + ter-debounce, tidak memblokir UI.
        snapshotCookiesSoon()
    }

    override fun onDestroy() {
        // Main WebView tidak dihancurkan: dia hidup di pool untuk
        // dibuka lagi seketika. Split tetap dihancurkan.
        val wv = mainWebView
        if (wv != null && slotId.isNotBlank() && !poolContains(slotId)) {
            try { (wv.parent as? ViewGroup)?.removeView(wv) } catch (_: Exception) {}
            try { wv.onPause() } catch (_: Exception) {}
            poolPut(slotId, wv)
        }
        splitWebView?.destroy()
        uiScope.cancel()
        super.onDestroy()
    }
}
