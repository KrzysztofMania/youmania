package pl.krzysztofmania.youmania

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.progressindicator.LinearProgressIndicator

class MainActivity : AppCompatActivity() {

    companion object {
        const val HOST = "krzysztofmania.playit.plus"
        const val BASE = "https://$HOST"
        const val HOME = "$BASE/YouMania/"

        // Ukrywa układ desktopowy (górny pasek, lewe i prawe menu) – nawigację
        // zastępuje natywny pasek na dole ekranu.
        private const val INJECT_JS = """
            (function(){
              if (document.getElementById('ym-app-css')) return;
              var s = document.createElement('style');
              s.id = 'ym-app-css';
              s.textContent =
                '.topbar,.sidebar,.rightbar{display:none!important}' +
                '.layout{display:block!important;max-width:100%!important;padding:10px 10px 28px!important}' +
                'body{-webkit-tap-highlight-color:transparent}';
              document.head.appendChild(s);
            })();
        """
    }

    private lateinit var webView: WebView
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var progress: LinearProgressIndicator
    private lateinit var bottomNav: BottomNavigationView

    private var syncingTab = false
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    private val fileLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            fileCallback?.onReceiveValue(
                WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            )
            fileCallback = null
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.inflateMenu(R.menu.top_bar)
        toolbar.setOnMenuItemClickListener { onTopAction(it) }

        webView = findViewById(R.id.webview)
        swipe = findViewById(R.id.swipe)
        progress = findViewById(R.id.progress)
        bottomNav = findViewById(R.id.bottom_nav)

        setupWebView()
        setupBottomNav()
        swipe.setColorSchemeResources(R.color.ym_blue)
        swipe.setProgressBackgroundColorSchemeResource(R.color.ym_panel)
        swipe.setOnRefreshListener { webView.reload() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })

        if (savedInstanceState != null) webView.restoreState(savedInstanceState)
        else webView.loadUrl(intent?.data?.toString() ?: HOME)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.data?.let { webView.loadUrl(it.toString()) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush() // zapis sesji logowania
        webView.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    // ---------- Nawigacja ----------

    private fun setupBottomNav() {
        bottomNav.setOnItemSelectedListener { item ->
            if (syncingTab) return@setOnItemSelectedListener true
            when (item.itemId) {
                R.id.nav_home -> webView.loadUrl(HOME)
                R.id.nav_groups -> webView.loadUrl("$HOME?view=groups")
                R.id.nav_add -> openComposer()
                R.id.nav_messages -> webView.loadUrl("$HOME?view=messages")
                R.id.nav_profile -> webView.loadUrl("$HOME?view=profile")
            }
            true
        }
        bottomNav.setOnItemReselectedListener { item ->
            when (item.itemId) {
                R.id.nav_add -> openComposer()
                else -> {
                    if (webView.scrollY > 0) webView.scrollTo(0, 0) else webView.reload()
                }
            }
        }
    }

    private fun openComposer() {
        val uri = Uri.parse(webView.url ?: "")
        val onHome = uri.host == HOST && uri.getQueryParameter("view") == null &&
            (uri.path ?: "").trimEnd('/').equals("/YouMania", ignoreCase = true)
        if (onHome) {
            webView.evaluateJavascript(
                "location.hash='#composer';" +
                    "var c=document.getElementById('composer');" +
                    "if(c){c.scrollIntoView({behavior:'smooth',block:'center'});}", null
            )
        } else {
            webView.loadUrl("$HOME#composer")
        }
    }

    private fun onTopAction(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_people -> webView.loadUrl("$HOME?view=people")
            R.id.action_notifications -> webView.loadUrl("$HOME?view=notifications")
        }
        return true
    }

    /** Podświetla właściwą zakładkę na podstawie aktualnego adresu strony. */
    private fun syncTab(url: String?) {
        val uri = Uri.parse(url ?: return)
        if (uri.host != HOST) return
        val path = (uri.path ?: "").lowercase()
        val view = uri.getQueryParameter("view")
        val id = when {
            uri.fragment == "composer" -> R.id.nav_add
            view == "groups" || view == "group" -> R.id.nav_groups
            view == "messages" -> R.id.nav_messages
            view == "profile" || path.startsWith("/youmania/profil") -> R.id.nav_profile
            path.startsWith("/youmania") && view == null -> R.id.nav_home
            else -> return
        }
        if (bottomNav.selectedItemId != id) {
            syncingTab = true
            bottomNav.selectedItemId = id
            syncingTab = false
        }
        // Przeciąganie w dół odświeża stronę – poza czatem, gdzie przeszkadza w przewijaniu
        swipe.isEnabled = view != "messages"
    }

    // ---------- WebView ----------

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, false)
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
            allowFileAccess = false
            allowContentAccess = true
            setSupportZoom(false)
            builtInZoomControls = false
            userAgentString = userAgentString + " YouManiaApp/1.0"
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView, request: WebResourceRequest
            ): Boolean {
                val uri = request.url
                if (uri.host == HOST) return false
                // Linki zewnętrzne otwieramy w przeglądarce / innej aplikacji
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                } catch (_: Exception) { }
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                progress.visibility = android.view.View.VISIBLE
                syncTab(url)
            }

            override fun onPageCommitVisible(view: WebView, url: String?) {
                view.evaluateJavascript(INJECT_JS, null)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                view.evaluateJavascript(INJECT_JS, null)
                progress.visibility = android.view.View.GONE
                swipe.isRefreshing = false
                syncTab(url)
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                syncTab(url)
                view.evaluateJavascript(INJECT_JS, null)
            }

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest, error: WebResourceError
            ) {
                if (!request.isForMainFrame) return
                swipe.isRefreshing = false
                progress.visibility = android.view.View.GONE
                view.loadDataWithBaseURL(
                    BASE,
                    """<html><head><meta name="viewport" content="width=device-width,initial-scale=1"></head>
                    <body style="margin:0;background:#090e1b;color:#edf3ff;font-family:sans-serif;
                    display:flex;flex-direction:column;align-items:center;justify-content:center;
                    height:100vh;text-align:center;padding:24px;box-sizing:border-box">
                    <h2>Brak połączenia</h2>
                    <p style="color:#9aa9c2">Nie udało się połączyć z YouManią.<br>Sprawdź internet i spróbuj ponownie.</p>
                    <a href="$HOME" style="margin-top:14px;padding:12px 26px;border-radius:12px;
                    background:#4285f4;color:#fff;text-decoration:none;font-weight:700">Spróbuj ponownie</a>
                    </body></html>""",
                    "text/html", "UTF-8", null
                )
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.setProgressCompat(newProgress, true)
            }

            // Wybór zdjęć / filmów do postów, relacji, awatarów i logo grup
            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = filePathCallback
                return try {
                    fileLauncher.launch(fileChooserParams.createIntent())
                    true
                } catch (_: Exception) {
                    fileCallback = null
                    false
                }
            }
        }
    }
}
