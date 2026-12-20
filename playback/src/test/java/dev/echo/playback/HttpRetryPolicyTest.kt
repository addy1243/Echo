package dev.echo.playback

import org.junit.Assert.*
import org.junit.Test

class HttpRetryPolicyTest {
    @Test fun temporaryOutageBacksOffUntilPausedAndOnlyForOnlineAudio() {
        assertEquals(listOf(1L, 3L, 6L, 12L, 24L, 48L, 60L, 60L),
            (1..8).map { recoveryDelayMs(it, online = true, playWhenReady = true)?.div(1000) })
        assertNull(recoveryDelayMs(1, online = true, playWhenReady = false))
        assertNull(recoveryDelayMs(3, online = false, playWhenReady = true))
    }
    @Test fun temporaryResolutionFailureSurvivesTheSanitizedPlayerBoundary() {
        val cause = dev.echo.data.provider.YouTubeRequestException("temporary", retryable = true)
        val wrapped = Exception(SourceResolutionException.from(cause))
        assertFalse(wrapped.isTerminalSourceFailure())
        assertTrue(SourceResolutionException.from(dev.echo.data.provider.YouTubeRequestException("restricted")).isTerminalSourceFailure())
    }
    @Test fun sourceExtractionErrorsStayTerminalWhenWrappedByThePlayer() {
        assertTrue(Exception(SourceResolutionException("YouTube rate limited this request")).isTerminalSourceFailure())
        assertFalse(Exception("A temporary connection failure").isTerminalSourceFailure())
    }
    @Test fun rateLimitsAuthenticationAndMissingFilesRequireUserAction() {
        for (status in listOf(401, 403, 404, 408, 429)) {
            assertFalse("HTTP $status must not be retried automatically", isTransientHttpStatus(status))
        }
    }

    @Test fun onlyKnownServerErrorsAllowBoundedAutomaticRetry() {
        assertFalse(isTransientHttpStatus(null))
        assertFalse(isTransientHttpStatus(499))
        assertTrue(isTransientHttpStatus(500))
        assertTrue(isTransientHttpStatus(503))
        assertTrue(isTransientHttpStatus(599))
        assertFalse(isTransientHttpStatus(600))
    }
}
