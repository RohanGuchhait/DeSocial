package com.opensource.desocial.ui.web

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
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
import com.opensource.desocial.model.ShieldFilters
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
    private var externalUrl: String = ""
    private var isExternalBrowserVisible = false
    private var isMainPageLoading = false
    private var isExternalPageLoading = false
    private var popupWebView: NestedScrollWebView? = null
    private var isCooldownVisible = false
    private var isStarted = false
    private var appliedDarkWeb = true
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var previousOrientation: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private val documentStartScripts = mutableListOf<ScriptHandler>()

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
        setupExternalBrowser()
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
        syncTimerUi()
        if (!isCooldownVisible) {
            if (isExternalBrowserVisible) {
                binding.externalWebView.onResume()
            } else {
                binding.webView.onResume()
            }
            popupWebView?.onResume()
        }

        // Run the timer between onStart and onStop so visible floating / multi-window
        // web apps keep consuming time even when another window has focus.
        handler.removeCallbacks(ticker)
        handler.postDelayed(ticker, 1000L)
    }

    override fun onStop() {
        super.onStop()
        isStarted = false
        handler.removeCallbacks(ticker)
        binding.cooldownProgress.removeCallbacks(cooldownFrameUpdater)
        AppPrefs.clearWebAppSession(sessionToken)
        binding.webView.onPause()
        binding.externalWebView.onPause()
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
        binding.externalSwipeRefresh.removeCanChildScrollUpCallback()
        binding.externalWebView.removeEnableSwipeRefreshCallback()
        binding.externalWebView.stopNestedScroll()
        binding.externalWebView.destroy()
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
                if (view != null) {
                    applyShieldFilters(view, url)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                isMainPageLoading = false
                binding.pageProgress.visibility = View.GONE
                binding.swipeRefreshContainer.isRefreshing = false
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

    private fun setupExternalBrowser() {
        val webView = binding.externalWebView
        configureWebViewSettings(webView)

        binding.btnExternalClose.setOnClickListener { closeExternalBrowser() }
        binding.btnExternalRefresh.setOnClickListener { webView.reload() }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (!isExternalBrowserVisible) return
                binding.externalPageProgress.visibility =
                    if (isExternalPageLoading && newProgress in 1..99) View.VISIBLE else View.GONE
                binding.externalPageProgress.progress = newProgress
                if (newProgress == 100) {
                    isExternalPageLoading = false
                    binding.externalSwipeRefresh.isRefreshing = false
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?,
            ): Boolean {
                return routeNewWindow(resultMsg) { url ->
                    if (isExternalBrowserVisible && isHttpUrl(url)) {
                        webView.loadUrl(url)
                    }
                }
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
                return scheme != "http" && scheme != "https"
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (isExternalBrowserVisible && url != "about:blank") {
                    isExternalPageLoading = true
                }
                onExternalUrlUpdated(url)
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                onExternalUrlUpdated(url)
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                if (isExternalBrowserVisible && url != "about:blank") {
                    webView.visibility = View.VISIBLE
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                isExternalPageLoading = false
                binding.externalPageProgress.visibility = View.GONE
                binding.externalSwipeRefresh.isRefreshing = false
                if (!isExternalBrowserVisible && url == "about:blank") {
                    webView.clearHistory()
                    webView.onPause()
                    return
                }
                onExternalUrlUpdated(url)
                if (isExternalBrowserVisible && url != "about:blank") {
                    webView.visibility = View.VISIBLE
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    isExternalPageLoading = false
                    binding.externalPageProgress.visibility = View.GONE
                    binding.externalSwipeRefresh.isRefreshing = false
                    if (popupWebView != null) {
                    val popup = popupWebView
                    if (popup != null && popup.canGoBack()) {
                        popup.goBack()
                    } else {
                        closePopupWindow()
                    }
                    return
                }
                if (isExternalBrowserVisible) {
                        webView.visibility = View.VISIBLE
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

        webView.onPause()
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
        val colorRes = if (popupWebView != null || isExternalBrowserVisible) {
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

    // Intercepts target="_blank" / window.open URLs via a temporary transport WebView.
    private fun routeNewWindow(resultMsg: Message?, onUrl: (String) -> Unit): Boolean {
        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
        val router = WebView(this)
        var routed = false
        val dispatch: (String?) -> Unit = { url ->
            if (!routed) {
                routed = true
                if (!url.isNullOrBlank()) {
                    onUrl(url)
                }
                router.destroy()
            }
        }
        router.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                dispatch(request?.url?.toString())
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                dispatch(url)
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?,
            ): Boolean {
                router.destroy()
                return true
            }
        }
        transport.webView = router
        resultMsg.sendToTarget()
        return true
    }

    private fun handleNewTabUrl(url: String) {
        if (!isHttpUrl(url)) return
        if (isSamePlatform(url, platform)) {
            binding.webView.loadUrl(url)
        } else {
            openExternalBrowser(url)
        }
    }

    private fun openExternalBrowser(url: String) {
        isExternalBrowserVisible = true
        externalUrl = url
        binding.txtExternalUrl.text = url
        binding.externalPageProgress.visibility = View.GONE
        binding.externalSwipeRefresh.isRefreshing = false
        // Hide until the new page commits its first frame so the previous page never flashes.
        binding.externalWebView.visibility = View.INVISIBLE
        binding.externalBrowserOverlay.visibility = View.VISIBLE
        syncStatusBarBackground()

        pauseWebMediaAndSuspend(binding.webView) { isExternalBrowserVisible || isCooldownVisible }
        binding.externalWebView.onResume()
        binding.externalWebView.loadUrl(url)

        if (isStarted) {
            updateActiveSessionState()
            syncTimerUi()
        }
    }

    private fun closeExternalBrowser() {
        if (!isExternalBrowserVisible) return
        exitFullscreen()
        isExternalBrowserVisible = false
        isExternalPageLoading = false
        externalUrl = ""
        binding.externalSwipeRefresh.isRefreshing = false
        binding.externalPageProgress.visibility = View.GONE
        binding.externalBrowserOverlay.visibility = View.GONE
        syncStatusBarBackground()
        // Keep resumed long enough for about:blank to unload the previous page; onPageFinished pauses it.
        binding.externalWebView.stopLoading()
        binding.externalWebView.loadUrl("about:blank")

        if (isStarted && !isCooldownVisible) {
            binding.webView.onResume()
        }
        if (isStarted) {
            updateActiveSessionState()
            syncTimerUi()
        }
    }

    private fun setupSwipeRefresh() {
        configureSwipeRefresh(binding.swipeRefreshContainer, binding.webView)
        configureSwipeRefresh(binding.externalSwipeRefresh, binding.externalWebView)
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
            webView.reload()
        }
        container.setCanChildScrollUpCallback {
            isCooldownVisible || webView.canScrollVertically(-1)
        }
        webView.setEnableSwipeRefreshCallback { enable ->
            container.isEnabled = enable
        }
    }

    private fun onUrlUpdated(url: String?) {
        if (!url.isNullOrBlank()) {
            currentUrl = url
            recordOtherHostIfNeeded(url)
        }
        if (isStarted && !isExternalBrowserVisible) {
            updateActiveSessionState()
            syncTimerUi()
        }
    }

    private fun onExternalUrlUpdated(url: String?) {
        if (!isExternalBrowserVisible || url.isNullOrBlank() || url == "about:blank") return
        externalUrl = url
        binding.txtExternalUrl.text = url
        recordOtherHostIfNeeded(url)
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

    private fun activeUrl(): String {
        return if (isExternalBrowserVisible) {
            binding.externalWebView.url?.takeIf { it != "about:blank" } ?: externalUrl
        } else {
            binding.webView.url ?: currentUrl
        }
    }

    private fun isHttpUrl(url: String): Boolean {
        val scheme = url.toUri().scheme?.lowercase()
        return scheme == "http" || scheme == "https"
    }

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

    private fun isExcludedYouTube(url: String): Boolean {
        return prefs.excludeYouTube && isYouTubeUrl(url) && !isShortFormContent(url)
    }

    private fun updateActiveSessionState() {
        val consuming = isStarted && !isExcludedYouTube(activeUrl()) && !prefs.isTimerPaused()
        AppPrefs.setWebAppSession(sessionToken, consuming)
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
        applyWebThemeTo(binding.externalWebView)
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
    }

    private fun applyShieldFilters(webView: WebView, url: String? = webView.url) {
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
        }

        val speedFilterId = ShieldFilters.videoSpeedFilterId(platform.id)
        val speedEnabled = prefs.isFilterEnabled(speedFilterId)
        val speed = prefs.getFilterSpeed(speedFilterId)
        webView.evaluateJavascript(
            ShieldFilterLoader.buildVideoSpeedScript(speedEnabled, speed),
            null,
        )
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
            binding.externalSwipeRefresh.isRefreshing = false
            binding.webView.setContentAllowsSwipeToRefresh(false)
            binding.externalWebView.setContentAllowsSwipeToRefresh(false)
            applyCooldownBackdrop()
            binding.cooldownOverlay.visibility = View.VISIBLE
            stopWebMediaAndPause()
            if (prefs.canWatchRewardedAd()) {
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
        binding.externalWebView.setContentAllowsSwipeToRefresh(true)
        if (isStarted) {
            if (isExternalBrowserVisible) {
                binding.externalWebView.onResume()
            } else {
                binding.webView.onResume()
            }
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

    // Pause HTML5 video/audio before calling webView.onPause() so media stops immediately.
    private fun stopWebMediaAndPause() {
        pauseWebMediaAndSuspend(binding.webView) { isCooldownVisible }
        if (isExternalBrowserVisible) {
            pauseWebMediaAndSuspend(binding.externalWebView) { isCooldownVisible }
        }
    }

    private fun pauseWebMediaAndSuspend(webView: WebView, shouldPause: () -> Boolean = { true }) {
        val script = """
            (function() {
                function pauseIn(root) {
                    if (!root || !root.querySelectorAll) return;
                    root.querySelectorAll('video, audio').forEach(function(m) {
                        try { m.pause(); } catch (e) {}
                    });
                    root.querySelectorAll('*').forEach(function(el) {
                        if (el.shadowRoot) pauseIn(el.shadowRoot);
                    });
                }
                pauseIn(document);
            })();
        """.trimIndent()
        webView.evaluateJavascript(script) {
            if (shouldPause()) {
                webView.onPause()
            }
        }
    }

    private fun onWatchAdClicked() {
        if (!binding.txtWatchAd.isEnabled) return
        if (!prefs.canWatchRewardedAd()) {
            Toast.makeText(this, R.string.ad_hourly_limit_reached, Toast.LENGTH_SHORT).show()
            return
        }
        rewardedAdHelper.show(
            activity = this,
            onLoadingChanged = { loading ->
                binding.txtWatchAd.isEnabled = !loading
                binding.txtWatchAd.setText(if (loading) R.string.watch_ad_loading else R.string.watch_ad_restore)
            },
            onRewardEarned = {
                prefs.grantAdRewardSeconds()
                hideCooldown()
                Toast.makeText(this, R.string.ad_reward_granted, Toast.LENGTH_SHORT).show()
            },
            onFailed = {
                Toast.makeText(this, R.string.ad_load_failed, Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun canExternalWebViewGoBack(): Boolean {
        val list = binding.externalWebView.copyBackForwardList()
        val prevIndex = list.currentIndex - 1
        if (prevIndex < 0) return false
        val prevUrl = list.getItemAtIndex(prevIndex)?.url ?: return false
        if (prevUrl == "about:blank") return false
        val uri = prevUrl.toUri()
        val host = uri.host?.lowercase() ?: return true
        val path = uri.path?.lowercase() ?: ""
        val isOutboundRedirect =
            ((host == "youtube.com" || host.endsWith(".youtube.com")) && path == "/redirect") ||
                host == "l.instagram.com" ||
                host == "lm.instagram.com" ||
                host == "t.co" ||
                host == "out.reddit.com"
        return !isOutboundRedirect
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
                if (isExternalBrowserVisible) {
                    if (canExternalWebViewGoBack()) {
                        binding.externalWebView.goBack()
                    } else {
                        closeExternalBrowser()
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

        fun createIntent(context: Context, platformId: String, separateWindow: Boolean): Intent {
            return Intent(Intent.ACTION_VIEW, "desocial://app/$platformId".toUri(), context, WebAppActivity::class.java).apply {
                putExtra(EXTRA_PLATFORM_ID, platformId)
                if (separateWindow) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                }
            }
        }
    }
}
