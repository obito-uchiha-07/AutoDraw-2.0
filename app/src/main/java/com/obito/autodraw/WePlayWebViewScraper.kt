package com.obito.autodraw

import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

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
    data class UnverifiedFallback(
        val uid: String,
        val message: String
    ) : WePlayProfileState
}

object WePlayWebViewScraper {

    private const val TARGET_URL = "https://weplayapp.com/en-IN/recharge"

    // Desktop UA zaroori hai, warna WePlay mobile H5 layout bhejta hai jisme button nahi milta
    private const val DESKTOP_UA =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    suspend fun lookup(uid: String, webView: WebView): WePlayData =
        withContext(Dispatchers.Main) {
            withTimeout(35_000) {

                // 1) Desktop UA aur JS settings
                webView.settings.userAgentString = DESKTOP_UA
                webView.settings.javaScriptEnabled = true
                webView.settings.domStorageEnabled = true
                webView.settings.useWideViewPort = true
                webView.settings.loadWithOverviewMode = true

                // 2) Fresh page load
                webView.stopLoading()
                webView.loadUrl("about:blank")
                delay(200)
                webView.loadUrl(TARGET_URL)

                // 3) Input field load hone ka wait (max ~9 sec)
                var inputReady = false
                for (i in 0 until 30) {
                    delay(300)
                    val obj = parseJsonObject(evalJs(webView, hasInputJs()))
                    if (obj.optBoolean("has", false)) {
                        inputReady = true
                        break
                    }
                }
                if (!inputReady) {
                    throw RuntimeException("WePlay page load nahi hua (timeout)")
                }

                // Hydration wait
                delay(600)

                // 4) UID fill + Submit click
                evalJs(webView, fillAndSubmitJs(uid))
                delay(500)

                // 5) Result ke liye poll (max ~20 sec)
                var enterRetried = false
                for (i in 0 until 60) {
                    delay(350)

                    val obj = parseJsonObject(evalJs(webView, extractJs()))
                    val nickname = obj.optString("nickname", "").trim()
                    val charmRaw = obj.optString("charmRaw", "").trim()
                    val avatar = obj.optString("avatar", "")
                        .let { if (it.isBlank() || it == "null") null else it }

                    val isUnknown = Regex(
                        "unknown|未知|not found|not verified",
                        RegexOption.IGNORE_CASE
                    ).containsMatchIn(nickname)

                    if (nickname.isNotBlank() && !isUnknown) {
                        val charm = extractCharm(charmRaw)
                        return@withTimeout WePlayData(
                            uid = uid,
                            nickname = nickname,
                            charm = charm,
                            profilePicUrl = avatar
                        )
                    }

                    // ~5 sec baad Enter retry
                    if (!enterRetried && i == 15) {
                        enterRetried = true
                        evalJs(webView, pressEnterJs())
                    }
                }

                throw RuntimeException("UID not found or timeout")
            }
        }

    private suspend fun evalJs(webView: WebView, js: String): String =
        suspendCancellableCoroutine { cont ->
            try {
                webView.evaluateJavascript(js) { value ->
                    if (cont.isActive) cont.resume(value ?: "")
                }
            } catch (e: Exception) {
                if (cont.isActive) cont.resume("")
            }
        }

    private fun extractCharm(charmRaw: String): String {
        val match = Regex("(?:Charm|魅力)\\s*[:：]\\s*([\\d,]+)", RegexOption.IGNORE_CASE)
            .find(charmRaw)
        if (match != null) {
            return match.groupValues.getOrNull(1)?.replace(",", "") ?: "0"
        }
        return charmRaw.replace(
            Regex("^(?:Charm|魅力)\\s*[:：]\\s*", RegexOption.IGNORE_CASE), ""
        ).trim().ifBlank { "0" }
    }

    private fun parseJsonObject(raw: String): JSONObject {
        val decoded = decodeJsString(raw)
        return try {
            JSONObject(decoded)
        } catch (e: Exception) {
            JSONObject()
        }
    }

    private fun decodeJsString(raw: String): String {
        val t = raw.trim()
        if (!t.startsWith("\"")) return t
        return try {
            val v = JSONTokener(t).nextValue()
            if (v is String) v else t
        } catch (e: Exception) {
            t
        }
    }

    private fun hasInputJs(): String = """
        (function() {
            try {
                const sels = [
                    'input.input',
                    'input[placeholder*="WePlay ID" i]',
                    'input[placeholder*="ID" i]',
                    'input[type="text"]',
                    'input[type="number"]'
                ];
                for (const s of sels) {
                    if (document.querySelector(s)) return JSON.stringify({has: true});
                }
                return JSON.stringify({has: false});
            } catch (e) {
                return JSON.stringify({has: false});
            }
        })();
    """.trimIndent()

