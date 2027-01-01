package com.namwon.safetycheck.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.namwon.safetycheck.data.SafetyNewsItem
import java.net.HttpURLConnection
import java.net.URL

/**
 * v1.2.14: 안전뉴스 공식 유튜브 영상 전용 플레이어 Activity — 순수 Android View 기반(Compose Dialog 없음).
 *
 *  - v1.2.13까지는 Jetpack Compose `Dialog`(별도 서브윈도우) 안에 `WebView`를 올려 재생했는데,
 *    Android 실기기에서 Dialog 서브윈도우 안 WebView 하드웨어 가속 `<video>` 서피스가
 *    **음성만 정상 출력되고 영상 프레임이 검은색으로 가려지는(Surface / Z-order 충돌)** 현상이 확인됨
 *    (호잇님 제보: "음성은 나오는데 영상이 안 나와" · 16:9 영역 완전히 까맣게 표시).
 *  - 그래서 Compose Dialog를 완전히 제거하고, `android:hardwareAccelerated="true"` 인 일반 Activity 창에
 *    WebView를 직접 올린다. 표준 `FrameLayout` + `WebView` + 상단 제목/경고 + 하단 버튼 구성.
 *  - 로드 URL·Referer·AndroidPlayer 브리지·폴백 카드·16초 워치독은 v1.2.13과 동일하게 유지.
 *  - `onShowCustomView` / `onHideCustomView` 로 WebView 전체화면 콜백도 지원.
 *  - onPause → webView.onPause() + pauseTimers() (닫힐 때·백그라운드에서 소리 누수 방지),
 *    onResume → onResume() + resumeTimers(), onDestroy → about:blank · removeAllViews · destroy.
 *
 *  v1.2.15: 상단 제목이 상태바 영역으로 올라가 잘리던 문제(호잇님 제보: "맨위상단이 가려졋") 수정
 *    - Android 15+ edge-to-edge 강제에 대응해 루트 컨테이너에 systemBars + displayCutout 인셋을 패딩으로 적용
 *      (ViewCompat.setOnApplyWindowInsetsListener 단일 적용 — fitsSystemWindows 이중 패딩 없음)
 *    - 세로로 긴 화면에서는 콘텐츠가 상단에 붙지 않고 세로 중앙에 오도록 배치(상·하 최소 20dp 여유, 작은 화면/가로 모드는 ScrollView)
 *    - WebView 전체화면(onShowCustomView) 동안에는 인셋 패딩 없이 화면 가득(시스템 바 숨김), 복귀(onHideCustomView) 시 원래 인셋 패딩 복원
 */
class YoutubePlayerActivity : Activity() {

    private var webView: WebView? = null
    private var contentRoot: View? = null
    private var rootContainer: FrameLayout? = null
    private var insetLeft: Int = 0
    private var insetTop: Int = 0
    private var insetRight: Int = 0
    private var insetBottom: Int = 0
    private var fullscreenActive: Boolean = false
    private var videoBox: FrameLayout? = null
    private var loadingOverlay: View? = null
    private var fallbackOverlay: View? = null
    private var fallbackTitleView: TextView? = null
    private var fallbackThumbView: ImageView? = null
    private var fullscreenContainer: FrameLayout? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    private var videoId: String = ""
    private var watchUrl: String = ""
    private var loading: Boolean = true
    private var fallbackShown: Boolean = false
    private var destroyed: Boolean = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private val watchdog = Runnable {
        if (!destroyed && loading && !fallbackShown) showFallback("timeout")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 1) 하드웨어 가속 명시 (매니페스트 hardwareAccelerated="true" 와 이중 안전장치)
        window.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        // 2) 어두운 배경에 맞춰 상태바·내비게이션 바 색상/아이콘 조정 (밝은 아이콘)
        window.statusBarColor = BG_COLOR
        window.navigationBarColor = BG_COLOR
        @Suppress("DEPRECATION")
        run {
            val flags = window.decorView.systemUiVisibility
            window.decorView.systemUiVisibility = flags and
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv() and
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
        }

        val title = intent.getStringExtra(EXTRA_TITLE)?.trim().orEmpty()
        videoId = intent.getStringExtra(EXTRA_VIDEO_ID)?.trim().orEmpty()
        watchUrl = intent.getStringExtra(EXTRA_URL)?.trim().orEmpty()
        if (watchUrl.isBlank() && videoId.isNotBlank()) watchUrl = "https://www.youtube.com/watch?v=$videoId"

