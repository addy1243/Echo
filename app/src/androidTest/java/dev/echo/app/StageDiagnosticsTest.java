package dev.echo.app;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import androidx.test.platform.app.InstrumentationRegistry;
import dev.echo.core.Area;
import dev.echo.core.DeviceCatalog;
import dev.echo.core.Diagnostics;
import dev.echo.core.ErrorReports;
import java.io.File;
import java.nio.file.Files;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Stage build only. Never install the global uploader or touch the user's consent. */
public class StageDiagnosticsTest {
    @Test public void stageBuildLocalDeviceReport() throws Exception {
        assumeTrue(BuildConfig.STAGING);
        assertTrue(BuildConfig.DIAGNOSTICS_ENDPOINT.isEmpty());
        assertFalse(Diagnostics.INSTANCE.getAvailable());
        Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File dir = Files.createTempDirectory(ctx.getCacheDir().toPath(), "stage-diagnostics-").toFile();
        ErrorReports reports = new ErrorReports(dir, "android", "0.0.0", Build.VERSION.SDK_INT,
            "https://diagnostics.invalid/v1/errors", () -> EchoApplicationKt.androidDeviceContext(ctx),
            () -> { throw new AssertionError("Stage must not upload"); });
        try {
            assertNull(reports.snapshot(Area.UI, null, 0, null));
            assertTrue(reports.consent(true));
            reports.capture(Area.UI, new IllegalStateException("Stage build only"), 0, null);
            String[] fields = new String(Files.readAllBytes(new File(dir, "pending").toPath()),
                java.nio.charset.StandardCharsets.US_ASCII).split("\\|", -1);
            assertEquals(14, fields.length);
            assertEquals("2", fields[0]);
            assertEquals("android", fields[1]);
            assertEquals(String.valueOf(Build.VERSION.SDK_INT), fields[3]);
            assertEquals(DeviceCatalog.INSTANCE.lookup(Build.MANUFACTURER, Build.MODEL),
                new kotlin.Pair<>(fields[10], fields[11]));
            ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
            ctx.getSystemService(ActivityManager.class).getMemoryInfo(memory);
            assertTrue(memory.totalMem > 0);
            long gib = memory.totalMem >>> 30;
            assertEquals(gib < 4 ? "UNDER_4_GIB" : gib < 8 ? "4_TO_8_GIB" : "8_PLUS_GIB", fields[12]);
            boolean exempt = ctx.getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(ctx.getPackageName());
            assertEquals(exempt ? "EXEMPT" : "NOT_EXEMPT", fields[13]);
        } finally {
            assertFalse(reports.consent(false));
            assertTrue(dir.delete());
        }
    }
}
