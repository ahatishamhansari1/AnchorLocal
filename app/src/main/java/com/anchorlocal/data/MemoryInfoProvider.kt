package com.anchorlocal.data

import android.app.ActivityManager
import android.content.Context

data class DeviceMemorySnapshot(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val isLowMemory: Boolean,
)

interface MemoryInfoProvider {
    fun snapshot(): DeviceMemorySnapshot
}

class AndroidMemoryInfoProvider(
    context: Context,
) : MemoryInfoProvider {
    private val activityManager =
        context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    override fun snapshot(): DeviceMemorySnapshot {
        val info = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(info)
        return DeviceMemorySnapshot(
            totalRamMb = info.totalMem / BYTES_PER_MB,
            availableRamMb = info.availMem / BYTES_PER_MB,
            isLowMemory = info.lowMemory,
        )
    }

    private companion object {
        const val BYTES_PER_MB = 1024L * 1024L
    }
}
