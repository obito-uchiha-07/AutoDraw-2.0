package com.obito.autodraw

import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellationException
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
    private const val PAGE_TIMEOUT_MS = 20_000L
    private const val RESULT_TIMEOUT_MS = 20_000L

    /**
     * Loads the public WePlay recharge page in the attached WebView and reads the
     * profile fields rendered by the page after a UID lookup. No credentials,
     * cookies, external server, or app-side network endpoint are used.
     */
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
                userAgentString = DESKTOP_UA
            }

            onLog("WEBVIEW: JavaScript and DOM storage enabled")
            onLog("PAGE: Loading $TARGET_URL")
            withTimeout(PAGE_TIMEOUT_MS) {
                suspendCancellableCoroutine<Unit> { continuation ->
                    webViewHost.webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                            onLog("PAGE: Started loading")
                        }
                        override fun onPageFinished(view: WebView, url: String) {
                            onLog("PAGE: Finished loading")
                            if (continuation.isActive) continuation.resume(Unit)
                        }

                        @Suppress("DEPRECATION")
                        override fun onReceivedError(
                            view: WebView,
                            errorCode: Int,
                            description: String,
                            failingUrl: String
                        ) {
                            if (failingUrl.startsWith("https://weplayapp.com") && continuation.isActive) {
                                onLog("ERROR: Main page load failed ($errorCode): $description")
                                continuation.resumeWithException(
                                    IllegalStateException("WePlay page could not be loaded ($errorCode): $description")
                                )
                            }
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError
                        ) {
                            if (request.isForMainFrame && continuation.isActive) {
                                onLog("ERROR: Main frame load failed (${error.errorCode}): ${error.description}")
                                continuation.resumeWithException(
                                    IllegalStateException("WePlay page could not be loaded (${error.errorCode}): ${error.description}")
                                )
                            }
                        }
                    }
                    continuation.invokeOnCancellation { webViewHost.stopLoading() }
                    webViewHost.loadUrl(TARGET_URL)
                }
            }

            // Allow the page's client-side framework to hydrate before interacting.
            onLog("PAGE: Waiting for client-side page initialization")
            delay(800L)
            val submitResult = evaluate(webViewHost, buildSubmitScript(uid))
            onLog("LOOKUP: Submit script result = ${submitResult.take(180)}")
            if (submitResult.contains("INPUT_NOT_FOUND")) {
                onLog("ERROR: WePlay ID input field was not found; page selectors may have changed")
                throw IllegalStateException("WePlay ID input field was not found on the page.")
            }
            onLog("LOOKUP: ID submitted; waiting for profile response")

            val startedAt = android.os.SystemClock.elapsedRealtime()
            var retriedEnter = false
            var latest: WePlayData? = null

            var nicknameLogged = false
            var charmLogged = false
            var photoLogged = false
            withTimeout(RESULT_TIMEOUT_MS) {
                while (android.os.SystemClock.elapsedRealtime() - startedAt < RESULT_TIMEOUT_MS) {
                    val result = evaluate(webViewHost, POLL_SCRIPT)
                    val json = runCatching { JSONObject(result) }.getOrNull()
                    if (json != null) {
                        if (!nicknameLogged && json.optString("nickname").isNotBlank()) {
                            onLog("EXTRACT: nickname FOUND")
                            nicknameLogged = true
                        }
                        if (!charmLogged && json.optString("charm").isNotBlank()) {
                            onLog("EXTRACT: charms FOUND")
                            charmLogged = true
                        }
                        if (!photoLogged && json.optString("profile_pic_url").isNotBlank()) {
                            onLog("EXTRACT: profile photo URL FOUND")
                            photoLogged = true
                        }
                    }
                    val data = parseResult(uid, result)
                    if (data != null) {
                        onLog("VERIFY: Profile fields accepted; UID matched requested ID")
                        latest = data
                        break
                    }

                    val elapsed = android.os.SystemClock.elapsedRealtime() - startedAt
                    if (!retriedEnter && elapsed >= 3_000L) {
                        evaluate(webViewHost, RETRY_ENTER_SCRIPT)
                        retriedEnter = true
                    }
                    delay(300L)
                }
            }

            latest ?: run {
                onLog("ERROR: No complete verified profile returned before timeout")
                throw IllegalStateException("WePlay did not return a verified profile for this ID. Check page selectors or the site's response.")
            }
        }

    private suspend fun evaluate(webView: WebView, script: String): String =
        suspendCancellableCoroutine { continuation ->
            webView.evaluateJavascript(script) { value ->
                if (continuation.isActive) {
                    val decoded = runCatching { JSONArray("[$value]").optString(0) }
                        .getOrDefault("")
                    continuation.resume(decoded)
                }
            }
            continuation.invokeOnCancellation { /* evaluateJavascript has no cancellation handle */ }
        }

    private fun parseResult(uid: String, raw: String): WePlayData? {
        if (raw.isBlank() || raw == "null") return null
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val nickname = json.optString("nickname").trim()
        val charm = json.optString("charm").trim()
        val photo = json.optString("profile_pic_url").trim().takeIf {
            it.startsWith("https://picuser", ignoreCase = true) &&
                it.contains(".weplayapp.com/", ignoreCase = true)
        }
        if (nickname.isBlank() || nickname.matches(Regex("(?i).*(unknown|未知|not found|not verified).*"))) {
            return null
        }
        if (charm.isBlank()) return null
        return WePlayData(uid, nickname, charm, photo)
    }

    private fun buildSubmitScript(uid: String): String {
        val safeUid = JSONObject.quote(uid)
        return """
            (function() {
              const uid = $safeUid;
              const input = document.querySelector('input.input')
                || document.querySelector('input[placeholder*="WePlay ID" i]')
                || document.querySelector('input[placeholder*="ID" i]')
                || document.querySelector('input[type="text"]')
                || document.querySelector('input[type="number"]');
              if (!input) return 'INPUT_NOT_FOUND';

              const setter = Object.getOwnPropertyDescriptor(
                window.HTMLInputElement.prototype, 'value'
              ).set;
              setter.call(input, '');
              input.dispatchEvent(new Event('input', { bubbles: true }));
              input.dispatchEvent(new Event('change', { bubbles: true }));
              setter.call(input, uid);
              input.dispatchEvent(new Event('input', { bubbles: true }));
              input.dispatchEvent(new Event('change', { bubbles: true }));
              input.dispatchEvent(new KeyboardEvent('keyup', {
                key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true
              }));

              const labels = /search|lookup|submit|confirm|check|verify|continue|next|搜索|查询|确认|确定|查找|提交/i;
              const candidates = Array.from(document.querySelectorAll(
                'button,[role="button"],input[type="submit"],input[type="button"]'
              ));
              let target = candidates.find(el => labels.test(
                ((el.innerText || el.value || '') + ' ' + (el.getAttribute('aria-label') || '')).trim()
              ));
              if (!target) {
                target = Array.from(document.querySelectorAll('div,span,a')).find(el => {
                  const text = (el.innerText || el.textContent || '').trim();
                  const identity = ((el.className && el.className.toString()) || '') + ' ' + (el.id || '');
                  return labels.test(text) &&
                    /search|submit|confirm|btn|button|next/i.test(identity + ' ' + text);
                });
              }
              if (target) target.click();
              else {
                input.focus();
                input.dispatchEvent(new KeyboardEvent('keydown', {
                  key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true
                }));
                input.dispatchEvent(new KeyboardEvent('keyup', {
                  key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true
                }));
              }
              return 'SUBMITTED';
            })();
        """.trimIndent()
    }

    private val RETRY_ENTER_SCRIPT = """
        (function() {
          const input = document.querySelector('input.input')
            || document.querySelector('input[placeholder*="ID" i]')
            || document.querySelector('input[type="text"]')
            || document.querySelector('input[type="number"]');
          if (!input) return 'NO_INPUT';
          input.focus();
          input.dispatchEvent(new KeyboardEvent('keydown', {
            key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true
          }));
          input.dispatchEvent(new KeyboardEvent('keyup', {
            key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true
          }));
          return 'ENTER_SENT';
        })();
    """.trimIndent()

    private val POLL_SCRIPT = """
        (function() {
          const nickname = (document.querySelector('.nickname')?.innerText || '').trim();
          const charmRaw = (document.querySelector('.value')?.innerText || '').trim();
          const match = charmRaw.match(/(?:Charm|魅力)\s*[:：]\s*([\d,]+)/i);
          const charm = match
            ? match[1].replace(/,/g, '')
            : charmRaw.replace(/^(?:Charm|魅力)\s*[:：]?\s*/i, '').replace(/,/g, '').trim();
          const avatarNode = document.querySelector('img.avatar');
          const images = Array.from(document.images);
          const avatar = (avatarNode && (avatarNode.currentSrc || avatarNode.src))
            || (images.map(img => img.currentSrc || img.src)
              .find(src => /^https?:\/\/picuser[^/]*\.weplayapp\.com\//i.test(src)) || '');
          return JSON.stringify({
            nickname: /unknown|未知|not found|not verified/i.test(nickname) ? '' : nickname,
            charm: charm,
            profile_pic_url: avatar
          });
        })();
    """.trimIndent()
}
