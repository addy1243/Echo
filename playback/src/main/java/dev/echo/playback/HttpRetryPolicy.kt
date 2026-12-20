package dev.echo.playback

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import dev.echo.data.provider.YouTubeRequestException
import java.io.IOException

internal class SourceResolutionException(message: String, val retryable: Boolean = false) : IOException(message) {
    companion object {
        fun from(error: Exception): SourceResolutionException {
            val provider = error as? YouTubeRequestException
            return SourceResolutionException(provider?.message
                ?: "Online audio could not be loaded. Check your connection, retry, or update Echo if this keeps happening.",
                retryable = provider?.retryable == true)
        }
    }
}

internal fun Throwable.isTerminalSourceFailure(): Boolean =
    resolutionFailure()?.retryable == false

internal fun Throwable.resolutionFailure(): SourceResolutionException? =
    generateSequence(this) { it.cause }.filterIsInstance<SourceResolutionException>().firstOrNull()

internal fun recoveryDelayMs(attempt: Int, online: Boolean, playWhenReady: Boolean): Long? =
    when {
        !playWhenReady -> null
        !online -> if (attempt > 2) null else attempt * 1_000L
        attempt == 1 -> 1_000L
        attempt == 2 -> 3_000L
        else -> minOf(60_000L, 6_000L shl (attempt - 3).coerceIn(0, 10))
    }

internal fun isTransientHttpStatus(status: Int?): Boolean = status != null && status in 500..599

@UnstableApi
internal fun Throwable.httpResponseError(): HttpDataSource.InvalidResponseCodeException? =
    generateSequence(this) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()

@UnstableApi
internal class EchoLoadErrorPolicy(private val cache: PlaybackSourceCache? = null) : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        if (loadErrorInfo.exception.resolutionFailure() != null) return C.TIME_UNSET
        // A manual prepare can reuse the same MediaSource long after a network handoff.
        cache?.invalidate()
        val http = loadErrorInfo.exception.httpResponseError()
        if (http != null && !isTransientHttpStatus(http.responseCode)) return C.TIME_UNSET
        return super.getRetryDelayMsFor(loadErrorInfo)
    }
}
