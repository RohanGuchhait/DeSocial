package com.opensource.desocial.ui.web

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.ScriptHandler
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.opensource.desocial.R
import com.opensource.desocial.data.AppPrefs
import com.opensource.desocial.data.BlockedChannel
import com.opensource.desocial.data.ContentBlockerStore
import com.opensource.desocial.data.FaviconCache
import com.opensource.desocial.data.ShieldFilterLoader
import com.opensource.desocial.data.TrustedClock
import com.opensource.desocial.data.WebDataCleaner
import com.opensource.desocial.data.WebsiteThemeMode
import com.opensource.desocial.databinding.ActivityWebAppBinding
import com.opensource.desocial.model.Platform
import com.opensource.desocial.model.SupportedPlatforms
import com.opensource.desocial.util.RewardedAdHelper
import com.opensource.desocial.util.formatDuration

class WebAppActivity : AppCompatActivity() {

    private lateinit var binding: ActivityWebAppBinding
    private lateinit var prefs: AppPrefs
    private lateinit var contentBlockerStore: ContentBlockerStore
    private lateinit var platform: Platform
    private lateinit var rewardedAdHelper: RewardedAdHelper

    private val sessionToken by lazy { System.identityHashCode(this) }
    private var currentUrl: String = ""
    private var detectedVideoId: String = ""
    private var detectedChannelId: String = ""
    private var detectedChannelHandle: String = ""
    private var detectedChannelName: String = ""
    private var isDetectedVideoPlaying = false
    private var isMainPageLoading = false
    private var mainFrameHadError = false
    private var isOfflineVisible = false
    private var failedUrl: String? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var isNoisyAudioReceiverRegistered = false
    private var audioModeListener: Any? = null
    private var popupWebView: NestedScrollWebView? = null
    private var isCooldownVisible = false
    private var isStarted = false
    private var appliedDarkWeb = true
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var previousOrientation: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private val documentStartScripts = mutableListOf<ScriptHandler>()
    private var popupSpeedScript: ScriptHandler? = null

