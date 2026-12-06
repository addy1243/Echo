package dev.echo.app.account

import android.content.Intent
import android.net.Uri
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.echo.app.EchoViewModel
import dev.echo.app.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class StageInviteIntentTest {
    private val link = "https://echo-social-stage-invite-72fd8f44e7d90e62.adarshpachat-personal.workers.dev/invite#token=${"A".repeat(43)}"
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test fun coldLaunchClearsHandledInviteData() {
        val activity = instrumentation.startActivitySync(inviteIntent()
            .putExtra(MainActivity.SKIP_TUTORIAL_EXTRA, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)) as MainActivity
        try {
            assertNull(activity.intent.data)
            val model = ViewModelProvider(activity)[EchoViewModel::class.java]
            assertTrue("Stage profile did not prefill the synthetic invite link", awaitInvitePrefill())
            assertNull(model.pendingStageInvite)
            assertFalse(model.requestedStageInviteProfile)
        } finally {
            activity.finish()
            instrumentation.waitForIdleSync()
        }
    }

    @Test fun newIntentCapturesInviteBeforeUiCanRedeemIt() {
        val launch = Intent(Intent.ACTION_MAIN).setClassName("dev.echo.music.stage", MainActivity::class.java.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        val activity = instrumentation.startActivitySync(launch) as MainActivity
        try {
            instrumentation.callActivityOnNewIntent(activity, inviteIntent())
            assertNull(activity.intent.data)
            assertTrue(ViewModelProvider(activity)[EchoViewModel::class.java].pendingStageInvite == link)
        } finally {
            activity.finish()
            instrumentation.waitForIdleSync()
        }
    }

    private fun inviteIntent() = Intent(Intent.ACTION_VIEW, Uri.parse(link)).setClassName(
        "dev.echo.music.stage", MainActivity::class.java.name,
    )

    private fun awaitInvitePrefill(): Boolean {
        val deadline = android.os.SystemClock.uptimeMillis() + 5_000
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync()
            val root = instrumentation.uiAutomation.rootInActiveWindow
            if (root != null) {
                val found = containsText(root, link)
                root.recycle()
                if (found) return true
            }
            android.os.SystemClock.sleep(100)
        }
        return false
    }

    private fun containsText(node: AccessibilityNodeInfo, expected: String): Boolean {
        if (node.text?.toString() == expected) return true
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val found = containsText(child, expected)
            child.recycle()
            if (found) return true
        }
        return false
    }
}



