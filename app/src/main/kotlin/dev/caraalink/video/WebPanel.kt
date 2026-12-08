package dev.caraalink.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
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
 */
@SuppressLint("ViewConstructor", "SetJavaScriptEnabled")
class WebPanel(
    context: Context,
    url: String,
    private val onClose: () -> Unit,
    /** A video went full screen ([view]) or left it (null); [exit] leaves it from our ✕. */
    private val onFullscreen: (view: View?, exit: () -> Unit) -> Unit,
) : LinearLayout(context) {

    private val web = WebView(context)
    private val keyboard = CarKeyboard(
        context,
        onText = { text -> web.evaluateJavascript("window.injectText && window.injectText(${jsString(text)})", null) },
        onEnter = { web.evaluateJavascript("window.submitInput && window.submitInput()", null); hideKeyboard() },
        onClose = { hideKeyboard() },
    )

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.parseColor("#0A0E12"))
        addView(bar(), LayoutParams(LayoutParams.MATCH_PARENT, dp(52)))
        addView(web, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        keyboard.visibility = View.GONE
        addView(keyboard, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            // The mobile sites serve WebView a reduced page; a plain Chrome on Android gets the full one.
            userAgentString = "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }
        web.addJavascriptInterface(KeyboardBridge(), "AndroidKeyboard")
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                AppSettings.setLastWebUrl(context, url)
                view.evaluateJavascript(INPUT_HELPERS, null)
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) =
                onFullscreen(view) { callback.onCustomViewHidden() }

            override fun onHideCustomView() = onFullscreen(null) {}

            // No voice search or camera from a page on the car screen.
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        }
        web.loadUrl(url)
    }

    /** Back in the page's history; false when there is nowhere to go back to. */
    fun goBack(): Boolean = web.canGoBack().also { if (it) web.goBack() }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        CookieManager.getInstance().flush()
        web.stopLoading()
        web.destroy()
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

    private fun bar() = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.parseColor("#121A20"))
        addView(barButton("←") { if (!goBack()) onClose() })
        addView(barButton("⟳") { web.reload() })
        addView(View(context), LayoutParams(0, 0, 1f))
        addView(barButton("✕") {
            AppSettings.setLastWebUrl(context, null)
            onClose()
        })
    }

    private fun barButton(label: String, onTap: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 22f
        setTextColor(Color.parseColor("#E8F1F2"))
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        contentDescription = label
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
            Site(R.string.panel_site_youtube_music, "https://music.youtube.com", "com.google.android.apps.youtube.music", R.drawable.ic_site_music),
            Site(R.string.panel_site_spotify, "https://open.spotify.com", "com.spotify.music", R.drawable.ic_site_listen),
            Site(R.string.panel_site_google, "https://www.google.com", "com.google.android.googlequicksearchbox", R.drawable.ic_site_search),
        )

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
    }
}
