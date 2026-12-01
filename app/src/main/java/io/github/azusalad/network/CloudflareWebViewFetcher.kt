package io.github.azusalad.network

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import io.github.azusalad.isosta.IsostaApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONTokener
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// Fetches a page by driving a real on-screen WebView so that the Cloudflare
// challenge (including the interactive Turnstile) can run and obtain the
// cf_clearance cookie.  Returns the fully rendered HTML of the page which can
// then be handed to Jsoup.parse() for scraping.
//
// The WebView is attached to the currently-resumed Activity.  While a
// Cloudflare challenge is on screen the WebView is shown as an overlay so the
// user can complete it (Turnstile cannot be solved by an offscreen WebView).
// Once the real content appears the overlay is removed automatically.
open class CloudflareWebViewFetcher(private val context: Context) {

    companion object {
        // How long to wait for the challenge to clear before giving up.
        private const val TIMEOUT_MS = 90_000L
        // How often we poll the DOM to check whether the challenge is done.
        private const val POLL_INTERVAL_MS = 500L
        // Marker that is present on the Cloudflare interstitial page.
        private const val CHALLENGE_TITLE = "Just a moment"

        @Volatile
        private var cachedUserAgent: String? = null
    }

    // Returns the WebView's own default user agent string.  cf_clearance is
    // bound to the exact user agent, so everything else (image loading etc.)
    // should present this same value.
    suspend fun getUserAgent(): String {
        cachedUserAgent?.let { return it }
        return withContext(Dispatchers.Main) {
            val ua = WebView(context).let { wv ->
                val agent = wv.settings.userAgentString
                wv.destroy()
                agent
            }
            cachedUserAgent = ua
            ua
        }
    }

    // Loads [url] in a WebView, solving the Cloudflare challenge (showing it to
    // the user if interaction is required), and returns the rendered HTML.
    @SuppressLint("SetJavaScriptEnabled")
    open suspend fun fetch(url: String): String = withContext(Dispatchers.Main) {
        val activity = IsostaApplication.currentActivity
            ?: throw CloudflareChallengeException(
                "No foreground activity available to run Cloudflare challenge for $url"
            )
        val rootView = activity.findViewById<ViewGroup>(android.R.id.content)
            ?: throw CloudflareChallengeException("No content view available for $url")

        suspendCancellableCoroutine { continuation ->
            val handler = Handler(Looper.getMainLooper())
            val webView = WebView(activity)
            var finished = false
            var overlayShown = false

            // Container that holds the WebView plus a small banner telling the
            // user what is happening.  Added to the Activity only when a
            // challenge needs to be shown.
            val overlay = FrameLayout(activity).apply {
                setBackgroundColor(0xFFFFFFFF.toInt())
                visibility = View.GONE
            }
            val banner = TextView(activity).apply {
                text = "Verifying you are human. Please complete the check if prompted."
                setPadding(32, 48, 32, 24)
                setBackgroundColor(0xFF222222.toInt())
                setTextColor(0xFFFFFFFF.toInt())
            }
            overlay.addView(
                webView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            overlay.addView(
                banner,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP
                )
            )

            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(webView, true)

            fun cleanup() {
                handler.removeCallbacksAndMessages(null)
                webView.stopLoading()
                (overlay.parent as? ViewGroup)?.removeView(overlay)
                overlay.removeAllViews()
                webView.destroy()
            }

            fun showOverlay() {
                if (overlayShown || finished) return
                overlayShown = true
                overlay.visibility = View.VISIBLE
                overlay.bringToFront()
            }

            fun succeedWith(html: String) {
                if (finished) return
                finished = true
                cookieManager.flush()
                cleanup()
                if (continuation.isActive) {
                    continuation.resume(html)
                }
            }

            fun failWith(t: Throwable) {
                if (finished) return
                finished = true
                cleanup()
                if (continuation.isActive) {
                    continuation.resumeWithException(t)
                }
            }

            webView.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                cachedUserAgent?.let { userAgentString = it }
            }

            val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS

            // Repeatedly grab the DOM and decide whether the challenge is gone.
            val pollRunnable = object : Runnable {
                override fun run() {
                    if (finished) return
                    if (SystemClock.elapsedRealtime() > deadline) {
                        failWith(
                            CloudflareChallengeException(
                                "Timed out waiting for Cloudflare challenge on $url"
                            )
                        )
                        return
                    }
                    webView.evaluateJavascript("document.documentElement.outerHTML") { result ->
                        if (finished) return@evaluateJavascript
                        val html = decodeJsString(result)
                        if (isChallengePage(html)) {
                            // Challenge still present: make the WebView visible so
                            // the user can complete the (possibly interactive)
                            // Turnstile check.
                            showOverlay()
                            handler.postDelayed(this, POLL_INTERVAL_MS)
                        } else if (html.length > 500) {
                            succeedWith(html)
                        } else {
                            handler.postDelayed(this, POLL_INTERVAL_MS)
                        }
                    }
                }
            }

            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                    if (finished) return
                    // Give the challenge script a moment to kick in, then start
                    // polling the DOM for the real content.
                    handler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: android.webkit.WebResourceError?
                ) {
                    // Only fail on main-frame errors; sub-resource errors are ignored.
                    // HTTP status errors (e.g. the 403 challenge page) come through
                    // onReceivedHttpError, not here, so the challenge is still run.
                    if (request?.isForMainFrame == true) {
                        failWith(
                            CloudflareChallengeException(
                                "WebView error loading $url: ${error?.description}"
                            )
                        )
                    }
                }
            }

            continuation.invokeOnCancellation { cleanup() }

            // Attach the overlay (hidden) so the WebView lives in the window and
            // renders / runs timers properly even before we reveal it.
            rootView.addView(
                overlay,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )

            webView.loadUrl(url)
        }
    }

    // Returns true if the given HTML still looks like a Cloudflare challenge /
    // interstitial page rather than the real imginn content.
    private fun isChallengePage(html: String): Boolean {
        return html.contains(CHALLENGE_TITLE, ignoreCase = true) ||
            html.contains("challenges.cloudflare.com") ||
            html.contains("cf-chl") ||
            html.contains("_cf_chl_opt") ||
            html.contains("Enable JavaScript and cookies to continue", ignoreCase = true)
    }

    // evaluateJavascript() hands back a JSON-encoded string literal (wrapped in
    // quotes with \uXXXX / \" / \n escapes).  Use a real JSON parser to decode
    // it back into the original HTML.
    private fun decodeJsString(raw: String?): String {
        if (raw == null || raw == "null") return ""
        return try {
            val value = JSONTokener(raw).nextValue()
            value as? String ?: raw
        } catch (e: Exception) {
            raw
        }
    }
}

class CloudflareChallengeException(message: String) : Exception(message)