    private val noisyAudioReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pauseWebMedia()
            }
        }
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val callback = filePathCallback
        filePathCallback = null
        callback?.onReceiveValue(extractFileChooserUris(result.resultCode, result.data))
    }

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            onTick()
            if (isStarted) {
                handler.postDelayed(this, 1000L)
            }
        }
    }
    private val cooldownFrameUpdater = object : Runnable {
        override fun run() {
            if (!isStarted || !isCooldownVisible) return
            if (!prefs.isInCooldown()) {
                hideCooldown()
                return
            }
            updateCooldownSweep()
            binding.cooldownProgress.postOnAnimation(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = AppPrefs(this)
        contentBlockerStore = ContentBlockerStore(this)
        appliedDarkWeb = resolveUseDarkWeb()
        if (!appliedDarkWeb) {
            setTheme(R.style.Theme_DeSocial_WebApp_LightWeb)
        }

        super.onCreate(savedInstanceState)
        configureEdgeToEdgeNavBar()
        binding = ActivityWebAppBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val cooldownBaseBottomPadding = binding.cooldownOverlay.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            if (customView != null) {
                view.setPadding(0, 0, 0, 0)
            } else {
                // Let websites extend behind the bottom navigation bar; keep keyboard padding when open.
                view.setPadding(bars.left, bars.top, bars.right, ime.bottom)
            }
            binding.cooldownOverlay.setPadding(
                binding.cooldownOverlay.paddingLeft,
                binding.cooldownOverlay.paddingTop,
                binding.cooldownOverlay.paddingRight,
                cooldownBaseBottomPadding + bars.bottom,
            )
            insets
        }

        rewardedAdHelper = RewardedAdHelper(this)
        val resolved = resolvePlatform(intent)
        if (resolved == null) {
            finish()
            return
        }
        platform = resolved
        currentUrl = platform.url

        applyTaskLabel()
        setupWebView()
        applyWebTheme()
        setupSwipeRefresh()
        setupBackNavigation()

        binding.btnCloseApp.setOnClickListener {
            finishAndRemoveTask()
        }

        binding.txtWatchAd.setOnClickListener {
            onWatchAdClicked()
        }

        binding.btnPopupClose.setOnClickListener {
            closePopupWindow()
        }

        binding.btnRetryLoad.setOnClickListener {
            retryMainPageLoad()
        }

        if (savedInstanceState != null) {
            binding.webView.restoreState(savedInstanceState)
        } else {
            binding.webView.loadUrl(platform.url)
        }
    }

    override fun onStart() {
        super.onStart()
        if (resolveUseDarkWeb() != appliedDarkWeb) {
            recreate()
            return
        }

        isStarted = true
        TrustedClock.syncAsync(this)

        // Apply any away-time Auto Recovery before marking this web app active.
        prefs.syncAutoRecovery()
        updateActiveSessionState()

        applyWebTheme()
        syncDocumentStartScripts(binding.webView)
        applyShieldFilters(binding.webView)
        popupWebView?.let { popup ->
            syncPopupSpeedScript(popup)
            applyVideoSpeed(popup)
        }
        syncTimerUi()
        if (!isCooldownVisible) {
            binding.webView.onResume()
            popupWebView?.onResume()
        }

        // Run the timer between onStart and onStop so visible floating / multi-window
        // web apps keep consuming time even when another window has focus.
        handler.removeCallbacks(ticker)
        handler.postDelayed(ticker, 1000L)
        registerNetworkCallback()
        registerAudioInterruptionListeners()
    }

    override fun onStop() {
        super.onStop()
        isStarted = false
        unregisterNetworkCallback()
        unregisterAudioInterruptionListeners()
        handler.removeCallbacks(ticker)
        binding.cooldownProgress.removeCallbacks(cooldownFrameUpdater)
        // Anchor auto-recovery to the exact moment the user leaves the web app.
        prefs.syncAutoRecovery()
        AppPrefs.clearWebAppSession(sessionToken)
        pauseWebMedia()
        binding.webView.onPause()
        popupWebView?.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        binding.webView.saveState(outState)
    }

    override fun onDestroy() {
        isStarted = false
        handler.removeCallbacks(ticker)
        binding.cooldownProgress.removeCallbacks(cooldownFrameUpdater)
        rewardedAdHelper.clear()
        AppPrefs.clearWebAppSession(sessionToken)
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        binding.fullscreenContainer.removeAllViews()
        customView = null
        customViewCallback = null
        clearWebViewBlur()
        documentStartScripts.forEach { it.remove() }
        documentStartScripts.clear()
        binding.swipeRefreshContainer.removeCanChildScrollUpCallback()
        binding.webView.removeEnableSwipeRefreshCallback()
        binding.webView.stopNestedScroll()
        binding.webView.destroy()
        closePopupWindow()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun configureEdgeToEdgeNavBar() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
    }

    private fun resolvePlatform(intent: Intent?): Platform? {
        val idFromExtra = intent?.getStringExtra(EXTRA_PLATFORM_ID)
        val idFromUri = intent?.data?.lastPathSegment
        return SupportedPlatforms.findById(idFromExtra ?: idFromUri)
    }

    @Suppress("DEPRECATION")
    private fun applyTaskLabel() {
        val icon = FaviconCache.getCached(this, platform)
        val description = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ActivityManager.TaskDescription.Builder()
                .setLabel(platform.name)
                .build()
        } else {
            ActivityManager.TaskDescription(platform.name, icon)
        }
        setTaskDescription(description)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebViewSettings(webView: WebView) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
        }

        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(webView, true)
    }

    private fun setupWebView() {
        val webView = binding.webView
        configureWebViewSettings(webView)
        if (platform.id == PLATFORM_YOUTUBE) {
            webView.addJavascriptInterface(ContentBlockerBridge(), "DeSocialBlocker")
            webView.addJavascriptInterface(TimerChannelBridge(), "DeSocialTimer")
        }
        syncDocumentStartScripts(webView)

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                binding.pageProgress.visibility =
                    if (isMainPageLoading && newProgress in 1..99) View.VISIBLE else View.GONE
                binding.pageProgress.progress = newProgress
                if (newProgress == 100) {
                    isMainPageLoading = false
                    binding.swipeRefreshContainer.isRefreshing = false
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?,
            ): Boolean {
                return openPopupWindow(isDialog, resultMsg)
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                enterFullscreen(view, callback)
            }

            override fun onHideCustomView() {
                exitFullscreen()
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?,
            ): Boolean {
                return handleShowFileChooser(filePathCallback, fileChooserParams)
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url ?: return false
                val scheme = url.scheme?.lowercase()
                // Let non-web intents (such as mailto links) fail quietly instead of crashing WebView.
                return scheme != "http" && scheme != "https"
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                isMainPageLoading = true
                mainFrameHadError = false
                onUrlUpdated(url)
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                onUrlUpdated(url)
                if (view != null) {
                    applyShieldFilters(view, url)
                }
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                if (!mainFrameHadError) {
                    hideOfflineOverlay()
                }
                if (view != null) {
                    applyShieldFilters(view, url)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                isMainPageLoading = false
                binding.pageProgress.visibility = View.GONE
                binding.swipeRefreshContainer.isRefreshing = false
                if (!mainFrameHadError) {
                    hideOfflineOverlay()
                }
                onUrlUpdated(url)
                if (view != null) {
                    applyShieldFilters(view, url)
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    isMainPageLoading = false
                    binding.pageProgress.visibility = View.GONE
                    binding.swipeRefreshContainer.isRefreshing = false
                    if (isNetworkError(error?.errorCode)) {
                        mainFrameHadError = true
                        failedUrl = request.url?.toString()
                        showOfflineOverlay()
                    }
                }
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?,
            ): Boolean {
                if (!isFinishing && !isDestroyed) {
                    recreate()
                }
                return true
            }
        }
    }

    private fun isNetworkError(errorCode: Int?): Boolean {
        return when (errorCode) {
            WebViewClient.ERROR_HOST_LOOKUP,
            WebViewClient.ERROR_CONNECT,
            WebViewClient.ERROR_TIMEOUT,
            WebViewClient.ERROR_IO,
            WebViewClient.ERROR_PROXY_AUTHENTICATION -> true
            WebViewClient.ERROR_UNKNOWN -> !hasValidatedInternet()
            else -> false
        }
    }

    private fun hasValidatedInternet(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun showOfflineOverlay() {
        isOfflineVisible = true
        binding.offlineOverlay.visibility = View.VISIBLE
    }

    private fun hideOfflineOverlay() {
        isOfflineVisible = false
        failedUrl = null
        if (binding.offlineOverlay.visibility != View.GONE) {
            binding.offlineOverlay.visibility = View.GONE
        }
    }

    private fun retryMainPageLoad() {
        val target = failedUrl ?: currentUrl.ifBlank { platform.url }
        // Keep the offline overlay visible until the new page commits so Android's
        // raw WebView error page never flashes underneath while retrying.
        mainFrameHadError = false
        isMainPageLoading = true
        binding.pageProgress.progress = 15
        binding.pageProgress.visibility = View.VISIBLE
        binding.webView.loadUrl(target)
    }

    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val hasNet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (hasNet && isOfflineVisible && !isMainPageLoading) {
                    runOnUiThread {
                        if (isStarted && isOfflineVisible && !isMainPageLoading) {
                            retryMainPageLoad()
                        }
                    }
                }
            }
        }
        try {
            cm.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        } catch (_: Exception) {
        }
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        networkCallback = null
        try {
            getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
        }
    }

    // Keeps real window.open popups attached to WebViewTransport so window.opener.postMessage
    // and window.close() work for OAuth flows like "Continue with Google".
    private fun openPopupWindow(isDialog: Boolean, resultMsg: Message?): Boolean {
        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
        closePopupWindow()

        val popup = NestedScrollWebView(this)
        configureWebViewSettings(popup)
        popup.settings.userAgentString = popup.settings.userAgentString.replace("; wv)", ")")
        applyWebThemeTo(popup)

        var hasCommittedFirstLoad = false
        var isPopupPageLoading = false
        popup.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                binding.popupPageProgress.visibility =
                    if (isPopupPageLoading && newProgress in 1..99) View.VISIBLE else View.GONE
                binding.popupPageProgress.progress = newProgress
                if (newProgress == 100) {
                    isPopupPageLoading = false
                    binding.popupSwipeRefresh.isRefreshing = false
                }
            }

            override fun onCloseWindow(window: WebView?) {
                closePopupWindow()
            }
        }
        popup.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase()
                if (scheme != "http" && scheme != "https") return true

                val url = uri.toString()
                if (!hasCommittedFirstLoad && !isDialog && isSamePlatform(url, platform) && !isAuthUrl(url)) {
                    binding.webView.loadUrl(url)
                    closePopupWindow()
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (!url.isNullOrBlank() && url != "about:blank") {
                    hasCommittedFirstLoad = true
                    isPopupPageLoading = true
                    binding.txtPopupUrl.text = url
                    recordOtherHostIfNeeded(url)
                }
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (view != null && url != "about:blank") {
                    applyVideoSpeed(view)
                }
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                if (view != null && url != "about:blank") {
                    applyVideoSpeed(view)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url == "about:blank") return
                isPopupPageLoading = false
                binding.popupPageProgress.visibility = View.GONE
                binding.popupSwipeRefresh.isRefreshing = false
                if (!url.isNullOrBlank()) {
                    binding.txtPopupUrl.text = url
                }
                if (view != null) {
                    applyVideoSpeed(view)
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    isPopupPageLoading = false
                    binding.popupPageProgress.visibility = View.GONE
                    binding.popupSwipeRefresh.isRefreshing = false
                }
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?,
            ): Boolean {
                closePopupWindow()
                return true
            }
        }

        popupWebView = popup
        syncPopupSpeedScript(popup)
        binding.txtPopupUrl.text = ""
        binding.popupPageProgress.visibility = View.GONE
        binding.popupSwipeRefresh.isRefreshing = false
        binding.popupWebViewContainer.removeAllViews()
        binding.popupWebViewContainer.addView(
            popup,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        configureSwipeRefresh(binding.popupSwipeRefresh, popup)
        binding.popupBrowserOverlay.visibility = View.VISIBLE
        syncStatusBarBackground()

        transport.webView = popup
        resultMsg.sendToTarget()
        return true
    }

    private fun closePopupWindow() {
        val popup = popupWebView ?: return
        popupWebView = null
        popupSpeedScript?.remove()
        popupSpeedScript = null
        binding.popupBrowserOverlay.visibility = View.GONE
        binding.popupPageProgress.visibility = View.GONE
        binding.popupSwipeRefresh.isRefreshing = false
        binding.popupSwipeRefresh.removeCanChildScrollUpCallback()
        binding.popupSwipeRefresh.setOnRefreshListener(null)
        binding.txtPopupUrl.text = ""
        popup.removeEnableSwipeRefreshCallback()
        popup.stopNestedScroll()
        binding.popupWebViewContainer.removeAllViews()
        popup.stopLoading()
        popup.destroy()
        CookieManager.getInstance().flush()
        syncStatusBarBackground()
    }

    private fun syncStatusBarBackground() {
        val colorRes = if (popupWebView != null) {
            R.color.surface_card
        } else {
            R.color.bg_screen
        }
        binding.root.setBackgroundColor(ContextCompat.getColor(this, colorRes))
    }

    private fun isAuthUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("oauth") ||
            lower.contains("login") ||
            lower.contains("signin") ||
            lower.contains("sign-in") ||
            lower.contains("auth")
    }

    private fun setupSwipeRefresh() {
        configureSwipeRefresh(binding.swipeRefreshContainer, binding.webView)
    }

    private fun configureSwipeRefresh(
        container: ScrollAwareRefreshLayout,
        webView: NestedScrollWebView,
    ) {
        val distanceToTrigger = (DEFAULT_CIRCLE_TARGET_TIMES_1_5 * resources.displayMetrics.density).toInt()
        container.setDistanceToTriggerSync(distanceToTrigger)
        container.setColorSchemeColors(ContextCompat.getColor(this, R.color.accent))
        container.setProgressBackgroundColorSchemeColor(
            ContextCompat.getColor(this, R.color.surface_card),
        )
        container.setOnRefreshListener {
            if (container === binding.swipeRefreshContainer && isOfflineVisible) {
                retryMainPageLoad()
            } else {
                webView.reload()
            }
        }
        container.setCanChildScrollUpCallback {
            val blockedByOffline = container === binding.swipeRefreshContainer && isOfflineVisible
            if (blockedByOffline) {
                isCooldownVisible
            } else {
                isCooldownVisible || webView.canScrollVertically(-1)
            }
        }
        webView.setEnableSwipeRefreshCallback { enable ->
            container.isEnabled = enable
        }
    }

    private fun onUrlUpdated(url: String?) {
        if (!url.isNullOrBlank()) {
            currentUrl = url
            recordOtherHostIfNeeded(url)
            val watchVideoId = extractWatchVideoId(url)
            if (watchVideoId != detectedVideoId) {
                detectedVideoId = ""
                detectedChannelId = ""
                detectedChannelHandle = ""
                detectedChannelName = ""
                isDetectedVideoPlaying = false
            }
        }
        if (isStarted) {
            updateActiveSessionState()
            syncTimerUi()
        }
    }

    private fun recordOtherHostIfNeeded(url: String) {
        val uri = url.toUri()
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return
        val host = uri.host?.lowercase()?.removePrefix("www.") ?: return
        if (host.isNotEmpty() && !WebDataCleaner.isMainPlatformHost(host)) {
            prefs.recordVisitedHost(host)
        }
    }

    private fun activeUrl(): String = binding.webView.url ?: currentUrl

    private fun isSamePlatform(url: String, platform: Platform): Boolean {
        val uri = url.toUri()
        val host = uri.host?.lowercase() ?: return false
        val path = uri.path?.lowercase() ?: ""

        return when (platform.id) {
            PLATFORM_YOUTUBE -> {
                val isYouTubeHost = host == "youtube.com" || host.endsWith(".youtube.com")
                (isYouTubeHost && path != "/redirect") || host == "youtu.be"
            }
            "instagram" -> {
                host != "l.instagram.com" && host != "lm.instagram.com" &&
                    (host == "instagram.com" || host.endsWith(".instagram.com"))
            }
            "twitter" -> {
                host == "x.com" || host.endsWith(".x.com") ||
                    host == "twitter.com" || host.endsWith(".twitter.com")
            }
            "reddit" -> {
                host != "out.reddit.com" &&
                    (host == "reddit.com" || host.endsWith(".reddit.com") || host == "redd.it")
            }
            else -> host == platform.host || host.endsWith(".${platform.host}")
        }
    }

    private fun isYouTubeUrl(url: String): Boolean {
        val uri = url.toUri()
        val host = uri.host?.lowercase() ?: return false
        val path = uri.path?.lowercase() ?: ""
        val isYouTubeHost = host == "youtube.com" || host.endsWith(".youtube.com")
        return (isYouTubeHost && path != "/redirect") || host == "youtu.be"
    }

    private fun isShortFormContent(url: String): Boolean {
        val uri = url.toUri()
        val host = uri.host?.lowercase() ?: return false
        val path = uri.path?.lowercase() ?: return false

        val isYouTubeShorts = host.contains("youtube.com") &&
            (path == "/shorts" || path.startsWith("/shorts/"))
        val isInstagramReels = host.contains("instagram.com") &&
            (path == "/reel" || path.startsWith("/reel/") || path == "/reels" || path.startsWith("/reels/"))

        return isYouTubeShorts || isInstagramReels
    }

    private fun extractWatchVideoId(url: String): String {
        val uri = url.toUri()
        if (!isYouTubeUrl(url)) return ""
        return if (uri.path?.lowercase() == "/watch") uri.getQueryParameter("v").orEmpty() else ""
    }

    private fun isExcludedYouTube(url: String): Boolean {
        if (!isYouTubeUrl(url) || isShortFormContent(url)) return false
        if (prefs.getExcludedChannels().isEmpty()) return false

        val path = url.toUri().path.orEmpty()
        val channelIdMatch = Regex("^/channel/(UC[a-zA-Z0-9_-]{22})", RegexOption.IGNORE_CASE).find(path)
        if (channelIdMatch != null) {
            return prefs.isChannelExcluded(channelId = channelIdMatch.groupValues[1], handle = "", name = "")
        }
        val handleMatch = Regex("^/@([a-zA-Z0-9_.-]+)").find(path)
        if (handleMatch != null) {
            return prefs.isChannelExcluded(channelId = "", handle = "@${handleMatch.groupValues[1]}", name = "")
        }

        val watchVideoId = extractWatchVideoId(url)
        if (watchVideoId.isNotEmpty() && watchVideoId == detectedVideoId) {
            return prefs.isChannelExcluded(detectedChannelId, detectedChannelHandle, detectedChannelName)
        }
        return false
    }

    private fun updateActiveSessionState() {
        val active = isStarted && !prefs.isTimerPaused()
        AppPrefs.setWebAppSession(sessionToken, active)
    }

    private fun resolveUseDarkWeb(): Boolean {
        return when (prefs.websiteThemeMode) {
            WebsiteThemeMode.DARK -> true
            WebsiteThemeMode.LIGHT -> false
            WebsiteThemeMode.SYSTEM -> {
                val nightMask = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                nightMask == Configuration.UI_MODE_NIGHT_YES
            }
        }
    }

    private fun applyWebTheme() {
        applyWebThemeTo(binding.webView)
    }

    private fun syncDocumentStartScripts(webView: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        documentStartScripts.forEach { it.remove() }
        documentStartScripts.clear()

        val origins = setOf("https://${platform.host}", "https://*.${platform.host}")
        val scripts = ShieldFilterLoader.buildDocumentStartScripts(this, platform.id, prefs)
        for (script in scripts) {
            documentStartScripts.add(
                WebViewCompat.addDocumentStartJavaScript(webView, script, origins),
            )
        }
        if (prefs.videoSpeedEnabled) {
            documentStartScripts.add(
                WebViewCompat.addDocumentStartJavaScript(
                    webView,
                    ShieldFilterLoader.buildVideoSpeedScript(true, prefs.videoSpeed),
                    setOf("*"),
                ),
            )
        }
    }

    private fun syncPopupSpeedScript(webView: WebView) {
        popupSpeedScript?.remove()
        popupSpeedScript = null
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        if (!prefs.videoSpeedEnabled) return
        popupSpeedScript = WebViewCompat.addDocumentStartJavaScript(
            webView,
            ShieldFilterLoader.buildVideoSpeedScript(true, prefs.videoSpeed),
            setOf("*"),
        )
    }

    private fun applyVideoSpeed(webView: WebView) {
        webView.evaluateJavascript(
            ShieldFilterLoader.buildVideoSpeedScript(prefs.videoSpeedEnabled, prefs.videoSpeed),
            null,
        )
    }

    private fun applyShieldFilters(webView: WebView, url: String? = webView.url) {
        applyVideoSpeed(webView)

        val targetUrl = url ?: currentUrl
        if (targetUrl.isNotBlank() && !isSamePlatform(targetUrl, platform)) return
        val css = ShieldFilterLoader.buildCombinedCss(this, platform.id, prefs)
        webView.evaluateJavascript(ShieldFilterLoader.buildInjectionScript(css), null)

        val filterScripts = ShieldFilterLoader.buildFilterScripts(this, platform.id, prefs)
        if (filterScripts.isNotBlank()) {
            webView.evaluateJavascript(filterScripts, null)
        }

        if (platform.id == PLATFORM_YOUTUBE) {
            syncContentBlocker(webView)
            webView.evaluateJavascript(ShieldFilterLoader.buildYouTubeChannelWatcherScript(), null)
        }
    }

    @Suppress("DEPRECATION")
    private fun applyWebThemeTo(webView: WebView) {
        val settings = webView.settings
        webView.setBackgroundColor(ContextCompat.getColor(this, R.color.bg_screen))

        // Disable forced Dark-Reader-style inversion so only websites set to default/auto
        // follow prefers-color-scheme from the Activity's theme.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, false)
        } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            if (appliedDarkWeb && WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK_STRATEGY)) {
                WebSettingsCompat.setForceDarkStrategy(
                    settings,
                    WebSettingsCompat.DARK_STRATEGY_WEB_THEME_DARKENING_ONLY,
                )
                WebSettingsCompat.setForceDark(settings, WebSettingsCompat.FORCE_DARK_ON)
            } else {
                WebSettingsCompat.setForceDark(settings, WebSettingsCompat.FORCE_DARK_OFF)
            }
        }
    }

    private fun onTick() {
        val url = activeUrl()
        updateActiveSessionState()

        if (isExcludedYouTube(url)) {
            if (prefs.isActiveRecoveryEnabled &&
                isDetectedVideoPlaying &&
                extractWatchVideoId(url).isNotEmpty()
            ) {
                prefs.recoverActiveSeconds(1000L)
            } else {
                prefs.syncAutoRecovery()
            }
            if (isCooldownVisible) {
                hideCooldown()
            }
            return
        }

        if (prefs.isInCooldown()) {
            showCooldown()
            return
        }

        if (prefs.isTimerPaused()) {
            if (isCooldownVisible) {
                hideCooldown()
            }
            return
        }

        val rate = if (isShortFormContent(url)) 2 else 1
        val enteredCooldown = prefs.consumeSeconds(rate)
        if (enteredCooldown) {
            showCooldown()
        } else if (isCooldownVisible) {
            hideCooldown()
        }
    }

    private fun syncTimerUi() {
        prefs.syncCooldown()
        prefs.syncPause()

        if (isExcludedYouTube(activeUrl())) {
            hideCooldown()
            return
        }

        if (prefs.isInCooldown()) {
            showCooldown()
        } else {
            hideCooldown()
        }
    }

    private fun showCooldown() {
        if (!isCooldownVisible) {
            exitFullscreen()
            isCooldownVisible = true
            binding.swipeRefreshContainer.isRefreshing = false
            binding.popupSwipeRefresh.isRefreshing = false
            binding.webView.setContentAllowsSwipeToRefresh(false)
            popupWebView?.setContentAllowsSwipeToRefresh(false)
            applyCooldownBackdrop()
            val showWatchAd = !prefs.isPremiumActive()
            binding.txtWatchAd.visibility = if (showWatchAd) View.VISIBLE else View.GONE
            if (showWatchAd) {
                binding.txtWatchAd.setText(
                    if (prefs.isTestMode) R.string.watch_ad_restore_test else R.string.watch_ad_restore,
                )
            }
            binding.cooldownOverlay.visibility = View.VISIBLE
            stopWebMediaAndPause()
            if (showWatchAd && prefs.canWatchRewardedAd()) {
                rewardedAdHelper.preload()
            }
        }

        updateCooldownSweep()
        binding.cooldownProgress.removeCallbacks(cooldownFrameUpdater)
        if (isStarted) {
            binding.cooldownProgress.postOnAnimation(cooldownFrameUpdater)
        }
    }

    private fun updateCooldownSweep() {
        val remainingMs = prefs.cooldownRemainingMs()
        val totalMs = (prefs.cooldownDurationSeconds.coerceAtLeast(1) * 1000L).toFloat()
        val progress = ((remainingMs / totalMs) * PROGRESS_MAX).toInt().coerceIn(0, PROGRESS_MAX)
        val formatted = formatDuration(((remainingMs + 999L) / 1000L).toInt())

        binding.cooldownProgress.progress = progress
        if (binding.txtCooldownTime.text != formatted) {
            binding.txtCooldownTime.text = formatted
        }
    }

    private fun hideCooldown() {
        if (!isCooldownVisible) return
        isCooldownVisible = false
        binding.cooldownProgress.removeCallbacks(cooldownFrameUpdater)
        clearWebViewBlur()
        binding.cooldownOverlay.visibility = View.GONE
        binding.webView.setContentAllowsSwipeToRefresh(true)
        popupWebView?.setContentAllowsSwipeToRefresh(true)
        if (isStarted) {
            binding.webView.onResume()
            popupWebView?.onResume()
        }
    }

    private fun applyCooldownBackdrop() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val blur = RenderEffect.createBlurEffect(BLUR_RADIUS, BLUR_RADIUS, Shader.TileMode.CLAMP)
            binding.webContentContainer.setRenderEffect(blur)
            binding.cooldownOverlay.setBackgroundColor(ContextCompat.getColor(this, R.color.cooldown_blur_scrim))
        } else {
            binding.cooldownOverlay.setBackgroundColor(ContextCompat.getColor(this, R.color.cooldown_solid_bg))
        }
    }

    private fun clearWebViewBlur() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            binding.webContentContainer.setRenderEffect(null)
        }
    }

    private fun registerAudioInterruptionListeners() {
        if (!isNoisyAudioReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                noisyAudioReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            isNoisyAudioReceiverRegistered = true
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && audioModeListener == null) {
            val audioManager = getSystemService(AudioManager::class.java) ?: return
            val listener = AudioManager.OnModeChangedListener { mode ->
                if (mode == AudioManager.MODE_RINGTONE ||
                    mode == AudioManager.MODE_IN_CALL ||
                    mode == AudioManager.MODE_IN_COMMUNICATION ||
                    mode == AudioManager.MODE_CALL_SCREENING
                ) {
                    pauseWebMedia()
                }
            }
            audioManager.addOnModeChangedListener(mainExecutor, listener)
            audioModeListener = listener
        }
    }

    private fun unregisterAudioInterruptionListeners() {
        if (isNoisyAudioReceiverRegistered) {
            isNoisyAudioReceiverRegistered = false
            try {
                unregisterReceiver(noisyAudioReceiver)
            } catch (_: IllegalArgumentException) {
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val listener = audioModeListener as? AudioManager.OnModeChangedListener ?: return
            audioModeListener = null
            getSystemService(AudioManager::class.java)?.removeOnModeChangedListener(listener)
        }
    }

    private fun pauseWebMedia() {
        if (isDestroyed) return
        binding.webView.evaluateJavascript(PAUSE_WEB_MEDIA_SCRIPT, null)
        popupWebView?.evaluateJavascript(PAUSE_WEB_MEDIA_SCRIPT, null)
    }

    // Pause HTML5 video/audio before calling webView.onPause() so media stops immediately.
    private fun stopWebMediaAndPause() {
        pauseWebMediaAndSuspend(binding.webView) { isCooldownVisible }
        popupWebView?.let { popup ->
            pauseWebMediaAndSuspend(popup) { isCooldownVisible }
        }
    }

    private fun pauseWebMediaAndSuspend(webView: WebView, shouldPause: () -> Boolean = { true }) {
        webView.evaluateJavascript(PAUSE_WEB_MEDIA_SCRIPT) {
            if (!isDestroyed && shouldPause()) {
                webView.onPause()
            }
        }
    }

    private fun onWatchAdClicked() {
        if (prefs.isPremiumActive() || !binding.txtWatchAd.isEnabled) return
        if (!prefs.canWatchRewardedAd()) {
            Toast.makeText(this, R.string.ad_hourly_limit_reached, Toast.LENGTH_SHORT).show()
            return
        }
        rewardedAdHelper.show(
            activity = this,
            onLoadingChanged = { loading ->
                binding.txtWatchAd.isEnabled = !loading
                val labelRes = when {
                    loading -> R.string.watch_ad_loading
                    prefs.isTestMode -> R.string.watch_ad_restore_test
                    else -> R.string.watch_ad_restore
                }
                binding.txtWatchAd.setText(labelRes)
            },
            onRewardEarned = {
                val isTest = prefs.isTestMode
                prefs.grantAdRewardSeconds()
                hideCooldown()
                Toast.makeText(
                    this,
                    if (isTest) R.string.ad_reward_granted_test else R.string.ad_reward_granted,
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onFailed = {
                Toast.makeText(this, R.string.ad_load_failed, Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun enterFullscreen(view: View?, callback: WebChromeClient.CustomViewCallback?) {
        if (view == null) {
            callback?.onCustomViewHidden()
            return
        }
        if (customView != null) {
            exitFullscreen()
        }

        customView = view
        customViewCallback = callback
        previousOrientation = requestedOrientation
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        binding.fullscreenContainer.addView(
            view,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        binding.fullscreenContainer.visibility = View.VISIBLE
        binding.fullscreenContainer.keepScreenOn = true

        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun exitFullscreen() {
        if (customView == null) return

        binding.fullscreenContainer.removeAllViews()
        binding.fullscreenContainer.visibility = View.GONE
        binding.fullscreenContainer.keepScreenOn = false

        val callback = customViewCallback
        customView = null
        customViewCallback = null
        requestedOrientation = previousOrientation
        callback?.onCustomViewHidden()

        WindowInsetsControllerCompat(window, window.decorView)
            .show(WindowInsetsCompat.Type.systemBars())
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun handleShowFileChooser(
        callback: ValueCallback<Array<Uri>>?,
        params: WebChromeClient.FileChooserParams?,
    ): Boolean {
        // Complete any unfinished request so WebView doesn't ignore future file pickers.
        filePathCallback?.onReceiveValue(null)
        filePathCallback = callback

        val intent = buildFileChooserIntent(params)
        return try {
            fileChooserLauncher.launch(intent)
            true
        } catch (_: ActivityNotFoundException) {
            filePathCallback?.onReceiveValue(null)
            filePathCallback = null
            Toast.makeText(this, R.string.no_file_picker, Toast.LENGTH_SHORT).show()
            false
        }
    }

    private fun buildFileChooserIntent(params: WebChromeClient.FileChooserParams?): Intent {
        if (params == null) {
            return Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
        }

        val intent = params.createIntent()
        if (params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }

        val mimeTypes = params.acceptTypes
            .orEmpty()
            .asSequence()
            .flatMap { it.split(',').asSequence() }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { entry ->
                if (entry.startsWith(".")) {
                    MimeTypeMap.getSingleton()
                        .getMimeTypeFromExtension(entry.removePrefix(".").lowercase())
                } else {
                    entry.takeIf { it.contains('/') }
                }
            }
            .distinct()
            .toList()

        when {
            mimeTypes.isEmpty() || mimeTypes.contains("*/*") -> intent.type = "*/*"
            mimeTypes.size == 1 -> intent.type = mimeTypes[0]
            else -> {
                intent.type = "*/*"
                intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes.toTypedArray())
            }
        }

        return intent
    }

    private fun extractFileChooserUris(resultCode: Int, data: Intent?): Array<Uri>? {
        if (resultCode != RESULT_OK || data == null) return null
        val clipData = data.clipData
        if (clipData != null && clipData.itemCount > 0) {
            return Array(clipData.itemCount) { index -> clipData.getItemAt(index).uri }
        }
        return WebChromeClient.FileChooserParams.parseResult(resultCode, data)
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (customView != null) {
                    exitFullscreen()
                    return
                }
                if (isCooldownVisible) {
                    finish()
                    return
                }
                if (popupWebView != null) {
                    val popup = popupWebView
                    if (popup != null && popup.canGoBack()) {
                        popup.goBack()
                    } else {
                        closePopupWindow()
                    }
                    return
                }
                if (binding.webView.canGoBack()) {
                    binding.webView.goBack()
                } else {
                    finish()
                }
            }
        })
    }

    private fun syncContentBlocker(webView: WebView = binding.webView) {
        val blockerScript = ShieldFilterLoader.buildContentBlockerScript(
            context = this,
            enabled = prefs.isFilterEnabled(FILTER_YT_CONTENT_BLOCKER),
            store = contentBlockerStore,
        )
        if (blockerScript.isNotBlank()) {
            webView.evaluateJavascript(blockerScript, null)
        }
    }

    @Suppress("unused")
    private inner class TimerChannelBridge {
        @JavascriptInterface
        fun onChannelChanged(
            videoId: String,
            channelId: String,
            handle: String,
            name: String,
            playing: Boolean,
        ) {
            runOnUiThread {
                detectedVideoId = videoId.trim()
                detectedChannelId = channelId.trim()
                detectedChannelHandle = handle.trim()
                detectedChannelName = name.trim()
                isDetectedVideoPlaying = playing
                if (isStarted) {
                    updateActiveSessionState()
                    syncTimerUi()
                }
            }
        }
    }

    @Suppress("unused")
    private inner class ContentBlockerBridge {
        @JavascriptInterface
        fun onBlockChannel(json: String) {
            try {
                val obj = org.json.JSONObject(json)
                val entry = BlockedChannel(
                    id = obj.optString("id").trim(),
                    display = obj.optString("display").trim(),
                    channelId = obj.optString("channelId").trim(),
                    handle = obj.optString("handle").trim(),
                    name = obj.optString("name").trim(),
                )
                if (entry.id.isNotEmpty() || entry.display.isNotEmpty()) {
                    contentBlockerStore.addChannel(entry)
                    runOnUiThread {
                        if (!isDestroyed) syncContentBlocker()
                    }
                }
            } catch (_: Exception) {
            }
        }

        @JavascriptInterface
        fun onBlockVideo(videoId: String, title: String) {
            contentBlockerStore.addVideo(videoId, title)
            runOnUiThread {
                if (!isDestroyed) syncContentBlocker()
            }
        }
    }

    companion object {
        private const val EXTRA_PLATFORM_ID = "platform_id"
        private const val PLATFORM_YOUTUBE = "youtube"
        private const val FILTER_YT_CONTENT_BLOCKER = "yt_content_blocker"
        private const val BLUR_RADIUS = 45f
        private const val PROGRESS_MAX = 10_000
        private const val DEFAULT_CIRCLE_TARGET_TIMES_1_5 = 96
        private const val PAUSE_WEB_MEDIA_SCRIPT =
            "(function(){function p(r){if(!r||!r.querySelectorAll)return;" +
                "r.querySelectorAll('video,audio').forEach(function(m){try{m.pause();}catch(e){}});" +
                "r.querySelectorAll('*').forEach(function(el){if(el.shadowRoot)p(el.shadowRoot);});}" +
                "p(document);})();"

        fun createIntent(context: Context, platformId: String): Intent {
            return Intent(Intent.ACTION_VIEW, "desocial://app/$platformId".toUri(), context, WebAppActivity::class.java).apply {
                putExtra(EXTRA_PLATFORM_ID, platformId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
            }
        }
    }
}
