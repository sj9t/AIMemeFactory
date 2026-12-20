package com.aimemefactory.data.ai

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import com.aimemefactory.domain.ai.DeviceMemoryStatus
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Pure JVM SHA-256 verification helper for GGUF model downloads.
 */
object ChecksumVerifier {
    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifySha256(file: File, expectedHex: String): Boolean {
        if (!file.exists() || !file.isFile) return false
        return computeSha256(file).equals(expectedHex.trim(), ignoreCase = true)
    }
}

/**
 * Inspects available device RAM and private internal storage for safe GGUF model lifecycle decisions.
 */
class DeviceResourceMonitor(
    private val context: Context,
) {
    val modelsDir: File
        get() = File(context.filesDir, "models").apply { mkdirs() }

    fun snapshot(): DeviceMemoryStatus {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val statFs = StatFs(modelsDir.absolutePath)
        val freeStorageBytes = statFs.availableBytes

        return DeviceMemoryStatus(
            availableRamMb = memInfo.availMem / (1024L * 1024L),
            totalRamMb = memInfo.totalMem / (1024L * 1024L),
            isLowMemorySystem = memInfo.lowMemory,
            availableStorageMb = freeStorageBytes / (1024L * 1024L),
        )
    }
}
