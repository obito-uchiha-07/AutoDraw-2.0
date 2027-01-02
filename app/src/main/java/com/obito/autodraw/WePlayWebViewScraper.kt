package com.obito.autodraw

import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class WePlayData(
    val uid: String,
    val nickname: String,
    val charm: String,
    val profilePicUrl: String?
)

sealed interface WePlayProfileState {
    data object Idle : WePlayProfileState
    data object Loading : WePlayProfileState
    data class Verified(
        val uid: String,
        val nickname: String,
        val charm: String,
        val profilePicUrl: String?
    ) : WePlayProfileState
    data class UnverifiedFallback(val uid: String, val message: String) : WePlayProfileState
}

object WePlayWebViewScraper {
    private const val TARGET_URL = "https://weplayapp.com/en-IN/recharge"
    private const val DESKTOP_UA =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    private const val PAGE_TIMEOUT_MS = 25_000L
    private const val RESULT_TIMEOUT_MS = 20_000L

    private val DESKTOP_ENVIRONMENT_SCRIPT = """
        (function() {
          try {
            const define = (obj, key, getter) => {
              try { Object.defineProperty(obj, key, { configurable: true, get: getter }); } catch (_) {}
            };
            define(Navigator.prototype, 'maxTouchPoints', () => 0);
            define(Navigator.prototype, 'platform', () => 'Linux x86_64');
            define(Navigator.prototype, 'userAgentData', () => ({
              mobile: false,
              platform: 'Linux',
              brands: [
                { brand: 'Chromium', version: '120' },
                { brand: 'Google Chrome', version: '120' },
                { brand: 'Not_A Brand', version: '99' }
              ],
              getHighEntropyValues: async () => ({
                architecture: 'x86', bitness: '64', model: '',
                platform: 'Linux', platformVersion: '6.0.0',
                uaFullVersion: '120.0.0.0', fullVersionList: []
              }),
              toJSON: function() { return { mobile: false, platform: 'Linux', brands: this.brands }; }
            }));
            define(Navigator.prototype, 'vendor', () => 'Google Inc.');
            const applyDesktopViewport = () => {
              try {
                let meta = document.querySelector('meta[name="viewport"]');
                if (!meta && document.head) {
                  meta = document.createElement('meta');
                  meta.name = 'viewport';
                  document.head.appendChild(meta);
                }
                if (meta) meta.setAttribute('content', 'width=1365, initial-scale=1');
                if (document.documentElement) {
                  document.documentElement.style.setProperty('min-width', '1365px', 'important');
                  document.documentElement.style.setProperty('width', '1365px', 'important');
                }
                if (document.body) document.body.style.setProperty('min-width', '1365px', 'important');
              } catch (_) {}
            };
            applyDesktopViewport();
            new MutationObserver(applyDesktopViewport).observe(document, {
              childList: true, subtree: true
            });
            document.addEventListener('DOMContentLoaded', applyDesktopViewport, { once: true });
          } catch (_) {}
        })();
    """.trimIndent()

