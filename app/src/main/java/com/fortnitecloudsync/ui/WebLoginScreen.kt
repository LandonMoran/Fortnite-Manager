package com.fortnitecloudsync.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.fortnitecloud.epic.codeFromAuthUrl
import com.fortnitecloud.epic.isRedirectEndpoint
import com.fortnitecloudsync.data.AppBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener

// FA11y's timings (lib/guis/epic_browser_login.py): the code page is read for eight seconds,
// and it is read anyway after four seconds even if it never says it loaded.
private const val REDIRECT_WAIT_MS = 8_000L
private const val REDIRECT_LOADED_GRACE_MS = 4_000L
private const val READ_EVERY_MS = 500L

// Reads the finished page as text and as source, kept apart. Epic's reply can arrive either
// way: plain text, JSON inside <pre>, or JSON the browser has formatted.
private const val JS_READ_PAGE = "(function(){" +
    "var t=(document.body&&document.body.innerText)||'';" +
    "var s=(document.documentElement&&document.documentElement.outerHTML)||'';" +
    "return JSON.stringify({t:t,s:s});})();"

/** What the page reader saw, for the log only. Never drawn and never holds a code. */
private fun readWords(text: String, source: String): String =
    "${text.length} characters of text and ${source.length} of source"

/** The few words the screen says, in one place. */
private object SignInWordsOnScreen {
    const val LEAVE = "Leave sign-in and go back to the app. This stops the Epic sign-in."
    const val LEAVE_TEXT = "Leave sign-in"
    const val COPY = CopyLogWords.LABEL
    const val WAITING = "Finish signing in on Epic's page. The app carries on by itself."
    const val SIGNING_IN = "Signing in to Epic. Wait for the app."

    /** Said when Epic's page did not load. The wait ends, and Retry appears. */
    const val PAGE_FAILED =
        "Epic's page did not load. Check your connection, then sign in again."
}

