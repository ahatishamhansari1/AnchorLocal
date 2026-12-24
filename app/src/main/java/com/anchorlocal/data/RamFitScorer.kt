package com.anchorlocal.data

import com.anchorlocal.AppConfig
import kotlin.math.roundToLong

enum class RamFitRating(val label: String) {
    OPTIMAL("Optimal"),
    TIGHT("Tight Fit"),
    UNSUPPORTED("May OOM"),
}

data class RamFitAssessment(
    val rating: RamFitRating,
    val estimatedRamMb: Long,
    val headroomMb: Long,
    val summary: String,
)

/**
 * Deterministic device RAM compatibility scorer inspired by curated edge-LLM catalogs.
 * Never loads native runtimes; evaluates fit strictly from model metadata and device RAM.
 */
object RamFitScorer {
    private const val BYTES_PER_MB = 1024.0 * 1024.0
    private const val WEIGHT_OVERHEAD_FACTOR = 1.28
    private const val IMPORTED_KV_OVERHEAD_MB = 384L

    fun estimateRamMbFromFileSize(sizeBytes: Long): Long {
        if (sizeBytes <= 0L) return IMPORTED_KV_OVERHEAD_MB
        val fileMb = sizeBytes / BYTES_PER_MB
        return (fileMb * WEIGHT_OVERHEAD_FACTOR).roundToLong() + IMPORTED_KV_OVERHEAD_MB
    }

    fun score(
        estimatedRamMb: Long,
        recommendedMinRamMb: Long,
        memory: DeviceMemorySnapshot,
        safetyReserveMb: Long = AppConfig.RAM_SAFETY_RESERVE_MB,
        tightMarginMb: Long = AppConfig.RAM_TIGHT_MARGIN_MB,
    ): RamFitAssessment {
        val totalHeadroomMb = memory.totalRamMb - estimatedRamMb - safetyReserveMb
        val availableHeadroomMb = memory.availableRamMb - estimatedRamMb
        val meetsMinTotal = memory.totalRamMb >= recommendedMinRamMb

        return when {
            memory.isLowMemory || totalHeadroomMb < 0L -> {
                RamFitAssessment(
                    rating = RamFitRating.UNSUPPORTED,
                    estimatedRamMb = estimatedRamMb,
                    headroomMb = availableHeadroomMb,
                    summary = "Needs ~${estimatedRamMb} MB; exceeds safe headroom on ${memory.totalRamMb} MB RAM.",
                )
            }
            !meetsMinTotal || totalHeadroomMb < tightMarginMb || availableHeadroomMb < 256L -> {
                RamFitAssessment(
                    rating = RamFitRating.TIGHT,
                    estimatedRamMb = estimatedRamMb,
                    headroomMb = availableHeadroomMb,
                    summary = "Fits tightly (~${estimatedRamMb} MB est., ${memory.availableRamMb} MB free). Close heavy apps first.",
                )
            }
            else -> {
                RamFitAssessment(
                    rating = RamFitRating.OPTIMAL,
                    estimatedRamMb = estimatedRamMb,
                    headroomMb = availableHeadroomMb,
                    summary = "Good fit (~${estimatedRamMb} MB est. on ${memory.totalRamMb} MB RAM).",
                )
            }
        }
    }
}