    suspend fun lookup(
        uid: String,
        webViewHost: WebView,
        onLog: (String) -> Unit = {}
    ): WePlayData = withContext(Dispatchers.Main.immediate) {
        onLog("START: lookup requested for ID $uid")
        require(uid.length in 6..15 && uid.all(Char::isDigit)) {
            "Enter a valid 6–15 digit WePlay ID."
        }
        onLog("VALIDATION: ID format accepted")

        webViewHost.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            userAgentString = DESKTOP_UA
        }
        webViewHost.minimumWidth = 1365
        webViewHost.isHorizontalScrollBarEnabled = false
        webViewHost.isVerticalScrollBarEnabled = false
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webViewHost, true)
        onLog("WEBVIEW: Desktop UA set; minimum width=1365px; cookies enabled")

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(
                webViewHost,
                DESKTOP_ENVIRONMENT_SCRIPT,
                setOf("https://weplayapp.com")
            )
            onLog("WEBVIEW: Desktop environment injected at document start")
        } else {
            onLog("WARNING: DOCUMENT_START_SCRIPT unsupported; using post-load desktop fallback")
        }

        suspend fun loadPage(url: String) {
            withTimeout(PAGE_TIMEOUT_MS) {
                suspendCancellableCoroutine<Unit> { continuation ->
                    webViewHost.webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                            onLog("PAGE: Started $url")
                        }
                        override fun onPageFinished(view: WebView, url: String) {
                            onLog("PAGE: Finished $url")
                            if (continuation.isActive) continuation.resume(Unit)
                        }
                        @Suppress("DEPRECATION")
                        override fun onReceivedError(
                            view: WebView, errorCode: Int, description: String, failingUrl: String
                        ) {
                            if (failingUrl == url && continuation.isActive) {
                                continuation.resumeWithException(
                                    IllegalStateException("WePlay page load failed ($errorCode): $description")
                                )
                            }
                        }
                        override fun onReceivedError(
                            view: WebView, request: WebResourceRequest, error: WebResourceError
                        ) {
                            if (request.isForMainFrame && continuation.isActive) {
                                continuation.resumeWithException(
                                    IllegalStateException("WePlay main-frame load failed (${error.errorCode}): ${error.description}")
                                )
                            }
                        }
                    }
                    continuation.invokeOnCancellation { webViewHost.stopLoading() }
                    webViewHost.loadUrl(url)
                }
            }
        }

        onLog("PAGE: Resetting WebView with about:blank")
        loadPage("about:blank")
        delay(200L)
        onLog("PAGE: Loading $TARGET_URL")
        loadPage(TARGET_URL)

        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            evaluate(webViewHost, DESKTOP_ENVIRONMENT_SCRIPT)
            onLog("WEBVIEW: Applied post-load desktop fallback")
        }

        onLog("PAGE: Polling desktop input for up to 9 seconds")
        var inputFound = false
        for (attempt in 0 until 30) {
            val diagnostic = evaluate(webViewHost, HAS_INPUT_AND_DIAGNOSTICS_SCRIPT)
            val json = runCatching { JSONObject(diagnostic) }.getOrNull()
            val hasInput = json?.optBoolean("hasInput", false) == true
            val pageUrl = json?.optString("url", "").orEmpty()
            val title = json?.optString("title", "").orEmpty()
            val body = json?.optString("body", "").orEmpty()
            onLog("DOM POLL ${attempt + 1}/30: url=$pageUrl")
            onLog("DOM POLL ${attempt + 1}/30: title=$title")
            onLog("DOM POLL ${attempt + 1}/30: body=${body.take(200)}")
            onLog("DOM POLL ${attempt + 1}/30: input.input=${if (hasInput) "FOUND" else "missing"}")
            if (hasInput) {
                inputFound = true
                break
            }
            delay(300L)
        }
        if (!inputFound) {
            val details = evaluate(webViewHost, HAS_INPUT_AND_DIAGNOSTICS_SCRIPT)
            onLog("ERROR: Desktop input absent after 30 polls: ${details.take(500)}")
            throw IllegalStateException("Desktop WePlay ID input was not found after hydration. Check live DOM logs for H5/mobile detection.")
        }

        delay(600L)
        val submitResult = evaluate(webViewHost, buildSubmitScript(uid))
        onLog("LOOKUP: Submit script result=$submitResult")
        if (!submitResult.contains("SUBMITTED")) {
            throw IllegalStateException("WePlay desktop input was found, but submit action failed: $submitResult")
        }

        onLog("LOOKUP: Submitted ID; polling profile fields for up to 20 seconds")
        val startedAt = android.os.SystemClock.elapsedRealtime()
        var latest: WePlayData? = null
        var nicknameLogged = false
        var charmLogged = false
        var photoLogged = false
        var actualUidLogged = false
        withTimeout(RESULT_TIMEOUT_MS) {
            while (android.os.SystemClock.elapsedRealtime() - startedAt < RESULT_TIMEOUT_MS) {
                val result = evaluate(webViewHost, POLL_SCRIPT)
                val json = runCatching { JSONObject(result) }.getOrNull()
                if (json != null) {
                    if (!nicknameLogged && json.optString("nickname").isNotBlank()) {
                        onLog("EXTRACT: nickname found")
                        nicknameLogged = true
                    }
                    if (!charmLogged && json.optString("charm").isNotBlank()) {
                        onLog("EXTRACT: charm found")
                        charmLogged = true
                    }
                    if (!photoLogged && json.optString("profile_pic_url").isNotBlank()) {
                        onLog("EXTRACT: profile photo URL found")
                        photoLogged = true
                    }
                    if (!actualUidLogged && json.optString("uid").isNotBlank()) {
                        onLog("EXTRACT: UID exposed by result DOM")
                        actualUidLogged = true
                    }
                }
                val data = parseResult(uid, result)
                if (data != null) {
                    onLog(if (data.uid == uid) {
                        if (json?.optString("uid").isNullOrBlank()) {
                            "VERIFY: profile fields returned for submitted UID; page did not expose a separate UID value"
                        } else "VERIFY: DOM-returned UID matches requested UID"
                    } else "ERROR: DOM-returned UID mismatch")
                    latest = data
                    break
                }
                delay(350L)
            }
        }
        latest ?: run {
            onLog("ERROR: No complete profile returned before 20-second timeout")
            throw IllegalStateException("WePlay did not return complete nickname and charm details. See DOM and extraction logs.")
        }
    }

    private suspend fun evaluate(webView: WebView, script: String): String =
        suspendCancellableCoroutine { continuation ->
            webView.evaluateJavascript(script) { value ->
                if (continuation.isActive) {
                    val decoded = runCatching { JSONArray("[$value]").optString(0) }.getOrDefault("")
                    continuation.resume(decoded)
                }
            }
        }

    private fun parseResult(requestedUid: String, raw: String): WePlayData? {
        if (raw.isBlank() || raw == "null") return null
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val nickname = json.optString("nickname").trim()
        val charm = json.optString("charm").trim()
        val actualUid = json.optString("uid").trim()
        val photo = json.optString("profile_pic_url").trim().takeIf {
            it.startsWith("https://picuser", ignoreCase = true) &&
                it.contains(".weplayapp.com/", ignoreCase = true)
        }
        if (nickname.isBlank() || nickname.matches(Regex("(?i).*(unknown|未知|not found|not verified).*"))) return null
        if (charm.isBlank()) return null
        if (actualUid.isNotBlank() && actualUid != requestedUid) {
            throw IllegalStateException("WePlay result UID $actualUid does not match requested ID $requestedUid.")
        }
        // Some public recharge layouts do not render the UID beside the returned profile.
        // In that case the profile is associated with the submitted lookup request, not an independently displayed UID.
        return WePlayData(actualUid.ifBlank { requestedUid }, nickname, charm, photo)
    }

    private fun buildSubmitScript(uid: String): String {
        val safeUid = JSONObject.quote(uid)
        return """
            (function() {
              const input = document.querySelector('input.input');
              if (!input) return 'INPUT_NOT_FOUND';
              const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
              input.focus();
              setter.call(input, '');
              input.dispatchEvent(new Event('input', { bubbles: true }));
              setter.call(input, $safeUid);
              input.dispatchEvent(new Event('input', { bubbles: true }));
              input.dispatchEvent(new Event('change', { bubbles: true }));
              input.dispatchEvent(new KeyboardEvent('keyup', {
                key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true
              }));
              const next = Array.from(document.querySelectorAll('div,span,button,[role="button"],a'))
                .find(el => {
                  const cls = (typeof el.className === 'string' ? el.className : '');
                  const txt = (el.innerText || el.textContent || '').trim();
                  return /(^|\s)next(\s|$)/i.test(cls) || /^next$/i.test(txt) ||
                    /search|submit|confirm|check|verify|查询|确认|提交/i.test(txt);
                });
              if (next) {
                next.click();
                return 'SUBMITTED_BY_CLICK:' + (next.className || next.tagName);
              }
              input.dispatchEvent(new KeyboardEvent('keydown', {
                key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true
              }));
              input.dispatchEvent(new KeyboardEvent('keyup', {
                key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true
              }));
              return 'SUBMITTED_BY_ENTER';
            })();
        """.trimIndent()
    }

    private val HAS_INPUT_AND_DIAGNOSTICS_SCRIPT = """
        (function() {
          const input = document.querySelector('input.input');
          return JSON.stringify({
            hasInput: !!input,
            url: location.href,
            title: document.title || '',
            body: (document.body?.innerText || '').slice(0, 200),
            viewport: { innerWidth: window.innerWidth, outerWidth: window.outerWidth },
            mobile: navigator.userAgentData?.mobile ?? null,
            platform: navigator.platform,
            maxTouchPoints: navigator.maxTouchPoints,
            inputs: Array.from(document.querySelectorAll('input')).slice(0, 12).map(el => ({
              type: el.type, placeholder: el.placeholder, className: el.className, id: el.id
            })),
            frames: document.querySelectorAll('iframe').length
          });
        })();
    """.trimIndent()

    private val POLL_SCRIPT = """
        (function() {
          const nickname = (document.querySelector('.nickname')?.innerText || '').trim();
          const charmRaw = (document.querySelector('.value')?.innerText || '').trim();
          const match = charmRaw.match(/(?:Charm|魅力)\s*[:：]\s*([\d,]+)/i);
          const charm = match ? match[1].replace(/,/g, '') :
            charmRaw.replace(/^(?:Charm|魅力)\s*[:：]?\s*/i, '').replace(/,/g, '').trim();
          const avatarNode = document.querySelector('img.avatar');
          const avatar = (avatarNode && (avatarNode.currentSrc || avatarNode.src)) ||
            Array.from(document.images).map(img => img.currentSrc || img.src)
              .find(src => /^https?:\/\/picuser[^/]*\.weplayapp\.com\//i.test(src)) || '';
          const uidNode = document.querySelector('[data-uid], [data-user-id], .uid, [class*="userId"], [class*="user-id"]');
          let actualUid = uidNode?.getAttribute('data-uid') || uidNode?.getAttribute('data-user-id') ||
            uidNode?.innerText || uidNode?.textContent || '';
          actualUid = (actualUid.match(/\d{6,15}/) || [''])[0];
          return JSON.stringify({
            uid: actualUid,
            nickname: /unknown|未知|not found|not verified/i.test(nickname) ? '' : nickname,
            charm: charm,
            profile_pic_url: avatar
          });
        })();
    """.trimIndent()
}
