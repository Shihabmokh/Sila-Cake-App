package com.silacake.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewClientCompat

class MainActivity : FragmentActivity() {

    companion object {
        const val HOST = "appassets.androidplatform.net"
        const val START_URL = "https://$HOST/assets/www/index.html"
    }

    private lateinit var web: WebView
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pausedAt = 0L
    private lateinit var loader: WebViewAssetLoader
    private var printView: WebView? = null

    private val pickFile = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        fileCallback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
        fileCallback = null
    }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        loader = WebViewAssetLoader.Builder()
            .setDomain(HOST)
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        web = WebView(this)
        setContentView(web)

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
        }
        // The page draws its own dark theme; stop Android from auto-darkening it.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(web.settings, false)
        }
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        web.addJavascriptInterface(Bridge(this), "SilaNative")

        web.webViewClient = object : WebViewClientCompat() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(request.url)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (url.host == HOST) return false
                if (url.scheme == "https") openExternal(url)
                return true
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: FileChooserParams?
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                return try {
                    pickFile.launch("*/*")
                    true
                } catch (e: Exception) {
                    fileCallback = null
                    false
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript("(window.silaBack&&window.silaBack())===true") { handled ->
                    if (handled != "true") finish()
                }
            }
        })

        Reminders.createChannel(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (savedInstanceState == null) web.loadUrl(START_URL) else web.restoreState(savedInstanceState)
    }

    override fun onPause() {
        super.onPause()
        pausedAt = System.currentTimeMillis()
    }

    override fun onResume() {
        super.onResume()
        // Ask the page to lock again after a minute in the background.
        if (pausedAt > 0 && System.currentTimeMillis() - pausedAt > 60_000) {
            web.evaluateJavascript("window.silaLock&&window.silaLock()", null)
        }
    }

    fun setDarkBars(dark: Boolean) {
        runOnUiThread {
            val bar = if (dark) 0xFF170B10.toInt() else ContextCompat.getColor(this, R.color.vanilla)
            window.navigationBarColor = bar
            window.statusBarColor = ContextCompat.getColor(this, R.color.burgundy)
            WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = !dark
            web.setBackgroundColor(if (dark) 0xFF170B10.toInt() else ContextCompat.getColor(this, R.color.vanilla))
        }
    }

    private val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK

    fun canBiometric(): Boolean =
        BiometricManager.from(this).canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS

    fun showBiometric() {
        runOnUiThread {
            if (!canBiometric()) { sendBio(false); return@runOnUiThread }
            val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = sendBio(true)
                    override fun onAuthenticationError(code: Int, msg: CharSequence) = sendBio(false)
                })
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("سيلا كيك")
                .setSubtitle("افتح التطبيق بالبصمة")
                .setNegativeButtonText("استخدم الرمز")
                .setAllowedAuthenticators(authenticators)
                .build()
            prompt.authenticate(info)
        }
    }

    private fun sendBio(ok: Boolean) {
        web.post { web.evaluateJavascript("window.silaBio&&window.silaBio($ok)", null) }
    }

    /** Lays out [html] in an offscreen WebView and hands it to the system print dialog (printer or "Save as PDF"). */
    fun printHtml(html: String, title: String) {
        runOnUiThread {
            val pv = WebView(this)
            printView = pv // keep a reference until printing is done
            pv.settings.javaScriptEnabled = false
            pv.settings.allowFileAccess = false
            pv.settings.allowContentAccess = false
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(pv.settings, false)
            }
            pv.webViewClient = object : WebViewClientCompat() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    loader.shouldInterceptRequest(request.url)

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

                override fun onPageFinished(view: WebView, url: String) {
                    if (view !== printView) return
                    // Give the bundled fonts a moment to apply before snapshotting the pages.
                    Handler(Looper.getMainLooper()).postDelayed({
                        if (view !== printView) return@postDelayed
                        try {
                            val pm = getSystemService(Context.PRINT_SERVICE) as PrintManager
                            val attrs = PrintAttributes.Builder()
                                .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                                .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                                .build()
                            pm.print(title, view.createPrintDocumentAdapter(title), attrs)
                        } catch (_: Exception) {
                        }
                    }, 600)
                }
            }
            pv.loadDataWithBaseURL("https://$HOST/assets/www/", html, "text/html", "UTF-8", null)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    fun openExternal(url: Uri) {
        if (url.scheme != "https") return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }
}