        buildContentView(title)

        if (videoId.isBlank()) {
            // 잘못된 영상 ID → 바로 폴백 카드
            showFallback("invalid")
        } else {
            val wv = createWebView()
            webView = wv
            videoBox?.addView(
                wv, 0,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
            )
            wv.loadUrl(
                "$PLAYER_PAGE?id=$videoId&from=android",
                mapOf("Referer" to REFERER),
            )
            // 네이티브 2차 안전 타임아웃: 16초 안에 플레이어 준비 신호가 없으면 폴백 (페이지 자체 타임아웃 10초)
            mainHandler.postDelayed(watchdog, 16_000L)
        }
    }

    // ------------------------------------------------------------------ layout

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun rounded(color: Int, radiusDp: Int, strokeDp: Int = 0, strokeColor: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
        }

    private fun buildContentView(title: String) {
        val root = FrameLayout(this).apply { setBackgroundColor(BG_COLOR) }
        rootContainer = root

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(BG_COLOR)
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        // v1.2.15: 세로로 긴 화면에서는 세로 중앙 배치(gravity=CENTER_VERTICAL + ScrollView fillViewport),
        //  작은 화면·가로 모드에서는 내용이 뷰포트보다 길어져 그대로 스크롤됩니다. 상·하 최소 20dp 여유.
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(20), dp(12), dp(20))
            setBackgroundColor(BG_COLOR)
        }

        // 제목
        val titleView = TextView(this).apply {
            text = title.ifBlank { "안전뉴스 영상" }
            setTextColor(Color.WHITE)
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        }
        column.addView(titleView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // 경고 문구
        val warningView = TextView(this).apply {
            text = "※ 출발 전·정차 중에만 시청해 주세요"
            setTextColor(Color.parseColor("#FFB4AB"))
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
        }
        column.addView(warningView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })

        // 16:9 영상 영역 (검은 배경 · 둥근 모서리)
        val box = AspectFrameLayout(this, 16f / 9f).apply {
            setBackgroundColor(Color.BLACK)
            background = rounded(Color.BLACK, 10)
            clipToOutline = true
        }
        videoBox = box

        // 로딩 오버레이
        val loadingView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true // 로딩 중 WebView 터치 차단
        }
        val progress = ProgressBar(this).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(Color.WHITE)
        }
        loadingView.addView(progress, LinearLayout.LayoutParams(dp(34), dp(34)))
        val loadingText = TextView(this).apply {
            text = "영상 불러오는 중…"
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        loadingView.addView(loadingText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        box.addView(loadingView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        loadingOverlay = loadingView

        // 폴백 오버레이 (썸네일 + 안내 + [▶ 유튜브 앱에서 바로 재생])
        val fallbackView = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#8C0B1220"))
            visibility = View.GONE
        }
        val thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setAlpha(0.45f)
            setBackgroundColor(Color.TRANSPARENT)
        }
        fallbackView.addView(thumb, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        fallbackThumbView = thumb

        val fbInner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val fbTitle = TextView(this).apply {
            text = "방송사 정책으로 앱 내 재생이 제한된 영상입니다"
            setTextColor(Color.WHITE)
            textSize = 13.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        fbInner.addView(fbTitle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        fallbackTitleView = fbTitle

        val fbHint = TextView(this).apply {
            text = "아래 버튼을 누르면 유튜브 앱에서 바로 재생됩니다."
            setTextColor(Color.parseColor("#FFD7D2"))
            textSize = 12f
            gravity = Gravity.CENTER
        }
        fbInner.addView(fbHint, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })

        val fbButton = Button(this).apply {
            text = "▶ 유튜브 앱에서 바로 재생"
            isAllCaps = false
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = rounded(Color.parseColor("#2563EB"), 10)
            stateListAnimator = null
            setPadding(dp(12), dp(10), dp(12), dp(10))
            minHeight = 0
            minimumHeight = 0
            setOnClickListener {
                openExternal(watchUrl)
                finish()
            }
        }
        fbInner.addView(fbButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })

        val fbInnerParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER
        }
        fallbackView.addView(fbInner, fbInnerParams)
        box.addView(fallbackView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        fallbackOverlay = fallbackView

        column.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        // [유튜브 앱·브라우저에서 열기]
        val openButton = Button(this).apply {
            text = "유튜브 앱·브라우저에서 열기"
            isAllCaps = false
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = rounded(Color.parseColor("#1E3A8A"), 10)
            stateListAnimator = null
            setOnClickListener {
                openExternal(watchUrl)
                finish()
            }
        }
        column.addView(openButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(8) })

        // [닫기]
        val closeButton = Button(this).apply {
            text = "닫기"
            isAllCaps = false
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = rounded(Color.parseColor("#0B1220"), 10, 1, Color.parseColor("#8FA3BF"))
            stateListAnimator = null
            setOnClickListener { finish() }
        }
        column.addView(closeButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(6) })

        scroll.addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        contentRoot = scroll
        root.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // WebView 전체화면(onShowCustomView) 전용 컨테이너
        fullscreenContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }
        root.addView(fullscreenContainer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        setContentView(root)

        // v1.2.15: Android 15(API 35) edge-to-edge 강제 대응 — 시스템 바·디스플레이 컷아웃 인셋을 루트 컨테이너 패딩으로 적용
        //  (fitsSystemWindows 는 사용하지 않고 이 리스너 하나로만 처리해 이중 패딩을 막습니다)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, windowInsets ->
            val bars = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            if (!fullscreenActive) {
                insetLeft = bars.left
                insetTop = bars.top
                insetRight = bars.right
                insetBottom = bars.bottom
                v.setPadding(insetLeft, insetTop, insetRight, insetBottom)
            } else {
                // 전체화면 중에는 인셋 패딩 없이 화면 가득 (숨긴 시스템 바 인셋 변화로 저장값이 0이 되지 않게 무시)
                v.setPadding(0, 0, 0, 0)
            }
            windowInsets
        }
    }

    /** v1.2.15: 전체화면 진입/복귀 시 시스템 바 숨김/표시 + 루트 인셋 패딩 전환 */
    private fun setFullscreenLayout(active: Boolean) {
        fullscreenActive = active
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (active) {
            rootContainer?.setPadding(0, 0, 0, 0)
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            rootContainer?.setPadding(insetLeft, insetTop, insetRight, insetBottom)
            rootContainer?.let { ViewCompat.requestApplyInsets(it) }
        }
    }

    // ------------------------------------------------------------------ WebView

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun createWebView(): WebView {
        val wv = WebView(this)
        wv.setBackgroundColor(Color.BLACK)
        // 하드웨어 레이어로 비디오 서피스 합성 보장
        wv.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setSupportMultipleWindows(false)
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

        wv.addJavascriptInterface(
            NewsPlayerBridge { state, detail -> mainHandler.post { onBridgeState(state, detail) } },
            "AndroidPlayer",
        )

        wv.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) {
                    callback?.onCustomViewHidden()
                    return
                }
                val fc = fullscreenContainer ?: return
                if (fullscreenCallback != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                fullscreenCallback = callback
                (view.parent as? ViewGroup)?.removeView(view)
                fc.removeAllViews()
                fc.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                fc.visibility = View.VISIBLE
                contentRoot?.visibility = View.GONE
                // v1.2.15: 전체화면 중에는 인셋 패딩 없이 화면 가득
                setFullscreenLayout(true)
            }

            override fun onHideCustomView() {
                val fc = fullscreenContainer ?: return
                fc.removeAllViews()
                fc.visibility = View.GONE
                contentRoot?.visibility = View.VISIBLE
                // v1.2.15: 전체화면 복귀 시 원래 인셋 패딩 복원
                setFullscreenLayout(false)
                fullscreenCallback?.onCustomViewHidden()
                fullscreenCallback = null
            }
        }

        wv.webViewClient = object : WebViewClient() {
            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) mainHandler.post { showFallback("network") }
            }

            override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
                if (request?.isForMainFrame == true && (errorResponse?.statusCode ?: 200) >= 400) {
                    mainHandler.post { showFallback("http") }
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("about:blank")) return true
                val host = request?.url?.host ?: ""
                if (host.contains("youtube.com") || host.contains("youtu.be")) {
                    openExternal(url)
                    return true
                }
                return false
            }
        }
        return wv
    }

    private fun onBridgeState(state: String, detail: String) {
        when (state) {
            "ready", "playing" -> setLoading(false)
            "fallback" -> showFallback(detail.ifBlank { "fallback" })
        }
    }

    private fun setLoading(value: Boolean) {
        loading = value
        if (!value) {
            mainHandler.removeCallbacks(watchdog)
            loadingOverlay?.visibility = View.GONE
        }
    }

    /** 까만 화면 대신 썸네일(hqdefault.jpg) + 안내 + [▶ 유튜브 앱에서 바로 재생] 폴백 카드 */
    private fun showFallback(reason: String) {
        if (destroyed || fallbackShown) return
        fallbackShown = true
        setLoading(false)
        val isNetwork = reason == "network" || reason == "http"
        fallbackTitleView?.text =
            if (isNetwork) "네트워크 오류로 앱 내 재생이 어렵습니다" else "방송사 정책으로 앱 내 재생이 제한된 영상입니다"
        // 영상 서피스(까만 화면·숨은 소리)가 뒤에서 계속 살아 있지 않도록 WebView를 숨김
        webView?.visibility = View.INVISIBLE
        runCatching { webView?.onPause() }
        fallbackOverlay?.visibility = View.VISIBLE
        loadThumbnail()
    }

    private fun loadThumbnail() {
        val vid = videoId
        if (vid.isBlank()) return
        Thread {
            val bmp = runCatching {
                val conn = (URL("https://i.ytimg.com/vi/$vid/hqdefault.jpg").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                conn.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
            if (bmp != null && !destroyed) {
                runOnUiThread { if (!destroyed) fallbackThumbView?.setImageBitmap(bmp) }
            }
        }.start()
    }

    private fun openExternal(url: String) {
        if (url.isBlank()) return
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    // ------------------------------------------------------------------ lifecycle

    override fun onResume() {
        super.onResume()
        runCatching { webView?.resumeTimers() }
        if (webView?.visibility == View.VISIBLE) webView?.onResume()
    }

    override fun onPause() {
        runCatching {
            webView?.onPause()
            webView?.pauseTimers()
        }
        super.onPause()
    }

    override fun onDestroy() {
        destroyed = true
        mainHandler.removeCallbacksAndMessages(null)
        val wv = webView
        webView = null
        if (wv != null) {
            runCatching {
                wv.stopLoading()
                wv.onPause()
                wv.removeJavascriptInterface("AndroidPlayer")
                wv.loadUrl("about:blank")
                // onPause에서 pauseTimers()로 멈춘 전역 타이머 복원 후 정리
                wv.resumeTimers()
                wv.removeAllViews()
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.destroy()
            }
        }
        super.onDestroy()
    }

    // ------------------------------------------------------------------ helpers

    /** 16:9 등 가로세로 비율 고정 FrameLayout (순수 View 레이아웃) */
    private class AspectFrameLayout(context: Context, private val ratio: Float) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = if (w > 0) (w / ratio).toInt() else MeasureSpec.getSize(heightMeasureSpec)
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        }
    }

    /** WebView → Activity 상태 브리지 (player.html 의 window.AndroidPlayer.onState) */
    private class NewsPlayerBridge(private val handler: (String, String) -> Unit) {
        @JavascriptInterface
        fun onState(state: String?, detail: String?) {
            handler(state ?: "", detail ?: "")
        }
    }

    companion object {
        private const val EXTRA_VIDEO_ID = "videoId"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_URL = "watchUrl"
        private const val PLAYER_PAGE = "https://honam-safety-on.web.app/app/player.html"
        private const val REFERER = "https://honam-safety-on.web.app/"
        private val BG_COLOR = Color.parseColor("#0B1220")

        /** 안전뉴스 항목에서 유튜브 videoId 추출 (videoId 우선, 없으면 youtubeUrl 의 v= 파라미터) */
        fun videoIdOf(item: SafetyNewsItem): String = item.videoId.ifBlank {
            Regex("v=([A-Za-z0-9_-]{11})").find(item.youtubeUrl)?.groupValues?.getOrNull(1) ?: ""
        }

        /** 안전뉴스 항목으로 플레이어 Activity 열기 */
        fun start(context: Context, item: SafetyNewsItem) {
            val vid = videoIdOf(item)
            val watch = item.youtubeUrl.ifBlank { if (vid.isNotBlank()) "https://www.youtube.com/watch?v=$vid" else "" }
            start(context, vid, item.title, watch)
        }

        /** 플레이어 Activity 열기 — Compose Dialog 대신 일반 Activity(하드웨어 가속)로 재생 */
        fun start(context: Context, videoId: String, title: String, youtubeUrl: String) {
            val intent = Intent(context, YoutubePlayerActivity::class.java).apply {
                putExtra(EXTRA_VIDEO_ID, videoId)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_URL, youtubeUrl)
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}
