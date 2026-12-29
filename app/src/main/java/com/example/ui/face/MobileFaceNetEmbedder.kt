package com.example.ui.face

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.LiteRtException
import com.google.ai.edge.litert.TensorBuffer
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceLandmark
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.util.concurrent.Executors
import kotlin.math.atan2
import kotlin.math.max

/**
 * On-device MobileFaceNet embedding extractor using the LiteRT CompiledModel API.
 *
 * Model contract (`app/src/main/assets/mobilefacenet.tflite`):
 * - Input:  [1, 112, 112, 3] Float32, RGB normalized with (channel - 128) / 128
 * - Output: [1, 192] Float32 embedding vector (L2-normalized before returning)
 *
 * All model creation, inference, and cleanup execute on one confined background thread.
 */
class MobileFaceNetEmbedder private constructor(
    private val environment: Environment,
    private val model: CompiledModel,
    private val inputBuffers: List<TensorBuffer>,
    private val outputBuffers: List<TensorBuffer>,
    private val dispatcherExecutor: java.util.concurrent.ExecutorService,
    private val dispatcher: kotlinx.coroutines.ExecutorCoroutineDispatcher,
    val activeAccelerator: Accelerator
) : Closeable {

    private var closed = false

    suspend fun extractEmbedding(face: Face, frameBitmap: Bitmap): FloatArray? {
        if (frameBitmap.isRecycled) return null
        val aligned = cropAndAlignFace(frameBitmap, face) ?: return null
        val inputFloats = try {
            preprocessBitmapToFloatRgb(aligned)
        } finally {
            if (!aligned.isRecycled) aligned.recycle()
        }

        return withContext(dispatcher) {
            if (closed) return@withContext null
            try {
                inputBuffers[0].writeFloat(inputFloats)
                model.run(inputBuffers, outputBuffers)
                val raw = outputBuffers[0].readFloat()
                if (raw.size != EMBEDDING_SIZE) {
                    Log.w(TAG, "Unexpected embedding size: ${raw.size} (expected $EMBEDDING_SIZE)")
                    return@withContext null
                }
                val normalized = FaceSignatureCodec.normalize(raw)
                if (normalized.all { it == 0f }) null else normalized
            } catch (e: Exception) {
                Log.w(TAG, "MobileFaceNet inference failed: ${e.message}")
                null
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching {
            dispatcherExecutor.execute {
                for (buf in inputBuffers) runCatching { buf.close() }
                for (buf in outputBuffers) runCatching { buf.close() }
                runCatching { model.close() }
                runCatching { environment.close() }
                runCatching { dispatcher.close() }
                runCatching { dispatcherExecutor.shutdown() }
            }
        }.onFailure {
            for (buf in inputBuffers) runCatching { buf.close() }
            for (buf in outputBuffers) runCatching { buf.close() }
            runCatching { model.close() }
            runCatching { environment.close() }
            runCatching { dispatcher.close() }
            runCatching { dispatcherExecutor.shutdown() }
        }
    }

    companion object {
        private const val TAG = "MobileFaceNet"
        const val MODEL_ASSET_NAME = "mobilefacenet.tflite"
        const val INPUT_SIZE = 112
        const val EMBEDDING_SIZE = 192
        private const val MEAN = 128f
        private const val STD = 128f

        suspend fun create(context: Context): Result<MobileFaceNetEmbedder> {
            val executor = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "zelox-mobilefacenet").apply { isDaemon = true }
            }
            val dispatcher = executor.asCoroutineDispatcher()
            return withContext(dispatcher) {
                runCatching {
                    val env = Environment.create()
                    val (model, accelerator) = try {
                        CompiledModel.create(
                            context.applicationContext.assets,
                            MODEL_ASSET_NAME,
                            CompiledModel.Options(Accelerator.GPU, Accelerator.CPU),
                            env
                        ) to Accelerator.GPU
                    } catch (gpuError: LiteRtException) {
                        Log.w(TAG, "GPU delegate unavailable, falling back to CPU: ${gpuError.message}")
                        try {
                            CompiledModel.create(
                                context.applicationContext.assets,
                                MODEL_ASSET_NAME,
                                CompiledModel.Options(Accelerator.CPU),
                                env
                            ) to Accelerator.CPU
                        } catch (cpuError: Exception) {
                            runCatching { env.close() }
                            throw cpuError
                        }
                    }

                    val inputs = model.createInputBuffers()
                    val outputs = model.createOutputBuffers()
                    try {
                        // Warm up once so first real camera frame does not stall
                        val warmup = FloatArray(INPUT_SIZE * INPUT_SIZE * 3)
                        inputs[0].writeFloat(warmup)
                        model.run(inputs, outputs)
                        outputs[0].readFloat()
                    } catch (e: Exception) {
                        for (b in inputs) runCatching { b.close() }
                        for (b in outputs) runCatching { b.close() }
                        runCatching { model.close() }
                        runCatching { env.close() }
                        throw e
                    }

                    MobileFaceNetEmbedder(
                        environment = env,
                        model = model,
                        inputBuffers = inputs,
                        outputBuffers = outputs,
                        dispatcherExecutor = executor,
                        dispatcher = dispatcher,
                        activeAccelerator = accelerator
                    )
                }.onFailure { err ->
                    Log.e(TAG, "Failed to initialize MobileFaceNet: ${err.message}")
                    runCatching { dispatcher.close() }
                    runCatching { executor.shutdown() }
                }
            }
        }

        private fun cropAndAlignFace(source: Bitmap, face: Face): Bitmap? {
            return runCatching {
                val box: Rect = face.boundingBox
                val side = max(box.width(), box.height()).toFloat().coerceAtLeast(32f)
                val paddedSide = side * 1.18f
                val cx = box.exactCenterX()
                val cy = box.exactCenterY()

                val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
                val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
                val angleDeg = if (leftEye != null && rightEye != null) {
                    Math.toDegrees(
                        atan2(
                            (rightEye.y - leftEye.y).toDouble(),
                            (rightEye.x - leftEye.x).toDouble()
                        )
                    ).toFloat().coerceIn(-35f, 35f)
                } else {
                    0f
                }

                val out = Bitmap.createBitmap(INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(out)
                val matrix = Matrix().apply {
                    postTranslate(-cx, -cy)
                    if (angleDeg != 0f) postRotate(-angleDeg)
                    val scale = INPUT_SIZE.toFloat() / paddedSide
                    postScale(scale, scale)
                    postTranslate(INPUT_SIZE / 2f, INPUT_SIZE / 2f)
                }
                canvas.drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
                out
            }.getOrNull()
        }

        private fun preprocessBitmapToFloatRgb(bitmap: Bitmap): FloatArray {
            val readable = if (bitmap.config == Bitmap.Config.HARDWARE) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                bitmap
            }
            val scaled = if (readable.width == INPUT_SIZE && readable.height == INPUT_SIZE) {
                readable
            } else {
                Bitmap.createScaledBitmap(readable, INPUT_SIZE, INPUT_SIZE, true)
            }
            return try {
                val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
                scaled.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
                val out = FloatArray(INPUT_SIZE * INPUT_SIZE * 3)
                for (i in pixels.indices) {
                    val p = pixels[i]
                    out[i * 3] = (((p shr 16) and 0xFF) - MEAN) / STD
                    out[i * 3 + 1] = (((p shr 8) and 0xFF) - MEAN) / STD
                    out[i * 3 + 2] = ((p and 0xFF) - MEAN) / STD
                }
                out
            } finally {
                if (scaled !== readable && !scaled.isRecycled) scaled.recycle()
                if (readable !== bitmap && !readable.isRecycled) readable.recycle()
            }
        }
    }
}
