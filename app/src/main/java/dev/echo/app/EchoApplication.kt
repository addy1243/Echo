package dev.echo.app

import dev.echo.core.DeviceContext
import dev.echo.core.Diagnostics
import dev.echo.core.Step

import android.app.ActivityManager
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import dagger.hilt.android.HiltAndroidApp

internal fun Context.androidDeviceContext(): DeviceContext {
    val ram = runCatching {
        val info = ActivityManager.MemoryInfo()
        getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
        info.totalMem
    }.getOrNull()
    val exempt = runCatching {
        getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName)
    }.getOrNull()
    return DeviceContext(Build.MANUFACTURER, Build.MODEL, ram, exempt)
}

@HiltAndroidApp
class EchoApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.BUILD_TYPE != "release" || BuildConfig.DIAGNOSTICS_ENDPOINT.isEmpty()) return
        Diagnostics.install(noBackupFilesDir.resolve("diagnostics"), "android", BuildConfig.VERSION_NAME,
            Build.VERSION.SDK_INT, BuildConfig.DIAGNOSTICS_ENDPOINT) {
            androidDeviceContext()
        }
        // Playback can continue with no activity attached.
        if (Diagnostics.available) registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> Diagnostics.event(Step.SCREEN_OFF)
                    Intent.ACTION_SCREEN_ON -> Diagnostics.event(Step.SCREEN_ON)
                }
            }
        }, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        })
    }
}
