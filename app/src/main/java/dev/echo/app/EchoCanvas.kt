package dev.echo.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.BatteryManager
import android.text.format.DateFormat
import android.util.Base64
import android.view.View
import android.webkit.*
import android.widget.FrameLayout
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date

/** A new, non-interactive document per session. No script or URL is accepted from the author. */
internal class EchoCanvas(private val host: FrameLayout, private val night: Boolean) {
    private val context = host.context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var browser: WebView? = null
    private var ready = false
    private var song = JSONObject()
    private var lastMinute = -1L
    private val tint = View(context).apply { setBackgroundColor(0x99200800.toInt()) }

    @Suppress("SetJavaScriptEnabled")
    fun open(document: String) {
        val encoded = Base64.encodeToString(document.toByteArray(), Base64.NO_WRAP)
        val pageUrl = "data:text/html;base64,$encoded"
        val web = WebView(context)
        browser = web
        web.apply {
            setBackgroundColor(Color.BLACK)
            isFocusable = false
            isFocusableInTouchMode = false
            isLongClickable = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            settings.apply {
                allowFileAccess = false
                allowContentAccess = false
                blockNetworkLoads = true
                domStorageEnabled = false
                cacheMode = WebSettings.LOAD_NO_CACHE
                // Only host evaluateJavascript calls update textContent. Page scripts are blocked by CSP.
                javaScriptEnabled = true
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val url = request.url.toString()
                    if (request.isForMainFrame && url == pageUrl) return null
                    if (!request.isForMainFrame && url.startsWith("data:image/jpeg;base64,")) return null
                    return WebResourceResponse("text/plain", "utf-8", null)
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) view.post { close() }
                }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    close()
                    return true
                }
                override fun onPageFinished(view: WebView, url: String) {
                    if (browser !== view || ready) return
                    ready = true
                    update(song)
                    scope.launch {
                        while (isActive) {
                            tick()
                            delay(15_000L.coerceAtMost(60_000L - System.currentTimeMillis() % 60_000L))
                        }
                    }
                }
            }
        }
        host.addView(web, -1, -1)
        if (night) host.addView(tint, -1, -1)
        web.loadData(encoded, "text/html", "base64")
    }

    private fun tick() {
        val now = Date()
        val locale = context.resources.configuration.locales[0]
        val battery = context.getSystemService(BatteryManager::class.java)
        val percent = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val fields = JSONObject().put("battery", if (percent in 0..100) "$percent%" else "")
            .put("charging", if (battery?.isCharging == true) "Charging" else "")
        if (now.time / 60000L != lastMinute) {
            lastMinute = now.time / 60000L
            fields.put("time", DateFormat.getTimeFormat(context).format(now))
            fields.put("date", SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEMMMd"), locale).format(now))
        }
        update(fields)
    }

    private fun update(fields: JSONObject) {
        if (!ready) return
        // JSON is base64 data, never JavaScript source. The only image is a locally encoded JPEG.
        val data = Base64.encodeToString(fields.toString().toByteArray(), Base64.NO_WRAP)
        browser?.evaluateJavascript("""(()=>{
          const d=JSON.parse(new TextDecoder().decode(Uint8Array.from(atob('$data'),c=>c.charCodeAt(0))));
          document.querySelectorAll('[data-echo]').forEach(el=>{
            const key=el.dataset.echo;if(!(key in d))return;
            if(key==='artwork'){el.hidden=!d.artwork;if(d.artwork)el.src=d.artwork;else el.removeAttribute('src')}
            else el.textContent=d[key];
          });
          if(d.accent)document.documentElement.style.setProperty('--accent',d.accent);
        })()""", null)
    }

    // Renderer failure closes this scope without necessarily changing the host's style.
    fun launchArtwork(collect: suspend () -> Unit): Job = scope.launch { collect() }

    fun clearSong() {
        song = JSONObject().put("title", "").put("artist", "").put("artwork", "").put("accent", "#ffcfaa")
        update(song)
    }

    suspend fun show(bitmap: Bitmap, cover: IdleCover, accent: Int) {
        val data = withContext(Dispatchers.Default) {
            val bytes = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 82, bytes)
            Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
        }
        song = JSONObject().put("title", cover.track.title.take(300)).put("artist", cover.track.artist.take(300))
            .put("accent", "#%06x".format(accent and 0xffffff)).put("artwork", "data:image/jpeg;base64,$data")
        update(song)
    }

    fun close() {
        scope.cancel()
        ready = false
        val view = browser ?: return
        browser = null
        view.visibility = View.GONE
        host.removeView(view)
        host.removeView(tint)
        host.getChildAt(0)?.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        view.destroy()
    }
}
