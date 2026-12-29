package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.ByteArrayOutputStream
import java.util.Locale

enum class MissionSubmissionStatus(val code: String, val displayLabel: String) {
    SUBMITTED("SUBMITTED", "Submitted"),
    PENDING("PENDING", "Pending Review"),
    APPROVED("APPROVED", "Approved"),
    REJECTED("REJECTED", "Rejected");

    companion object {
        fun fromCode(raw: String?): MissionSubmissionStatus {
            val clean = raw?.trim()?.uppercase(Locale.US).orEmpty()
            return entries.firstOrNull { it.code == clean } ?: SUBMITTED
        }
    }
}

object RewardMissionCodec {
    const val MAX_SCREENSHOTS = 2
    const val SETTING_GLOBAL_MISSIONS = "global_reward_missions"

    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    private val stringListType = Types.newParameterizedType(List::class.java, String::class.java)
    private val stringListAdapter = moshi.adapter<List<String>>(stringListType)

    private val missionListType = Types.newParameterizedType(List::class.java, RewardMission::class.java)
    private val missionListAdapter = moshi.adapter<List<RewardMission>>(missionListType)

    fun deterministicSubmissionId(missionId: String, username: String): String {
        val cleanMission = missionId.trim().replace(Regex("[^A-Za-z0-9_-]"), "_")
        val cleanUser = username.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9_.-]"), "_")
        return "MSUB_${cleanMission}_$cleanUser"
    }

    fun filterAvailableUnattemptedMissions(
        missions: List<RewardMission>,
        userSubmissions: List<RewardSubmission>
    ): List<RewardMission> {
        val attemptedIds = userSubmissions.asSequence()
            .map { it.missionId }
            .toSet()
        return missions.filter { it.isActive && it.missionId !in attemptedIds }
    }

    fun encodeScreenshots(screenshots: List<String>): String {
        val cleaned = screenshots.map { it.trim() }
            .filter { it.isNotBlank() }
            .take(MAX_SCREENSHOTS)
        return try {
            stringListAdapter.toJson(cleaned)
        } catch (_: Throwable) {
            "[]"
        }
    }

    fun decodeScreenshots(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            stringListAdapter.fromJson(json)
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?.take(MAX_SCREENSHOTS)
                ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun encodeMissions(missions: List<RewardMission>): String {
        return try {
            missionListAdapter.toJson(missions)
        } catch (_: Throwable) {
            "[]"
        }
    }

    fun decodeMissions(json: String?): List<RewardMission> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            missionListAdapter.fromJson(json) ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun decodeDataUrlToBytes(dataUrlOrBase64: String): ByteArray? {
        val clean = dataUrlOrBase64.trim()
        if (clean.isBlank()) return null
        val payload = clean.substringAfter("base64,", clean)
        return try {
            Base64.decode(payload, Base64.DEFAULT)
        } catch (_: Throwable) {
            null
        }
    }

    fun compressImageUriToDataUrl(
        context: Context,
        uri: Uri,
        maxDimensionPx: Int = 1080,
        targetMaxBytes: Int = 220_000
    ): String? {
        var bitmap: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            var sampleSize = 1
            while ((srcW / sampleSize) > maxDimensionPx * 2 || (srcH / sampleSize) > maxDimensionPx * 2) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return null

            val ratio = minOf(
                maxDimensionPx.toFloat() / bitmap.width.toFloat(),
                maxDimensionPx.toFloat() / bitmap.height.toFloat(),
                1f
            )
            val workingBitmap = if (ratio < 0.99f) {
                val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
                val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bitmap, targetW, targetH, true).also { scaled = it }
            } else {
                bitmap
            }

            val qualities = intArrayOf(82, 68, 54, 42, 30)
            var bestBytes: ByteArray? = null
            for (q in qualities) {
                val out = ByteArrayOutputStream()
                workingBitmap.compress(Bitmap.CompressFormat.JPEG, q, out)
                val candidate = out.toByteArray()
                bestBytes = candidate
                if (candidate.size <= targetMaxBytes) break
            }

            val finalBytes = bestBytes ?: return null
            val b64 = Base64.encodeToString(finalBytes, Base64.NO_WRAP)
            "data:image/jpeg;base64,$b64"
        } catch (_: Throwable) {
            null
        } finally {
            if (scaled != null && scaled !== bitmap && scaled?.isRecycled == false) {
                scaled?.recycle()
            }
            if (bitmap?.isRecycled == false) {
                bitmap?.recycle()
            }
        }
    }
}