/**
 * In-app Epic Games sign-in, following FA11y's flow (the `overhaul` branch).
 *
 * The browser starts on Fortnite's own sign-in page. Epic only answers the code page with a code
 * for a browser that is signed in there. Once the user is signed in, the app asks Epic's redirect
 * page for the authorization code and reads the reply as text and as source.
 *
 * Every URL change is inspected, not only the finished page: a server or script redirect can pass
 * `accounts.epicgames.com/fnauth?code=...` through without a finished load of that address, and the
 * code in that URL is the sign-in itself.
 *
 * All of the page reading is done by the `epic-auth` module (`EpicSigninBackend.readPage`, which is
 * FA11y's code), so this screen only loads URLs and passes page text and source along. The code is
 * never written to the log.
 *
 * Leaving is always possible: Back, the close button, and the Leave button under the page, which
 * is on screen and spoken at all times.
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebLoginScreen(
    onCodeCaptured: (String) -> Unit,
    onCancel: () -> Unit,
    onLog: (String) -> Unit = {},
    /** Why the code exchange failed, when it did. */
    signInError: String? = null,
    onRetry: () -> Unit = {}
) {
    var loading by rememberSaveable { mutableStateOf(true) }
    var captured by remember { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }
    var banner by remember { mutableStateOf<String?>(null) }
    var showRetry by rememberSaveable { mutableStateOf(false) }
    var loginUrl by rememberSaveable { mutableStateOf("") }
    // The short sign-in steps log. It is copied from this screen, so a failure is reported
    // without leaving it. It never holds a sign-in code.
    val steps = remember { mutableStateListOf<String>() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun step(line: String) {
        steps.add(line)
        if (steps.size > 60) steps.removeAt(0)
        onLog(line)
    }

    // Back must always leave the sign-in screen. Nothing on this screen may keep him here:
    // the flag stops every pending page read, and the screen itself is removed by the caller.
    fun leave() {
        captured = true
        finishing = false
        clearLoginBrowserData()
        step("Sign-in closed by the app user.")
        onCancel()
    }

    BackHandler(enabled = true) { leave() }

    val webView = remember {
        CookieManager.getInstance().setAcceptCookie(true)
        WebView(context).apply {
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // No new windows: the WebView keeps the page it was given. A new-window handler
            // that hands this same WebView to the popup replaces its content with a blank
            // popup, which is what left this screen empty in 1.0.50.
            settings.setSupportMultipleWindows(false)
            // Present as a normal mobile Chrome browser (not an "; wv" WebView) so
            // Epic serves its standard mobile login page.
            settings.userAgentString =
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36"

            webViewClient = object : WebViewClient() {
                // The page currently being read. A new page load makes an older reader stop,
                // so an answer from the previous page is never taken for this one.
                private var token = 0
                private var startedAt = 0L
                private var finished = false

                private fun newPage() {
                    token += 1
                    startedAt = SystemClock.elapsedRealtime()
                    finished = false
                }

                /** Take a code that is in the URL itself, as `code_from_auth_url` does. */
                private fun codeInUrl(url: String?): Boolean {
                    val code = codeFromAuthUrl(url)
                    if (code.isNullOrBlank()) return false
                    takeCode(code)
                    return true
                }

                private fun takeCode(code: String?) {
                    if (captured || code.isNullOrBlank()) return
                    captured = true
                    finishing = true
                    banner = SignInWordsOnScreen.SIGNING_IN
                    showRetry = false
                    step("Epic sent the sign-in code. The app is signing in now.")
                    onCodeCaptured(code)
                }

                /**
                 * Every URL change lands here: a tap, a server redirect, a script redirect, or a
                 * history entry. FA11y inspects the navigated event, so this is what catches
                 * Fortnite's own redirect when no finished load of that address happens.
                 *
                 * Only a code in the address is acted on here. Asking for the code belongs to a
                 * page that has loaded: a sign-in page that is still redirecting must finish
                 * first, or a fresh browser would skip the page he has to sign in on.
                 */
                private fun notice(url: String?) {
                    if (captured || url.isNullOrBlank()) return
                    // Only the page path goes to the log: a sign-in URL can carry a code.
                    step("Epic page: ${pagePath(url)}")
                    codeInUrl(url)
                }

                /** One load of the reader: carry out what FA11y's code says to do next. */
                private fun ask(view: WebView, url: String, text: String, source: String) {
                    if (captured) return
                    scope.launch {
                        val answer = try {
                            withContext(Dispatchers.IO) {
                                AppBackend.readSignInPage(url, text, source)
                            }
                        } catch (e: Exception) {
                            step("The sign-in reader failed: ${e.message ?: "unknown reason"}")
                            banner = "The sign-in reader failed. Sign in again."
                            showRetry = true
                            return@launch
                        }
                        if (captured) return@launch
                        when (answer.action) {
                            "code" -> takeCode(answer.code)
                            "load" -> {
                                answer.message?.let { message ->
                                    banner = message
                                    step("Epic says: $message")
                                }
                                answer.url?.let { next ->
                                    step("Following Epic's next page: ${pagePath(next)}")
                                    view.loadUrl(next)
                                }
                            }
                            "stop" -> {
                                // Never leave him on Epic's reply: say why, and put the sign-in
                                // page back. The leave controls stay on screen.
                                banner = answer.message ?: SignInWordsOnScreen.WAITING
                                showRetry = true
                                step("Epic says this browser is not signed in to Fortnite.")
                                answer.url?.let { back ->
                                    step("Back to Epic's sign-in page: ${pagePath(back)}")
                                    view.loadUrl(back)
                                }
                            }
                            else -> {
                                if (banner == null) banner = SignInWordsOnScreen.WAITING
                            }
                        }
                    }
                }

                /**
                 * Read the finished page once, and on Epic's code page keep reading it for
                 * FA11y's eight seconds: the reply can be filled in after the page loads.
                 */
                private fun readPage(view: WebView, url: String, myToken: Int, codePage: Boolean) {
                    if (captured || myToken != token) return
                    if (SystemClock.elapsedRealtime() - startedAt > REDIRECT_WAIT_MS) {
                        // The wait ends here as well as on a finished page, so the
                        // progress bar can never run on with no word.
                        loading = false
                        if (codePage && !captured) {
                            banner = "Epic's answer could not be read. Sign in again to get a new code."
                            showRetry = true
                            step("Epic's answer could not be read within eight seconds.")
                        }
                        return
                    }
                    view.evaluateJavascript(JS_READ_PAGE) { raw ->
                        if (captured || myToken != token) return@evaluateJavascript
                        val page = runCatching {
                            val value = JSONTokener(raw).nextValue() as? String ?: return@runCatching null
                            JSONObject(value)
                        }.getOrNull()
                        if (page == null) {
                            if (codePage) step("Epic's page could not be read this time.")
                        } else {
                            val text = page.optString("t", "")
                            val source = page.optString("s", "")
                            step("Epic's page was read: ${readWords(text, source)}.")
                            ask(view, url, text, source)
                        }
                        if (codePage) {
                            view.postDelayed(
                                { readPage(view, url, myToken, codePage) },
                                READ_EVERY_MS
                            )
                        }
                    }
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    if (request?.isForMainFrame == true) notice(request.url?.toString())
                    // The WebView still loads it: this only reads the address on the way past.
                    return false
                }

                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    notice(url)
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    loading = true
                    newPage()
                    notice(url)
                    if (isRedirectEndpoint(url) && view != null) {
                        // FA11y's grace: read Epic's reply even if the page never reports that
                        // it finished loading.
                        val myToken = token
                        view.postDelayed({
                            if (!finished) readPage(view, url ?: "", myToken, true)
                        }, REDIRECT_LOADED_GRACE_MS)
                    }
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    loading = false
                    finished = true
                    step("Epic page loaded: ${pagePath(url)}")
                    if (captured) return
                    notice(url)
                    if (captured) return
                    // A loaded page is handed to FA11y's reader as text and as source; that is
                    // what asks for the code on a signed-in page and reads Epic's reply.
                    readPage(view, url ?: "", token, isRedirectEndpoint(url))
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) {
                        // A page that fails is said, and the wait ends: the loading
                        // bar used to run for ever, because only a finished page
                        // cleared it, and the failure reached the log alone.
                        loading = false
                        banner = SignInWordsOnScreen.PAGE_FAILED
                        showRetry = true
                        step("Epic's page did not load: ${error?.description ?: "unknown reason"}")
                    }
                }
            }
        }
    }

    // The code is traded for a token outside this screen: when that fails, say why here
    // instead of leaving "Signing in to Epic" on the screen. Only an answer to a code this
    // screen handed over counts: an older sentence, such as one from a launch that never
    // had a session, must not stop the page reader.
    LaunchedEffect(signInError) {
        if (signInError != null && finishing) {
            captured = true
            finishing = false
            showRetry = true
            banner = signInError
        }
    }

    suspend fun startSignIn() {
        step("Sign-in opened. Epic's page is loading.")
        loading = true
        val urls = try {
            withContext(Dispatchers.IO) { AppBackend.signInStart() }
        } catch (e: Exception) {
            step("The sign-in reader failed: ${e.message ?: "unknown reason"}")
            banner = "The app could not start the sign-in reader. Reinstall the app."
            showRetry = true
            loading = false
            return
        }
        if (urls.loginUrl.isBlank()) {
            step("The sign-in page address was empty.")
            banner = "Epic's sign-in page did not open. Check your connection, then try again."
            showRetry = true
            loading = false
            return
        }
        loginUrl = urls.loginUrl
        webView.loadUrl(urls.loginUrl)
    }

    LaunchedEffect(Unit) {
        // A recreated screen loads the page it already started, so a rotation
        // never throws away the WebView page or restarts the sign-in backend.
        if (loginUrl.isNotBlank()) {
            webView.loadUrl(loginUrl)
            return@LaunchedEffect
        }
        startSignIn()
    }

    DisposableEffect(Unit) {
        onDispose {
            // Never leave an Epic session behind for the next account or the next sign-in.
            clearLoginBrowserData()
            webView.destroy()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sign in to Epic") },
                navigationIcon = {
                    IconButton(onClick = { leave() }) {
                        Icon(Icons.Default.Close, contentDescription = SignInWordsOnScreen.LEAVE)
                    }
                },
                actions = {
                    // The steps log stays, for a report. It is copied, never drawn.
                    IconButton(onClick = {
                        val clipboard =
                            context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(
                            ClipData.newPlainText(
                                CopyLogWords.CLIP_LABEL,
                                steps.joinToString("\n")
                            )
                        )
                        Toast.makeText(context, CopyLogWords.COPIED, Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(
                            Icons.Default.ContentCopy,
                            contentDescription = SignInWordsOnScreen.COPY
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            banner?.let { message ->
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Assertive }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        if (showRetry) {
                            TextButton(onClick = {
                                banner = null
                                showRetry = false
                                finishing = false
                                captured = false
                                step("Starting the sign-in again.")
                                onRetry()
                                scope.launch {
                                    runCatching {
                                        withContext(Dispatchers.IO) { AppBackend.resetSignIn() }
                                    }
                                    if (loginUrl.isNotBlank()) {
                                        webView.loadUrl(loginUrl)
                                    } else {
                                        // The first start never gave a page address:
                                        // start the sign-in reader again and say
                                        // what happened if it fails.
                                        startSignIn()
                                    }
                                }
                            }) { Text("Sign in again") }
                        }
                    }
                }
            }
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { webView }
                )
                if (loading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            // One control under the page, always there: the way out.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { leave() },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .semantics { contentDescription = SignInWordsOnScreen.LEAVE }
                ) {
                    Text(SignInWordsOnScreen.LEAVE_TEXT)
                }
            }
        }
    }
}

