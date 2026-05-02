package com.example.cbtstudy

import android.annotation.SuppressLint
import android.app.*
import android.app.admin.DevicePolicyManager
import android.util.Log
import android.content.*
import android.os.*
import android.view.*
import android.webkit.*
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView

enum class AppScreen { HOME, LOGIN, EXAM }

class MainActivity : ComponentActivity() {

    private var isKioskActive = false
    private var sesiId        = 0
    private var sesiToken     = ""

    private var currentScreen by mutableStateOf(AppScreen.HOME)

    private var examWebView: WebView? = null

    private var cheatAttempts    = 0
    private val CHEAT_LIMIT      = 5
    private val _cheatCount      = mutableIntStateOf(0)
    private val _showNyontek     = mutableStateOf(false)

    private val _exitVerifying   = mutableStateOf(false)
    private val _exitErrMsg      = mutableStateOf<String?>(null)

    // ── onCreate ─────────────────────────────────────────────────────────────
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    // ← gunakan isKioskActive sebagai guard utama
                    isKioskActive -> {
                        if (examWebView?.canGoBack() == true) {
                            examWebView?.goBack()
                        } else {
                            recordCheatAttempt("Tombol BACK ditekan")
                        }
                    }
                    currentScreen == AppScreen.LOGIN -> {
                        currentScreen = AppScreen.HOME
                    }
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })

        setContent { MaterialTheme { CBTApp() } }
    }

    // ── onUserLeaveHint ───────────────────────────────────────────────────────
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (isKioskActive) {   // ← PERBAIKAN: pakai isKioskActive
            recordCheatAttempt("Tombol HOME/RECENT ditekan")
        }
    }

    // ── onPause ───────────────────────────────────────────────────────────────
    override fun onPause() {
        super.onPause()
        if (isKioskActive) {   // ← PERBAIKAN: pakai isKioskActive
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_NEW_TASK
                )
            }
            val pending = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            Handler(Looper.getMainLooper()).postDelayed({
                if (isKioskActive) try { pending.send() } catch (_: Exception) {}
            }, 200)
            Handler(Looper.getMainLooper()).postDelayed({
                if (isKioskActive) try { pending.send() } catch (_: Exception) {}
            }, 500)
        }
    }

    // ── onStop ────────────────────────────────────────────────────────────────
    override fun onStop() {
        super.onStop()
        if (isKioskActive) {   // ← PERBAIKAN: pakai isKioskActive
            val i = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
            startActivity(i)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && isKioskActive) applyImmersive()
    }

    override fun onResume() {
        super.onResume()
        if (isKioskActive) applyImmersive()
    }

    // ── Blokir tombol fisik ───────────────────────────────────────────────────
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (isKioskActive) return when (keyCode) {
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_RECENT_APPS,
            KeyEvent.KEYCODE_APP_SWITCH,
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_SEARCH,
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_POWER -> true
            else -> super.onKeyDown(keyCode, event)
        }
        return super.onKeyDown(keyCode, event)
    }

    // ── Catat percobaan keluar ────────────────────────────────────────────────
    private fun recordCheatAttempt(ket: String) {
        cheatAttempts++
        _cheatCount.intValue = cheatAttempts
        logEvent("peringatan", "Percobaan ke-$cheatAttempts: $ket")

        if (cheatAttempts >= CHEAT_LIMIT) {
            _showNyontek.value = true
            logEvent("diskualifikasi", "🚨 NYONTEK TERDETEKSI — ${cheatAttempts}x coba keluar. Mengeluarkan peserta otomatis.")

            // ✅ Panggil API untuk update status sesi menjadi diskualifikasi di server
            ApiService.diskualifikasiSesi(this, sesiId, sesiToken) { success ->
                if (success) {
                    Log.d("MainActivity", "Status diskualifikasi berhasil dikirim ke server")
                } else {
                    Log.e("MainActivity", "Gagal mengirim status diskualifikasi ke server")
                }
            }

            Handler(Looper.getMainLooper()).postDelayed({
                exitKioskMode()
                currentScreen = AppScreen.HOME
                sesiId = 0
                sesiToken = ""
                cheatAttempts = 0
                _cheatCount.intValue = 0
                _showNyontek.value = false
            }, 3000)
        }
    }

    // ── Root Composable ───────────────────────────────────────────────────────
    @Composable
    fun CBTApp() {
        var examUrl        by remember { mutableStateOf("") }
        var sesiInfo       by remember { mutableStateOf<SesiInfo?>(null) }
        var showExitDlg    by remember { mutableStateOf(false) }
        var wrongExitCount by remember { mutableIntStateOf(0) }
        var exitLocked     by remember { mutableStateOf(false) }

        val cheatCount    by _cheatCount
        val showNyontek   by _showNyontek
        val exitVerifying by _exitVerifying
        val exitErrMsg    by _exitErrMsg

        when (currentScreen) {
            AppScreen.HOME -> HomeScreen(onMulaiUjian = {
                currentScreen = AppScreen.LOGIN
            })

            AppScreen.LOGIN -> LoginScreen { url, info ->
                examUrl        = url
                sesiInfo       = info
                wrongExitCount = 0
                exitLocked     = false
                cheatAttempts  = 0
                _cheatCount.intValue = 0
                _showNyontek.value   = false
                _exitErrMsg.value    = null
                enterKioskMode()            // ← PERBAIKAN: kiosk aktif DULU
                currentScreen = AppScreen.EXAM  // ← baru pindah screen
            }

            AppScreen.EXAM -> ExamScreen(
                url          = examUrl,
                info         = sesiInfo,
                exitLocked   = exitLocked,
                wrongCount   = wrongExitCount,
                cheatCount   = cheatCount,
                showNyontek  = showNyontek,
                onExitRequest = { showExitDlg = true }
            )
        }

        if (showExitDlg) {
            ExitDialog(
                wrongCount  = wrongExitCount,
                isVerifying = exitVerifying,
                errMsg      = exitErrMsg,
                onTry       = { pin ->
                    _exitVerifying.value = true
                    _exitErrMsg.value    = null

                    ApiService.verifyExitPin(this@MainActivity, sesiId, pin) { ok, msg ->
                        _exitVerifying.value = false
                        if (ok) {
                            exitKioskMode()
                            currentScreen  = AppScreen.HOME
                            sesiId         = 0
                            sesiToken      = ""
                            examUrl        = ""
                            sesiInfo       = null
                            wrongExitCount = 0
                            exitLocked     = false
                            cheatAttempts  = 0
                            _cheatCount.intValue = 0
                            _showNyontek.value   = false
                            showExitDlg    = false
                        } else {
                            wrongExitCount++
                            _exitErrMsg.value = msg.ifEmpty { "PIN keluar salah!" }
                            logEvent("peringatan", "PIN keluar salah ke-$wrongExitCount")
                            if (wrongExitCount >= 3) {
                                exitLocked  = true
                                showExitDlg = false
                                _exitErrMsg.value = null
                                logEvent("peringatan", "🔒 Tombol keluar dikunci — 3x salah PIN")
                            }
                        }
                    }
                },
                onDismiss = {
                    _exitErrMsg.value = null
                    showExitDlg = false
                }
            )
        }
    }

    // ── Layar HOME ────────────────────────────────────────────────────────────
    @Composable
    fun HomeScreen(onMulaiUjian: () -> Unit) {
        Box(
            Modifier.fillMaxSize().background(Color(0xFF0F1117)),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier  = Modifier.fillMaxWidth().padding(horizontal = 36.dp),
                shape     = RoundedCornerShape(20.dp),
                colors    = CardDefaults.cardColors(containerColor = Color(0xFF181D27)),
                elevation = CardDefaults.cardElevation(16.dp)
            ) {
                Column(
                    Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    Text("🎓", fontSize = 56.sp,
                        textAlign = TextAlign.Center,
                        modifier  = Modifier.fillMaxWidth())
                    Text("CBT UJIAN", fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color      = Color.White,
                        textAlign  = TextAlign.Center)
                    Text("Aplikasi Ujian Berbasis Komputer",
                        fontSize  = 14.sp,
                        color     = Color(0xFF8899AA),
                        textAlign = TextAlign.Center)
                    HorizontalDivider(color = Color(0xFF252D42))
                    Button(
                        onClick  = onMulaiUjian,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape    = RoundedCornerShape(12.dp),
                        colors   = ButtonDefaults.buttonColors(containerColor = Color(0xFF4F8EF7))
                    ) {
                        Text("MULAI UJIAN", color = Color.White,
                            fontWeight    = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            fontSize      = 16.sp)
                    }
                }
            }
        }
    }

    // ── Layar LOGIN ───────────────────────────────────────────────────────────
    @Composable
    fun LoginScreen(onSuccess: (String, SesiInfo?) -> Unit) {
        var pin     by remember { mutableStateOf("") }
        var loading by remember { mutableStateOf(false) }
        var errMsg  by remember { mutableStateOf<String?>(null) }

        Box(
            Modifier.fillMaxSize().background(Color(0xFF0F1117)),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier  = Modifier.fillMaxWidth().padding(horizontal = 36.dp),
                shape     = RoundedCornerShape(20.dp),
                colors    = CardDefaults.cardColors(containerColor = Color(0xFF181D27)),
                elevation = CardDefaults.cardElevation(16.dp)
            ) {
                Column(
                    Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("🎓", fontSize = 48.sp,
                        textAlign = TextAlign.Center,
                        modifier  = Modifier.fillMaxWidth())
                    Text("CBT UJIAN", fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color      = Color.White,
                        textAlign  = TextAlign.Center)
                    Text("Masukkan PIN 8 digit dari pengawas",
                        fontSize  = 13.sp,
                        color     = Color(0xFF8899AA),
                        textAlign = TextAlign.Center)

                    HorizontalDivider(color = Color(0xFF252D42))

                    OutlinedTextField(
                        value         = pin,
                        onValueChange = {
                            if (it.length <= 8 && it.all(Char::isDigit)) {
                                pin = it; errMsg = null
                            }
                        },
                        label           = { Text("Kode PIN (8 digit)", color = Color(0xFF8899AA)) },
                        placeholder     = { Text("00000000", color = Color(0xFF404860)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine      = true,
                        isError         = errMsg != null,
                        modifier        = Modifier.fillMaxWidth(),
                        textStyle       = LocalTextStyle.current.copy(
                            fontFamily    = FontFamily.Monospace,
                            fontSize      = 22.sp,
                            letterSpacing = 6.sp,
                            fontWeight    = FontWeight.Bold,
                            color         = Color.White
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor   = Color(0xFF4F8EF7),
                            unfocusedBorderColor = Color(0xFF252D42),
                            cursorColor          = Color(0xFF4F8EF7),
                            errorBorderColor     = Color(0xFFF25757)
                        )
                    )

                    errMsg?.let {
                        Text(it, color = Color(0xFFF25757), fontSize = 12.sp,
                            textAlign = TextAlign.Center)
                    }

                    Button(
                        onClick = {
                            when {
                                pin.length < 8 -> errMsg = "PIN harus 8 digit"
                                else -> {
                                    loading = true; errMsg = null
                                    ApiService.verifyPin(this@MainActivity, pin) {
                                            success, urlOrError, id, token, _, info ->
                                        loading = false
                                        if (success && urlOrError != null) {
                                            sesiId    = id
                                            sesiToken = token
                                            onSuccess(urlOrError, info)
                                        } else {
                                            errMsg = urlOrError ?: "Verifikasi gagal"
                                        }
                                    }
                                }
                            }
                        },
                        enabled  = !loading && pin.length == 8,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape    = RoundedCornerShape(12.dp),
                        colors   = ButtonDefaults.buttonColors(
                            containerColor         = Color(0xFF4F8EF7),
                            disabledContainerColor = Color(0xFF252D42)
                        )
                    ) {
                        if (loading) {
                            CircularProgressIndicator(Modifier.size(18.dp),
                                color = Color.White, strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Memverifikasi…", color = Color.White,
                                fontWeight = FontWeight.Bold)
                        } else {
                            Text("MULAI UJIAN", color = Color.White,
                                fontWeight    = FontWeight.Bold,
                                letterSpacing = 1.sp)
                        }
                    }
                    Text(AppConfig.BASE_URL, fontSize = 9.sp,
                        color     = Color(0xFF303848),
                        textAlign = TextAlign.Center)
                }
            }
        }
    }

    // ── Layar UJIAN ───────────────────────────────────────────────────────────
    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    fun ExamScreen(
        url: String, info: SesiInfo?,
        exitLocked: Boolean, wrongCount: Int,
        cheatCount: Int, showNyontek: Boolean,
        onExitRequest: () -> Unit
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {

                Surface(color = Color(0xFF0D1526), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment     = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("🎓", fontSize = 18.sp)
                            Column {
                                Text(info?.peserta ?: "Ujian Berlangsung",
                                    color      = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize   = 12.sp)
                                Text(
                                    if (info != null)
                                        "${info.nis} · ${info.kelas} · ${info.namaUjian}"
                                    else "Mode Kiosk Aktif",
                                    fontSize = 10.sp, color = Color(0xFF6B7898)
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            TextButton(
                                onClick  = { if (!exitLocked) onExitRequest() },
                                enabled  = !exitLocked,
                                modifier = Modifier.height(32.dp)
                            ) {
                                Text(
                                    if (exitLocked) "🔒 TERKUNCI" else "⏏ KELUAR",
                                    fontSize = 11.sp,
                                    color = when {
                                        exitLocked   -> Color(0xFF444444)
                                        wrongCount > 0 -> Color(0xFFF5A623)
                                        else         -> Color(0xFFF25757)
                                    }
                                )
                            }
                            if (wrongCount in 1..2)
                                Text("Salah $wrongCount/3", fontSize = 9.sp,
                                    color = Color(0xFFF5A623))
                            if (exitLocked)
                                Text("Hubungi pengawas", fontSize = 9.sp,
                                    color = Color(0xFF888888))
                        }
                    }
                }

                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).also { wv ->
                            examWebView = wv
                            configureWebView(wv)
                            wv.loadUrl(url)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            AnimatedVisibility(
                visible  = showNyontek,
                enter    = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 60.dp)
            ) {
                NyontekBanner(cheatCount)
            }
        }
    }

    // ── Banner NYONTEK ────────────────────────────────────────────────────────
    @Composable
    fun NyontekBanner(count: Int) {
        val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
            initialValue = 0.92f, targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation  = tween(500, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ), label = "scale"
        )
        Surface(
            color           = Color(0xFFCC0000),
            modifier        = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            shape           = RoundedCornerShape(12.dp),
            shadowElevation = 8.dp
        ) {
            Column(
                Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("⚠  TERDETEKSI MENCOBA KELUAR  ⚠",
                    color         = Color.White,
                    fontWeight    = FontWeight.Black,
                    fontSize      = (17 * pulse).sp,
                    textAlign     = TextAlign.Center,
                    letterSpacing = 0.5.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Sudah $count kali mencoba keluar ujian.\nAktivitas ini dicatat & dilaporkan ke pengawas!",
                    color     = Color(0xFFFFCCCC),
                    fontSize  = 12.sp,
                    textAlign = TextAlign.Center)
            }
        }
    }

    // ── Dialog KELUAR ─────────────────────────────────────────────────────────
    @Composable
    fun ExitDialog(
        wrongCount: Int,
        isVerifying: Boolean,
        errMsg: String?,
        onTry: (String) -> Unit,
        onDismiss: () -> Unit
    ) {
        var pin by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { if (!isVerifying) onDismiss() },
            containerColor   = Color(0xFF181D27),
            shape            = RoundedCornerShape(16.dp),
            icon             = { Text("🔐", fontSize = 28.sp) },
            title            = {
                Text("Keluar Kiosk", color = Color.White, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Hanya pengawas yang boleh menutup ujian.",
                        color = Color(0xFF8899AA), fontSize = 13.sp)

                    if (wrongCount > 0) {
                        Surface(
                            color    = Color(0x33F5A623),
                            shape    = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "⚠  Salah ${wrongCount}x — " +
                                        if (wrongCount >= 2) "1 percobaan tersisa!"
                                        else "${3 - wrongCount} percobaan tersisa",
                                color    = Color(0xFFF5A623),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value         = pin,
                        onValueChange = { if (!isVerifying) pin = it.filter(Char::isDigit) },
                        label         = { Text("PIN Keluar Pengawas", color = Color(0xFF8899AA)) },
                        placeholder   = { Text("0000", color = Color(0xFF404860)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine    = true,
                        isError       = errMsg != null,
                        enabled       = !isVerifying,
                        modifier      = Modifier.fillMaxWidth(),
                        textStyle     = LocalTextStyle.current.copy(
                            fontFamily    = FontFamily.Monospace,
                            fontSize      = 22.sp,
                            letterSpacing = 6.sp,
                            fontWeight    = FontWeight.Bold,
                            color         = Color.White
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor   = Color(0xFF4F8EF7),
                            unfocusedBorderColor = Color(0xFF252D42),
                            errorBorderColor     = Color(0xFFF25757)
                        ),
                        supportingText = {
                            errMsg?.let {
                                Text(it, color = Color(0xFFF25757), fontSize = 12.sp)
                            }
                        }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick  = { if (pin.isNotBlank() && !isVerifying) onTry(pin) },
                    enabled  = pin.isNotBlank() && !isVerifying,
                    colors   = ButtonDefaults.buttonColors(containerColor = Color(0xFF4F8EF7))
                ) {
                    if (isVerifying) {
                        CircularProgressIndicator(Modifier.size(16.dp),
                            color = Color.White, strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("Memeriksa…", color = Color.White)
                    } else {
                        Text("Konfirmasi", color = Color.White)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { if (!isVerifying) onDismiss() }) {
                    Text("Batal", color = Color(0xFF8899AA))
                }
            }
        )
    }

    // ── WebView konfigurasi ───────────────────────────────────────────────────
    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(wv: WebView) {
        wv.settings.apply {
            javaScriptEnabled    = true
            domStorageEnabled    = true
            loadWithOverviewMode = true
            useWideViewPort      = true
            builtInZoomControls  = false
            displayZoomControls  = false
            setSupportZoom(false)
            cacheMode            = WebSettings.LOAD_DEFAULT
            allowFileAccess      = false
            allowContentAccess   = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP)
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            userAgentString = "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/112.0.0.0 Mobile Safari/537.36"
        }

        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                super.onPageFinished(view, loadedUrl)
                view?.evaluateJavascript("""
                    (function(){
                        document.addEventListener('contextmenu',e=>e.preventDefault(),true);
                        document.addEventListener('selectstart',e=>e.preventDefault(),true);
                        document.addEventListener('copy',  e=>e.preventDefault(),true);
                        document.addEventListener('cut',   e=>e.preventDefault(),true);
                        document.addEventListener('paste', e=>e.preventDefault(),true);
                        var s=document.createElement('style');
                        s.textContent='*{-webkit-user-select:none!important;user-select:none!important;}';
                        document.head&&document.head.appendChild(s);
                    })();
                """.trimIndent(), null)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?, request: WebResourceRequest?
            ): Boolean = false

            override fun onReceivedError(
                view: WebView?, request: WebResourceRequest?, error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true)
                    logEvent("koneksi_terputus", "Error: ${error?.description}")
            }

            @Suppress("DEPRECATION")
            override fun onReceivedSslError(
                view: WebView?, handler: SslErrorHandler?, error: android.net.http.SslError?
            ) = handler?.proceed() ?: Unit
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView?, isDialog: Boolean,
                isUserGesture: Boolean, resultMsg: android.os.Message?
            ): Boolean { logEvent("multi_tab", "Popup diblokir"); return false }

            override fun onConsoleMessage(msg: ConsoleMessage?) = true
        }
    }

    // ── Kiosk helpers ─────────────────────────────────────────────────────────
    private fun enterKioskMode() {
        KioskState.allowRestart = true
        isKioskActive = true   // ← set TRUE paling awal sebelum apapun
        applyImmersive()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            try {
                val dpm  = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
                val comp = ComponentName(this, AdminReceiver::class.java)
                if (dpm.isDeviceOwnerApp(packageName)) {
                    dpm.setLockTaskPackages(comp, arrayOf(packageName))
                    startLockTask()
                }
            } catch (_: Exception) {}
        }
        startKioskService()
        logEvent("mulai_ujian", "Device: ${ApiService.getDeviceId(this)}")
    }

    private fun exitKioskMode() {
        KioskState.allowRestart = false
        isKioskActive = false  // ← set FALSE paling awal
        stopKioskService()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) stopLockTask()
        } catch (_: Exception) {}
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        examWebView?.destroy()
        examWebView = null
    }

    private fun applyImmersive() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun startKioskService() {
        val i = Intent(this, KioskForegroundService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i)
        else startService(i)
    }

    private fun stopKioskService() =
        stopService(Intent(this, KioskForegroundService::class.java))

    private fun logEvent(jenis: String, ket: String = "") =
        ApiService.logAktivitas(this, sesiId, sesiToken, jenis, ket)
}