    private fun fillAndSubmitJs(uid: String): String = """
        (function() {
            try {
                const sels = [
                    'input.input',
                    'input[placeholder*="WePlay ID" i]',
                    'input[placeholder*="ID" i]',
                    'input[type="text"]',
                    'input[type="number"]'
                ];
                let input = null;
                for (const s of sels) {
                    const el = document.querySelector(s);
                    if (el) { input = el; break; }
                }
                if (!input) return JSON.stringify({step: 'no_input'});

                const setter = Object.getOwnPropertyDescriptor(
                    window.HTMLInputElement.prototype, 'value'
                ).set;

                input.focus();
                setter.call(input, '');
                input.dispatchEvent(new Event('input', {bubbles: true}));
                input.dispatchEvent(new Event('change', {bubbles: true}));

                setter.call(input, '$uid');
                input.dispatchEvent(new Event('input', {bubbles: true}));
                input.dispatchEvent(new Event('change', {bubbles: true}));
                input.dispatchEvent(new KeyboardEvent('keyup', {key: 'Enter', bubbles: true}));

                const labels = [
                    'search', 'lookup', 'submit', 'confirm',
                    'check', 'verify', 'continue', 'next'
                ];
                let clicked = false;

                const btns = document.querySelectorAll(
                    'button, [role="button"], input[type="submit"], input[type="button"]'
                );
                for (const b of btns) {
                    if (b.disabled) continue;
                    const t = ((b.innerText || b.value || '') + '').toLowerCase();
                    const isSubmit = (b.getAttribute('type') || '').toLowerCase() === 'submit';
                    if (isSubmit || labels.some(l => t.includes(l))) {
                        b.click(); clicked = true; break;
                    }
                }

                if (!clicked) {
                    const divs = document.querySelectorAll('div, span, a');
                    for (const d of divs) {
                        const cls = ((d.className || '') + ' ' + (d.id || '')).toString().toLowerCase();
                        const t = (d.innerText || '').toLowerCase().trim();
                        if (
                            /search|submit|confirm|btn|button|next/.test(cls) &&
                            (labels.some(l => t.includes(l)) || /next/.test(cls))
                        ) {
                            d.click(); clicked = true; break;
                        }
                    }
                }

                if (!clicked) {
                    input.focus();
                    input.dispatchEvent(new KeyboardEvent(
                        'keydown', {key: 'Enter', keyCode: 13, which: 13, bubbles: true}
                    ));
                }

                return JSON.stringify({step: 'done', clicked: clicked});
            } catch (e) {
                return JSON.stringify({step: 'error', error: String(e)});
            }
        })();
    """.trimIndent()

    private fun extractJs(): String = """
        (function() {
            try {
                const getText = (sel) => {
                    const el = document.querySelector(sel);
                    return el ? (el.innerText || el.textContent || '').trim() : '';
                };
                const nickname = getText('.nickname');
                const charmRaw = getText('.value');

                let avatar = null;
                const av = document.querySelector('img.avatar');
                if (av) avatar = av.src || av.getAttribute('src');

                if (!avatar) {
                    const imgs = document.querySelectorAll('img');
                    for (const img of imgs) {
                        const src = img.currentSrc || img.src || '';
                        if (/^https?:\/\/picuser[^\/]*\.weplayapp\.com\//i.test(src)) {
                            avatar = src; break;
                        }
                    }
                }

                return JSON.stringify({
                    nickname: nickname,
                    charmRaw: charmRaw,
                    avatar: avatar
                });
            } catch (e) {
                return JSON.stringify({
                    nickname: '', charmRaw: '', avatar: null, error: String(e)
                });
            }
        })();
    """.trimIndent()

    private fun pressEnterJs(): String = """
        (function() {
            try {
                const sels = [
                    'input.input',
                    'input[placeholder*="WePlay ID" i]',
                    'input[type="text"]'
                ];
                for (const s of sels) {
                    const el = document.querySelector(s);
                    if (el) {
                        el.focus();
                        el.dispatchEvent(new KeyboardEvent(
                            'keydown', {key: 'Enter', keyCode: 13, which: 13, bubbles: true}
                        ));
                        el.dispatchEvent(new KeyboardEvent(
                            'keyup', {key: 'Enter', keyCode: 13, which: 13, bubbles: true}
                        ));
                        return JSON.stringify({ok: true});
                    }
                }
                return JSON.stringify({ok: false});
            } catch (e) {
                return JSON.stringify({ok: false});
            }
        })();
    """.trimIndent()
}
