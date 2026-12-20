package dev.echo.app

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.widget.FrameLayout
import dev.echo.data.library.LibraryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Both Standby surfaces share one visible-only slideshow. Never owns a player. */
internal class IdleStandbyHost(
    context: Context,
    private val library: LibraryRepository,
    private val offline: dev.echo.data.offline.OfflineRepository,
    private val settings: StageStandbySettings,
    private val hidePlayback: () -> Unit = {},
) : FrameLayout(context) {
    private val display = IdleStandbyView(context)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private var job: Job? = null
    private var screenOff = false
    val privateMode: Boolean get() = screenOff || keyguard?.isKeyguardLocked != false
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOff = intent.action == Intent.ACTION_SCREEN_OFF
            if (privateMode) {
                clock()
                hidePlayback()
                stop()
            }
            if (isShown && windowVisibility == VISIBLE) start()
        }
    }

    override fun onAttachedToWindow() {
        screenOff = false
        super.onAttachedToWindow()
        context.registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
    }

    init {
        addView(display, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        clock()
    }

    private var canvasPage: EchoCanvas? = null

    private fun clock() {
        canvasPage?.close()
        canvasPage = null
        display.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO
        display.render(IdleStyle.CLOCK, settings.nightMode, null, "", "", settings.source)
    }

    private suspend fun showCanvas() {
        val document = try { readCanvas(context) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { return }
        if (style() != IdleStyle.CANVAS) return
        val page = EchoCanvas(this, settings.nightMode)
        canvasPage = page
        try {
            page.open(document)
            display.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        } catch (_: RuntimeException) {
            clock()
            return
        }
        if (canvasNeedsArtwork(document)) {
            page.launchArtwork { showArtwork(IdleStyle.CANVAS, page) }
        }
    }

    private fun style(): IdleStyle = when {
        privateMode || width == 0 || height == 0 -> IdleStyle.CLOCK
        width > height -> settings.landscape
        else -> settings.portrait
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) stop() else start()
    }

    private fun start() {
        if (job == null && !screenOff) {
            job = CoroutineScope(Dispatchers.Main.immediate).launch {
                flow {
                    while (currentCoroutineContext().isActive) {
                        emit(style())
                        delay(500)
                    }
                }.distinctUntilChanged().onEach { clock() }.collectLatest { style ->
                    when (style) {
                        IdleStyle.CLOCK -> Unit
                        IdleStyle.CANVAS -> showCanvas()
                        IdleStyle.WALLPAPER -> {
                            val photo = loadWallpaper(context)
                            if (photo != null && style() == style) {
                                display.render(style, settings.nightMode, photo, "", "", settings.source)
                            }
                        }
                        else -> showArtwork(style)
                    }
                }
            }
        }
    }

    private suspend fun showArtwork(style: IdleStyle, page: EchoCanvas? = null) {
        idleCovers(library, settings.source)
            .catch { emit(emptyList()) }
            .collectLatest { covers ->
                if (page == null) clock() else page.clearSong()
                val rotation = IdleRotation(covers.size, covers.count { it.source == IdleSource.FAVORITES })
                var shown: Int? = null
                while (currentCoroutineContext().isActive) {
                    val now = SystemClock.elapsedRealtime()
                    val index = rotation.next(now)
                    if (index == null || index == shown) {
                        val nextRetry = rotation.retryAt ?: break
                        delay((nextRetry - now).coerceAtLeast(1L))
                        continue
                    }
                    val cover = covers[index]
                    val bitmap = withTimeoutOrNull(5_000L) {
                        loadIdleCover(context, cover, offline.settings.value.offlineOnly)
                    }
                    currentCoroutineContext().ensureActive()
                    if (style() != style) break
                    if (bitmap == null) {
                        rotation.failed(index, SystemClock.elapsedRealtime())
                        continue
                    }
                    if (page != null) page.show(bitmap, cover, display.accent(bitmap))
                    else display.render(style, settings.nightMode, bitmap, cover.track.title, cover.track.artist, cover.source)
                    shown = index
                    delay(settings.rotationSeconds * 1_000L)
                }
            }
    }

    private fun stop() {
        job?.cancel()
        job = null
        clock()
    }

    override fun onDetachedFromWindow() {
        context.unregisterReceiver(screenReceiver)
        stop()
        super.onDetachedFromWindow()
    }
}
