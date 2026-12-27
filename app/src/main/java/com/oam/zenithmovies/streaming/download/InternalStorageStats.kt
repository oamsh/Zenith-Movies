package com.oam.zenithmovies.streaming.download

import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.system.Os
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

data class InternalStorageStats(
    val totalBytes: Long,
    val availableBytes: Long,
    val consumedBytes: Long,
    val zenithDownloadsBytes: Long,
    val otherConsumedBytes: Long,
    val usedPercent: Int
)

/**
 * Computes accurate internal storage consumption and available space for the Downloads tab,
 * using Android's [StorageStatsManager] (matching Android System Settings) with [StatFs] fallback.
 */
object InternalStorageHelper {

    fun computeStatsFromRaw(
        totalBytes: Long,
        availableBytes: Long,
        zenithDownloadsBytes: Long
    ): InternalStorageStats {
        val safeTotal = totalBytes.coerceAtLeast(0L)
        val safeAvail = availableBytes.coerceIn(0L, safeTotal)
        val consumed = (safeTotal - safeAvail).coerceAtLeast(0L)
        val safeZenith = zenithDownloadsBytes.coerceIn(0L, consumed)
        val other = (consumed - safeZenith).coerceAtLeast(0L)
        val pct = if (safeTotal > 0L) {
            ((consumed * 100.0) / safeTotal).roundToInt().coerceIn(0, 100)
        } else {
            0
        }
        return InternalStorageStats(
            totalBytes = safeTotal,
            availableBytes = safeAvail,
            consumedBytes = consumed,
            zenithDownloadsBytes = safeZenith,
            otherConsumedBytes = other,
            usedPercent = pct
        )
    }

    fun readDeviceStorageStats(
        context: Context,
        downloadFolders: List<File>
    ): InternalStorageStats {
        val zenithBytes = computeDistinctFolderBytes(downloadFolders)
        val (totalBytes, availableBytes) = readRawPartitionBytes(context)
        return computeStatsFromRaw(
            totalBytes = totalBytes,
            availableBytes = availableBytes,
            zenithDownloadsBytes = zenithBytes
        )
    }

    private fun readRawPartitionBytes(context: Context): Pair<Long, Long> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ssmPair = runCatching {
                val ssm = context.getSystemService(StorageStatsManager::class.java) ?: return@runCatching null
                val total = ssm.getTotalBytes(StorageManager.UUID_DEFAULT)
                val free = ssm.getFreeBytes(StorageManager.UUID_DEFAULT)
                if (total > 0L) total to free.coerceIn(0L, total) else null
            }.getOrNull()
            if (ssmPair != null) return ssmPair
        }

        val stat = runCatching {
            StatFs(Environment.getDataDirectory().absolutePath)
        }.getOrNull() ?: return 0L to 0L

        val avail = stat.availableBytes.coerceAtLeast(0L)
        val used = (stat.totalBytes - stat.freeBytes).coerceAtLeast(0L)
        val consistentTotal = (used + avail).coerceAtLeast(stat.totalBytes)
        return consistentTotal to avail
    }

    internal fun computeDistinctFolderBytes(folders: List<File>): Long {
        val seenCanonicalPaths = HashSet<String>()
        var total = 0L

        fun walk(file: File) {
            val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
            if (file.isDirectory) {
                file.listFiles()?.forEach { child -> walk(child) }
            } else if (file.isFile && seenCanonicalPaths.add(canonical)) {
                total += physicalAllocatedBytes(file, canonical)
            }
        }

        folders.forEach { folder ->
            if (folder.exists() && folder.isDirectory) {
                walk(folder)
            }
        }
        return total
    }

    internal fun physicalAllocatedBytes(
        file: File,
        canonicalPath: String = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
    ): Long {
        val logicalSize = file.length().coerceAtLeast(0L)
        if (logicalSize == 0L) return 0L
        val allocated = try {
            Os.stat(canonicalPath).st_blocks * 512L
        } catch (_: Throwable) {
            return logicalSize
        }
        return when {
            allocated < 0L -> logicalSize
            allocated == 0L && logicalSize <= 4096L -> logicalSize
            else -> minOf(logicalSize, allocated)
        }
    }

    /**
     * Formats device storage using base-10 SI units (`1 GB = 10^9 B`) so numbers
     * match Android System Settings -> Storage accurately.
     */
    fun formatSiStorageBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L).toDouble()
        return when {
            b >= 1_000_000_000_000.0 -> String.format(Locale.US, "%.2f TB", b / 1_000_000_000_000.0)
            b >= 100_000_000_000.0 -> String.format(Locale.US, "%.0f GB", b / 1_000_000_000.0)
            b >= 1_000_000_000.0 -> String.format(Locale.US, "%.1f GB", b / 1_000_000_000.0)
            b >= 1_000_000.0 -> String.format(Locale.US, "%.0f MB", b / 1_000_000.0)
            b >= 1_000.0 -> String.format(Locale.US, "%.0f KB", b / 1_000.0)
            else -> "${bytes.coerceAtLeast(0L)} B"
        }
    }
}
