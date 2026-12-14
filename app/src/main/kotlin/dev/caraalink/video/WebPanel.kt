package dev.caraalink.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.Log
import android.util.TypedValue
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.caraalink.BuildConfig
import dev.caraalink.R
import dev.caraalink.settings.AppSettings

/**
 * A web page (YouTube, YouTube Music, Spotify, Google) in the split panel, driven from the car's
 * touchscreen: a bar with back / reload / close, the page, and [CarKeyboard] when a field is focused.
 *
 * Adapted from AA-Bridge-Plus (github.com/IsmanCode/AA-Bridge-Plus,
 * `mirror/RightPanelPresentation.kt`, GPL-3.0). Unlike there, the panel already lives on the car's
 * virtual display and gets the car's touches, so no second display is needed.
 *
 * Google refuses to sign in inside a WebView, so these pages run signed out.
 *
 * On a YouTube video page, YouTube's own full screen button opens cinema mode instead: the panel
 * covers the whole car screen ([onCinema]) and the same video, at the same second, reloads as desktop
 * YouTube -- the big video with the Mix or playlist card beside it, as on a computer. Leaving goes
 * back to the mobile page. ⛶ there shows the video alone, and the full screen button steps back one
 * level each time.
 */
@SuppressLint("ViewConstructor", "SetJavaScriptEnabled")
class WebPanel(
    context: Context,
    url: String,
    private val onClose: () -> Unit,
    /** A video went full screen ([view]) or left it (null); [exit] leaves it from our ✕. */
    private val onFullscreen: (view: View?, exit: () -> Unit) -> Unit,
    /** Cinema mode wants the whole car screen (true) or gives it back (false). */
    private val onCinema: (Boolean) -> Unit = {},
) : LinearLayout(context) {

    private val web = WebView(context)
    private var cinema = false
    /** Between asking the page for the playing second and reloading it in or out of cinema mode. */
    private var switching = false
    /** The page was reloaded in or out of cinema mode; YouTube starts such a load muted. */
    private var unmuteOnLoad = false
    /** Within cinema mode: the video alone over the whole screen, the list and our bar hidden. */
    private var videoOnly = false
    private val bar by lazy { bar() }
    private val videoOnlyButton = barButton("⛶", R.string.panel_web_video_only) { setVideoOnly(true) }
    private val closeButton = barButton("✕", R.string.panel_web_close) {
        if (cinema) {
            setCinema(false)
        } else {
            AppSettings.setLastWebUrl(context, null)
            onClose()
        }
    }
    /** Floats over the video when it is shown alone; a tap brings the list back. */
    private val leaveVideoOnly = TextView(context).apply {
        text = "✕"
        textSize = 24f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        contentDescription = context.getString(R.string.panel_web_exit_video_only)
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.argb(170, 0, 0, 0)); cornerRadius = dp(28).toFloat()
        }
        isClickable = true
        visibility = View.GONE
        setOnClickListener { setVideoOnly(false) }
    }
    private val keyboard = CarKeyboard(
        context,
        onText = { text -> web.evaluateJavascript("window.injectText && window.injectText(${jsString(text)})", null) },
        onEnter = { web.evaluateJavascript("window.submitInput && window.submitInput()", null); hideKeyboard() },
        onClose = { hideKeyboard() },
    )

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.parseColor("#0A0E12"))
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, dp(52)))
        addView(FrameLayout(context).apply {
            addView(web, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            addView(leaveVideoOnly, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.TOP or Gravity.END).apply {
                setMargins(dp(16), dp(16), dp(16), dp(16))
            })
        }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        keyboard.visibility = View.GONE
        addView(keyboard, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            // The mobile sites serve WebView a reduced page; a plain Chrome on Android gets the full one.
            // Netflix plays only on its desktop site, so it is told it runs on a computer.
            userAgentString = if (wantsDesktop(url)) DESKTOP_UA else MOBILE_UA
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }
        // Lets chrome://inspect reach the page, to check the cinema selectors against YouTube's markup.
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
        web.addJavascriptInterface(KeyboardBridge(), "AndroidKeyboard")
        web.addJavascriptInterface(CinemaBridge(), "AndroidCinema")
        web.webViewClient = object : WebViewClient() {
            // Desktop YouTube asks for the device width, which on a car screen is too narrow for its two
            // columns; set it as early as the new page shows and again once it has loaded.
            override fun onPageCommitVisible(view: WebView, url: String) {
                if (cinema || wantsDesktop(url)) view.evaluateJavascript(DESKTOP_WIDTH, null)
            }

            override fun onPageFinished(view: WebView, url: String) {
                // The panel reopens on the mobile page after Android Auto restarts, not in cinema mode.
                AppSettings.setLastWebUrl(context, if (cinema) mobileUrl(url, 0) else url)
                view.evaluateJavascript(INPUT_HELPERS, null)
                if (cinema || wantsDesktop(url)) view.evaluateJavascript(DESKTOP_WIDTH, null)
                if (unmuteOnLoad) {
                    unmuteOnLoad = false
                    view.evaluateJavascript(UNMUTE, null)
                }
                if (isYouTube(url)) {
                    view.evaluateJavascript(CINEMA_HELPERS, null)
                    view.evaluateJavascript(SKIP_ADS, null)
                    applyCinema()
                }
            }

            // The page's renderer died -- killed for memory, mostly. Unhandled, Android takes the whole app
            // down with it, and the car link too (seen once in a driver's log). This page is dead either
            // way: close it, give the car screen back, and let the driver open it again.
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                Log.w(TAG, "page renderer gone (crashed=${detail.didCrash()}), closing the page")
                post {
                    if (cinema) {
                        cinema = false
                        onCinema(false)
                    }
                    onClose()
                }
                return true
            }

            // YouTube moves between pages without loading a new one; leaving the video ends cinema mode.
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                if (cinema && !isYouTubeWatch(url)) setCinema(false)
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) =
                onFullscreen(view) { callback.onCustomViewHidden() }

            override fun onHideCustomView() = onFullscreen(null) {}

            // No voice search or camera from a page on the car screen. Netflix alone may use the phone's
            // Widevine DRM, without which its videos do not play.
            override fun onPermissionRequest(request: PermissionRequest) {
                val drm = PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                if (isNetflix(request.origin?.toString()) && request.resources.contains(drm)) {
                    Log.i(TAG, "protected media allowed for ${request.origin}")
                    request.grant(arrayOf(drm))
                } else {
                    request.deny()
                }
            }
        }
        web.loadUrl(url)
    }

    /** Back in the page's history; false when there is nowhere to go back to. */
    fun goBack(): Boolean = web.canGoBack().also { if (it) web.goBack() }

    override fun onDetachedFromWindow() {
        // Give the car screen back before the page goes, or the panel would stay over Android Auto.
        if (cinema) {
            cinema = false
            onCinema(false)
        }
        super.onDetachedFromWindow()
        CookieManager.getInstance().flush()
        web.stopLoading()
        web.destroy()
    }

    /** Into or out of cinema mode: the same video, from the second it is at, on desktop or mobile YouTube. */
    private fun setCinema(on: Boolean) {
        if (cinema == on || switching) return
        switching = true
        web.evaluateJavascript(CURRENT_SECOND) { value ->
            switching = false
            val url = web.url ?: return@evaluateJavascript
            val second = value?.trim('"')?.toIntOrNull() ?: 0
            cinema = on
            videoOnly = false
            applyCinema()
            onCinema(on)
            web.settings.userAgentString = if (on) DESKTOP_UA else MOBILE_UA
            unmuteOnLoad = true
            web.loadUrl(if (on) desktopWatchUrl(url, second) else mobileUrl(url, second))
        }
    }

    private fun setVideoOnly(on: Boolean) {
        if (!cinema || videoOnly == on) return
        videoOnly = on
        applyCinema()
    }

    /** Shows the bar and buttons for the current mode and tells the page, whose CSS does the layout. */
    private fun applyCinema() {
        bar.visibility = if (videoOnly) View.GONE else View.VISIBLE
        leaveVideoOnly.visibility = if (videoOnly) View.VISIBLE else View.GONE
        videoOnlyButton.visibility = if (cinema) View.VISIBLE else View.GONE
        closeButton.contentDescription =
            context.getString(if (cinema) R.string.panel_web_exit_cinema else R.string.panel_web_close)
        web.evaluateJavascript(
            "(function(c){c.toggle('aab-cinema',$cinema);c.toggle('aab-video',$videoOnly);" +
                "window.dispatchEvent(new Event('resize'));})(document.documentElement.classList)",
            null,
        )
    }

    private fun hideKeyboard() {
        keyboard.visibility = View.GONE
    }

    /** Called from the page's JS thread when a text field gains focus. */
    private inner class KeyboardBridge {
        @JavascriptInterface
        fun showKeyboard(value: String) = post {
            keyboard.begin(value)
            keyboard.visibility = View.VISIBLE
        }
    }

    /** YouTube's full screen button on a video page: one step further in, or back out of video-only. */
    private inner class CinemaBridge {
        @JavascriptInterface
        fun fullscreenButton(caller: String) = post {
            Log.i(TAG, "full screen asked (cinema=$cinema videoOnly=$videoOnly) by ${caller.take(300)}")
            when {
                videoOnly -> setVideoOnly(false)
                cinema -> setCinema(false)
                else -> setCinema(true)
            }
        }

        /** YouTube showed its own Skip button on an ad; press it the way a finger would. */
        @JavascriptInterface
        fun tapSkip(x: Float, y: Float, pageWidth: Float) = post {
            if (!web.isShown || keyboard.visibility == View.VISIBLE) return@post
            val (tx, ty) = skipTapPoint(x, y, pageWidth, web.width) ?: return@post
            Log.i(TAG, "skipped an ad")
            tap(tx, ty)
        }
    }

    /**
     * A tap on the page as from the touchscreen: YouTube ignores a click made in JavaScript, and
     * WebView ignores touches that do not come from a touchscreen (see [CarDisplay]).
     */
    private fun tap(x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, at: Long) = MotionEvent.obtain(down, at, action, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
            web.dispatchTouchEvent(this)
            recycle()
        }
        send(MotionEvent.ACTION_DOWN, down)
        postDelayed({ send(MotionEvent.ACTION_UP, SystemClock.uptimeMillis()) }, TAP_MS)
    }

    private fun bar() = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.parseColor("#121A20"))
        addView(barButton("←", R.string.panel_web_back) { if (!goBack()) onClose() })
        addView(barButton("⟳", R.string.panel_web_reload) { web.reload() })
        addView(View(context), LayoutParams(0, 0, 1f))
        videoOnlyButton.visibility = View.GONE
        addView(videoOnlyButton)
        addView(closeButton)
    }

    private fun barButton(label: String, description: Int, onTap: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 22f
        setTextColor(Color.parseColor("#E8F1F2"))
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        contentDescription = context.getString(description)
        isClickable = true
        setOnClickListener { onTap() }
        layoutParams = LayoutParams(dp(64), LayoutParams.MATCH_PARENT)
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()

    /** A site on the panel's home; [iconPackage] is the app whose installed icon stands in for the label. */
    data class Site(val label: Int, val url: String, val iconPackage: String, val glyph: Int)

    companion object {
        /** The sites on the panel's home, label to address. */
        val SITES = listOf(
            Site(R.string.panel_site_youtube, "https://m.youtube.com", "com.google.android.youtube", R.drawable.ic_site_video),
            // Experimental: Netflix's desktop site with the phone's DRM; it may still refuse a WebView.
            Site(R.string.panel_site_netflix, "https://www.netflix.com", "com.netflix.mediaclient", R.drawable.ic_site_video),
            Site(R.string.panel_site_google, "https://www.google.com", "com.google.android.googlequicksearchbox", R.drawable.ic_site_search),
        )

        private const val TAG = "WebPanel"

        /** What the panel's pages are told they run in: Chrome on an Android phone. */
        private const val MOBILE_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        /** Chrome on a computer, so YouTube serves its desktop page in cinema mode. */
        private const val DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        /** The playing video's whole second, or 0. */
        private const val CURRENT_SECOND = "(function(){var v=document.querySelector('video');return v?Math.floor(v.currentTime):0;})()"

        /**
         * Lays desktop YouTube out 1280 px wide whatever the car screen is, so its video and list sit
         * side by side (below about 1000 px it puts the list under the video); the page is scaled to fit.
         */
        private const val DESKTOP_WIDTH = "(function(){var m=document.querySelector('meta[name=viewport]');" +
            "if(!m){m=document.createElement('meta');m.name='viewport';(document.head||document.documentElement).appendChild(m);}" +
            "if(m.content!=='width=1280')m.content='width=1280';})()"

        /**
         * The same video reloaded without a tap plays muted, as browsers require of autoplay; the
         * driver already chose sound. Waits for the player (desktop and mobile both expose
         * `#movie_player.unMute`), for up to 15 s.
         */
        private const val UNMUTE = "(function(){var n=0;var t=setInterval(function(){var p=document.getElementById('movie_player');" +
            "var v=document.querySelector('video');if(p&&p.unMute){p.unMute();}if(v&&v.muted){v.muted=false;}" +
            "if((v&&!v.muted&&p&&p.unMute)||++n>30)clearInterval(t);},500);})()"

        private const val TAP_MS = 60L

        /**
         * Where on the WebView to tap for a point the page measured in its own CSS pixels: the page is
         * [pageWidth] wide (1280 for desktop YouTube in cinema mode, scaled to fit) and the view
         * [viewWidth] pixels. Null when either is not laid out yet. Pure, for tests.
         */
        fun skipTapPoint(x: Float, y: Float, pageWidth: Float, viewWidth: Int): Pair<Float, Float>? {
            if (pageWidth <= 0f || viewWidth <= 0) return null
            val scale = viewWidth / pageWidth
            return x * scale to y * scale
        }

        /**
         * Injected once per YouTube page: while an ad plays and YouTube shows its Skip button, ask
         * [CinemaBridge.tapSkip] to press it, at most once every two seconds. Ads that cannot be
         * skipped play out; nothing is blocked. The class names cover YouTube's recent player
         * versions, desktop and mobile; the last one catches a renamed button.
         */
        private val SKIP_ADS = """
            (function() {
              if (window.__aabSkip) return;
              window.__aabSkip = true;
              var SELECTORS = '.ytp-skip-ad-button, .ytp-ad-skip-button-modern, .ytp-ad-skip-button, ' +
                'button[id^="skip-button"], .ad-showing button[class*="skip"]';
              var last = 0;
              setInterval(function() {
                if (!document.querySelector('.ad-showing, .ad-interrupting')) return;
                if (Date.now() - last < 2000) return;
                var buttons = document.querySelectorAll(SELECTORS);
                for (var i = 0; i < buttons.length; i++) {
                  var b = buttons[i], r = b.getBoundingClientRect(), st = getComputedStyle(b);
                  // Size, not offsetParent: that is null for a fixed button, and 0 x 0 covers a hidden parent.
                  if (r.width < 8 || r.height < 8) continue;
                  if (st.visibility === 'hidden' || st.opacity === '0' || st.display === 'none') continue;
                  last = Date.now();
                  AndroidCinema.tapSkip(r.left + r.width / 2, r.top + r.height / 2, window.innerWidth);
                  return;
                }
              }, 500);
            })();
        """.trimIndent()

        /** [url] on desktop YouTube, starting at [second]. */
        fun desktopWatchUrl(url: String, second: Int): String = onYouTubeHost("www.youtube.com", url, second)

        /** [url] on mobile YouTube, a video page starting at [second]. */
        fun mobileUrl(url: String, second: Int): String = onYouTubeHost("m.youtube.com", url, second)

        /** [url]'s path and query on [host], with its start time replaced by [second] on a video page. */
        private fun onYouTubeHost(host: String, url: String, second: Int): String {
            val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return url
            val path = uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/"
            val params = uri.rawQuery.orEmpty().split('&').filter { it.isNotEmpty() && !it.startsWith("t=") }.toMutableList()
            if (path.startsWith("/watch") && second > 0) params += "t=${second}s"
            return "https://$host$path" + if (params.isEmpty()) "" else params.joinToString("&", prefix = "?")
        }

        /** Whether [url] is a YouTube page, where cinema mode is offered. Pure, for tests. */
        /** Netflix's own pages, the only ones allowed the phone's DRM. */
        fun isNetflix(url: String?): Boolean {
            val host = runCatching { java.net.URI(url ?: return false).host }.getOrNull()?.lowercase() ?: return false
            return host == "netflix.com" || host.endsWith(".netflix.com")
        }

        /** Sites that only work as their desktop page (Netflix), laid out like YouTube's cinema mode. */
        fun wantsDesktop(url: String?): Boolean = isNetflix(url)

        fun isYouTube(url: String?): Boolean {
            val host = runCatching { java.net.URI(url ?: return false).host }.getOrNull()?.lowercase() ?: return false
            return host == "youtube.com" || host.endsWith(".youtube.com") && host != "music.youtube.com"
        }

        /** Whether [url] is a YouTube video page, the only one cinema mode lays out. */
        fun isYouTubeWatch(url: String?): Boolean =
            isYouTube(url) && runCatching { java.net.URI(url).path }.getOrNull()?.startsWith("/watch") == true

        /** [text] as a JavaScript string literal, safe to splice into evaluateJavascript. */
        fun jsString(text: String): String = buildString {
            append('"')
            for (c in text) {
                when (c) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    ' ' -> append("\\u2028")
                    ' ' -> append("\\u2029")
                    else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
                }
            }
            append('"')
        }

        /**
         * Injected once per page: set the focused field's value the way React-style pages notice,
         * submit it, and tell us when a field gains focus so [CarKeyboard] opens.
         */
        private val INPUT_HELPERS = """
            (function() {
              if (window.__carKb) return;
              window.__carKb = true;
              window.injectText = function(text) {
                var el = document.activeElement;
                if (!el) return;
                if (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA') {
                  var proto = el.tagName === 'INPUT' ? HTMLInputElement.prototype : HTMLTextAreaElement.prototype;
                  try { Object.getOwnPropertyDescriptor(proto, 'value').set.call(el, text); } catch (e) { el.value = text; }
                  el.dispatchEvent(new Event('input', {bubbles: true}));
                  el.dispatchEvent(new Event('change', {bubbles: true}));
                } else if (el.isContentEditable) {
                  el.textContent = text;
                  el.dispatchEvent(new Event('input', {bubbles: true}));
                }
              };
              window.submitInput = function() {
                var el = document.activeElement;
                if (!el) return;
                var form = el.closest ? el.closest('form') : null;
                if (form && form.requestSubmit) { form.requestSubmit(); return; }
                if (form) { form.submit(); return; }
                ['keydown', 'keypress', 'keyup'].forEach(function(type) {
                  el.dispatchEvent(new KeyboardEvent(type, {key: 'Enter', keyCode: 13, which: 13, bubbles: true}));
                });
              };
              document.addEventListener('focusin', function(e) {
                var t = e.target;
                if (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA' || t.isContentEditable) {
                  AndroidKeyboard.showKeyboard(t.value || t.textContent || '');
                }
              }, true);
            })();
        """.trimIndent()

        /**
         * Injected once per YouTube page. YouTube's full screen button on a video page asks us instead
         * of going full screen, and the class `aab-video` on <html> (set by [applyCinema]) shows the
         * desktop player alone. The selectors follow www.youtube.com's markup and may need a touch-up
         * when YouTube changes it.
         */
        private val CINEMA_HELPERS = """
            (function() {
              if (window.__aabCinema) return;
              window.__aabCinema = true;
              // Only ⛶ needs styling: cinema mode itself is desktop YouTube as it comes. The player's
              // columns make their own stacking layers, so the rest is hidden rather than covered.
              var css = [
                'html.aab-video #secondary, html.aab-video #below, html.aab-video #masthead-container {',
                '  visibility: hidden !important; }',
                'html.aab-video #movie_player { position: fixed !important; top: 0 !important; left: 0 !important;',
                '  width: 100vw !important; height: 100vh !important; z-index: 2147483000 !important; background: #000 !important; }',
                'html.aab-video #movie_player .html5-video-container, html.aab-video #movie_player video {',
                '  width: 100% !important; height: 100% !important; top: 0 !important; left: 0 !important;',
                '  object-fit: contain !important; }'
              ].join('\n');
              var style = document.createElement('style');
              style.textContent = css;
              (document.head || document.documentElement).appendChild(style);
              var proto = Element.prototype;
              var real = proto.requestFullscreen, realWebkit = proto.webkitRequestFullscreen;
              function cinemaInstead() {
                if (location.pathname.indexOf('/watch') !== 0) {
                  var f = real || realWebkit;
                  return f ? f.apply(this, arguments) : undefined;
                }
                // Mobile YouTube asks for full screen by itself too, half a minute into a video with
                // no one touching anything. Only a tap opens cinema mode; the rest are refused the way
                // Chrome refuses a request without one.
                var ua = navigator.userActivation;
                if (ua && !ua.isActive) return Promise.reject(new TypeError('Permissions check failed'));
                AndroidCinema.fullscreenButton(String(new Error().stack || ''));
                return Promise.resolve();
              }
              if (real) proto.requestFullscreen = cinemaInstead;
              if (realWebkit) proto.webkitRequestFullscreen = cinemaInstead;
            })();
        """.trimIndent()
    }
}