/** Cookie removal used by the login cleanup, so a test can control when it completes. */
internal interface LoginCookieStore {
    fun removeAllCookies(onComplete: (Boolean) -> Unit)
    fun flush()
}

/** Web storage used by the login cleanup. */
internal interface LoginWebStorage {
    fun deleteAllData()
}

/**
 * Flush cookies and clear web storage only after asynchronous cookie removal finishes.
 *
 * The callback runs on the thread that delivers the cookie result, so the test can
 * check the call order and the thread.
 */
internal fun clearLoginBrowserData(cookies: LoginCookieStore, webStorage: LoginWebStorage) {
    cookies.removeAllCookies { _ ->
        cookies.flush()
        webStorage.deleteAllData()
    }
}

/** Clears the login WebView cookies and web storage on the main thread. */
private fun clearLoginBrowserData() {
    val cookies = CookieManager.getInstance()
    clearLoginBrowserData(
        object : LoginCookieStore {
            override fun removeAllCookies(onComplete: (Boolean) -> Unit) {
                cookies.removeAllCookies { value -> onComplete(value) }
            }

            override fun flush() {
                cookies.flush()
            }
        },
        object : LoginWebStorage {
            override fun deleteAllData() {
                WebStorage.getInstance().deleteAllData()
            }
        }
    )
}

/** Where a URL points, for the log: scheme and host and path, never the query. */
private fun pagePath(url: String?): String {
    if (url.isNullOrBlank()) return "?"
    val withoutScheme = url.substringAfter("://", url)
    return withoutScheme.substringBefore('?').substringBefore('#').take(72).ifEmpty { "?" }
}
