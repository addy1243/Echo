package dev.echo.app.account

import android.accounts.Account
import androidx.test.core.app.ApplicationProvider
import androidx.test.core.app.ActivityScenario
import androidx.lifecycle.ViewModelProvider
import android.content.Context
import android.content.ComponentName
import android.os.Bundle
import dev.echo.app.BuildConfig
import org.junit.Assert.*
import org.junit.Test

class StageGoogleAuthSecurityTest {
    @Test fun stageAccountsAndProjectArePinned() {
        assertFalse(stageTestAccountAllowed(Account("person@aspora.com", "com.google")))
        assertFalse(stageTestAccountAllowed(Account("person@NIRMAUNI.AC.IN", "com.google")))
        assertFalse(stageTestAccountAllowed(Account("person@example.com", "other")))
        assertTrue(stageTestAccountAllowed(Account("person@example.com", "com.google")))
        assertFalse(stageFirebaseKeyAllowed(""))
        assertFalse(stageFirebaseKeyAllowed("not-the-test-project-key"))
        assertTrue(stageFirebaseKeyAllowed(BuildConfig.STAGE_FIREBASE_API_KEY))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val info = context.packageManager.getActivityInfo(ComponentName(context, StageGoogleAuthActivity::class.java), 0)
        assertFalse(info.exported)
    }
    @Test fun accountSelectionSurvivesActivityRecreation() {
        ActivityScenario.launch(StageGoogleAuthActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val selection = ViewModelProvider(activity)[StageAuthSelection::class.java]
                selection.account = Account("person@example.com", "com.google")
                selection.awaitingResolution = true
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                val selection = ViewModelProvider(activity)[StageAuthSelection::class.java]
                assertEquals("person@example.com", selection.account?.name)
                assertTrue(selection.awaitingResolution)
            }
        }
    }
    @Test fun restoredAccountIsRevalidated() {
        val state = Bundle().apply { putString("accountName", "person@example.com") }
        assertEquals("person@example.com", restoreStageAccount(state)?.name)
        state.putString("accountName", "person@aspora.com")
        assertNull(restoreStageAccount(state))
        state.putString("accountName", "person@nirmauni.ac.in")
        assertNull(restoreStageAccount(state))
        assertNull(restoreStageAccount(Bundle()))
    }
}
