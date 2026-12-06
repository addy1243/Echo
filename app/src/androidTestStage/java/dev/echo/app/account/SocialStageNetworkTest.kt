package dev.echo.app.account

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialStageNetworkTest {
    @Test fun syntheticBobCanReadOwnStateThroughLoopback() = runBlocking {
        val response = SocialApiClient().getMe("stage-bob")
        assertTrue(response.has("setupEpoch"))
    }
}
