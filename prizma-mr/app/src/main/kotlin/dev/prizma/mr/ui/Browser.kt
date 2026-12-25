package dev.prizma.mr.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.prizma.mr.R
import org.json.JSONObject

/** Браузер. Таких окон можно открыть несколько. */
class BrowserWindow(desk: Desk, private val start: String) : AppWindow(desk, "Браузер", 1280, 860, 1.15f, dpi = 280), TextTarget {
    private lateinit var web: WebView
    private lateinit var address: Field
    private lateinit var body: FrameLayout
    private lateinit var links: View
    private lateinit var progress: View
    private var custom: View? = null
    private var customDone: WebChromeClient.CustomViewCallback? = null
    private var desktop = false
    private var phoneAgent = ""

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    override fun build(ui: Ui): View = with(ui) {
        web = WebView(context)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            allowFileAccess = false
            allowContentAccess = false
            textZoom = prefs.textScale
            // Без пометки WebView сайты отдают те же страницы, что и обычному браузеру.
            phoneAgent = userAgentString.replace("; wv", "")
            userAgentString = phoneAgent
        }
        web.setBackgroundColor(Skin.INK)
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(v: WebView, url: String, icon: Bitmap?) { if (url.startsWith("http")) address.value = pretty(url); links.visibility = View.GONE }
            // Без фона страницы рисуют чёрный текст на том, что под ними.
            override fun onPageCommitVisible(v: WebView, url: String) = v.setBackgroundColor(if (url.startsWith("http")) -1 else Skin.INK)
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (!r.isForMainFrame) return
                val why = when (e.errorCode) { ERROR_HOST_LOOKUP, ERROR_CONNECT, ERROR_IO -> "Нет связи с сайтом. Проверь интернет или адрес."; ERROR_TIMEOUT -> "Сайт не отвечает."; else -> "Страница не открылась." }
                address.value = pretty(r.url.toString())
                v.loadDataWithBaseURL(r.url.toString(), "<meta name=viewport content='width=device-width'><body style='background:#12172A;color:#F2EFE8;font:20px sans-serif;display:grid;place-content:center;height:90vh;text-align:center'><p>$why<p><a style='color:#FFB454' href='${r.url}'>Попробовать ещё раз</a>", "text/html", "utf-8", null)
            }
            override fun doUpdateVisitedHistory(v: WebView, url: String, reload: Boolean) { address.value = pretty(url) }
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val s = r.url.scheme
                if (s == "http" || s == "https") return false
                // Ссылки в другие приложения из очков не открыть. Если у них есть запасной адрес, идём туда.
                val back = Regex("S\\.browser_fallback_url=([^;]+)").find(r.url.toString())?.groupValues?.get(1)?.let(Uri::decode)
                if (back != null && back.startsWith("http")) v.loadUrl(back) else stage.toast("Эта ссылка открывает другое приложение")
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(v: WebView, p: Int) {
                progress.visibility = if (p in 1..99) View.VISIBLE else View.INVISIBLE
                progress.pivotX = 0f
                progress.scaleX = p / 100f
            }
            override fun onPermissionRequest(r: PermissionRequest) = r.deny()
            override fun onShowCustomView(v: View, cb: CustomViewCallback) {
                custom = v; customDone = cb
                body.addView(v, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
                bar.visibility = View.GONE
            }
            override fun onHideCustomView() { custom?.let(body::removeView); custom = null; customDone = null; bar.visibility = View.VISIBLE }
        }
        // После нажатия смотрим, встал ли курсор в поле ввода, и показываем клавиатуру.
        web.setOnTouchListener { v, e -> if (e.actionMasked == MotionEvent.ACTION_UP) { v.requestFocus(); v.postDelayed(::checkField, 260) }; false }
        address = Field(ui, this@BrowserWindow, "Адрес или запрос", pretty(start), 2000) { go(it) }
        address.apply { layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f); minHeight = dp(46); textSize = 15f }
        bar = row(
            round(R.drawable.ic_back, 46) { if (custom != null) customDone?.onCustomViewHidden() else if (web.canGoBack()) web.goBack() },
            round(R.drawable.ic_forward, 46) { if (web.canGoForward()) web.goForward() },
            round(R.drawable.ic_reload, 46) { web.reload() },
            address,
            round(R.drawable.ic_star, 46) { bookmark() },
            round(R.drawable.ic_home, 46) { web.stopLoading(); address.value = ""; fillLinks(ui); links.visibility = View.VISIBLE },
            round(R.drawable.ic_phone, 46) { desktop = !desktop; web.settings.userAgentString = if (desktop) phoneAgent.replace(Regex("\\(Linux; Android[^)]*\\)"), "(X11; Linux x86_64)").replace(" Mobile", "") else phoneAgent; web.reload(); stage.toast(if (desktop) "Версия сайта для компьютера" else "Версия сайта для телефона", 1.6f) },
            round(R.drawable.ic_plus, 46) { desk.open(BrowserWindow(desk, "")) },
            gap = 8,
        ) { setBackgroundColor(Skin.INK); pad(12, 9) }
        progress = View(context).apply { setBackgroundColor(Skin.AMBER); layoutParams = LinearLayout.LayoutParams(Ui.MATCH, dp(3)); visibility = View.INVISIBLE }
        body = FrameLayout(context)
        body.addView(web, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        links = FrameLayout(context).apply { setBackgroundColor(Skin.INK) }
        body.addView(links, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        fillLinks(ui)
        if (start.isNotEmpty()) go(start)
        col(bar, progress, body.apply { layoutParams = LinearLayout.LayoutParams(Ui.MATCH, 0, 1f) }, gap = 0) { setBackgroundColor(Skin.INK) }
    }

    private lateinit var bar: LinearLayout

    private fun fillLinks(ui: Ui) = with(ui) {
        val box = links as FrameLayout
        box.removeAllViews()
        val saved = prefs.bookmarks.split('\n').filter { it.isNotEmpty() }
        val sites = listOf("YouTube" to "https://m.youtube.com", "Яндекс" to "https://ya.ru", "Google" to "https://www.google.com", "Википедия" to "https://ru.wikipedia.org", "VK Видео" to "https://vkvideo.ru", "Rutube" to "https://rutube.ru", "Карты" to "https://yandex.ru/maps", "Почта" to "https://mail.ru")
        fun card(t: String, u: String) = button(t, R.drawable.ic_web) { go(u) }
        val rows = sites.chunked(4).map { r -> row(*r.map { (t, u) -> card(t, u).weight() }.toTypedArray()) }.toMutableList<View>()
        if (saved.isNotEmpty()) {
            rows += text("Сохранённое", 15, Skin.MUTED)
            for (r in saved.takeLast(8).reversed().chunked(2)) rows += row(*r.map { u -> card(pretty(u).take(28), u).weight() }.toTypedArray())
        }
        box.addView(col(title("Куда пойдём?"), *rows.toTypedArray(), gap = 12) { pad(26, 26) })
    }

    fun go(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        val url = when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            ' ' !in t && Regex("^[^/]+\\.[^/.]{2,}(/.*)?$").matches(t) -> "https://$t"
            else -> "https://ya.ru/search/?text=" + Uri.encode(t)
        }
        links.visibility = View.GONE
        web.loadUrl(url)
    }

    private fun bookmark() {
        val u = web.url ?: return
        val all = prefs.bookmarks.split('\n').filter { it.isNotEmpty() }.toMutableList()
        val had = all.remove(u)
        if (!had) all += u
        prefs.bookmarks = all.takeLast(30).joinToString("\n")
        stage.toast(if (had) "Убрано из сохранённого" else "Сохранено", 1.4f)
    }

    private fun pretty(u: String) = u.removePrefix("https://").removePrefix("http://").removePrefix("www.").removeSuffix("/")

    private fun checkField() {
        if (surface == null) return
        web.evaluateJavascript("(function(){${ACTIVE}return e&&(e.isContentEditable||e.tagName=='TEXTAREA'||(e.tagName=='INPUT'&&!/^(button|submit|checkbox|radio|range|color|file|image|reset)$/.test(e.type)))?1:0})()") {
            if (it == "1") desk.keyboard.show(this, this)
        }
    }

    private fun js(body: String, arg: String = "") = web.evaluateJavascript("(function(t){${ACTIVE}if(!e)return 0;$body})(${JSONObject.quote(arg)})", null)

    override fun insert(s: String) = js("$SET if(e.isContentEditable)document.execCommand('insertText',false,t);else{var a=sel();put(e.value.slice(0,a[0])+t+e.value.slice(a[1]),a[0]+t.length,t)}", s)
    override fun backspace() = js("$SET if(e.isContentEditable)document.execCommand('delete');else{var a=sel();if(a[0]==a[1]&&a[0]>0)a[0]--;put(e.value.slice(0,a[0])+e.value.slice(a[1]),a[0],null)}")
    override fun left() = js("$SET var a=sel();try{e.setSelectionRange(a[0]-1,a[0]-1)}catch(x){}")
    override fun right() = js("$SET var a=sel();try{e.setSelectionRange(a[1]+1,a[1]+1)}catch(x){}")

    override fun enter() {
        web.requestFocus()
        for (a in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) web.dispatchKeyEvent(KeyEvent(a, KeyEvent.KEYCODE_ENTER))
        web.postDelayed(::hideIfLeft, 700)
    }

    private fun hideIfLeft() { if (surface != null) web.evaluateJavascript("(function(){${ACTIVE}return e&&('value' in e||e.isContentEditable)?1:0})()") { if (it != "1") desk.keyboard.hide() } }

    override val memo get() = "web" to if (links.visibility == View.VISIBLE) "" else web.url?.takeIf { it.startsWith("http") }.orEmpty()
    override fun onPause() = web.onPause()
    override fun onResume() = web.onResume()
    override fun closed() { web.stopLoading(); web.loadUrl("about:blank"); web.destroy() }

    private companion object {
        /** Активный элемент, в том числе внутри вложенных документов того же сайта. */
        const val ACTIVE = "var e=document.activeElement;try{while(e){if(e.shadowRoot&&e.shadowRoot.activeElement)e=e.shadowRoot.activeElement;else if(e.tagName=='IFRAME'&&e.contentDocument)e=e.contentDocument.activeElement;else break}}catch(x){}"
        /** Значение меняется так, как это делает сам браузер, иначе страницы на React ввод не замечают. */
        const val SET = "function sel(){var n=(e.value||'').length;try{return [e.selectionStart==null?n:e.selectionStart,e.selectionEnd==null?n:e.selectionEnd]}catch(x){return [n,n]}}" +
            "function put(v,c,d){var p=e.tagName=='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;Object.getOwnPropertyDescriptor(p,'value').set.call(e,v);try{e.setSelectionRange(c,c)}catch(x){}" +
            "e.dispatchEvent(new InputEvent('input',{bubbles:true,data:d,inputType:d==null?'deleteContentBackward':'insertText'}))}"
    }
}
