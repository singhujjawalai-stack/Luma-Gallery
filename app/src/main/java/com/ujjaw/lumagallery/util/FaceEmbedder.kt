package com.ujjaw.lumagallery.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * On-device face identity embeddings.
 *
 * The bundled model is Google's MediaPipe MobileFaceNet (192-d, Apache-2.0).
 * It expects a 112x112 crop that is rotated so the eyes are level, scaled so the
 * eye distance is constant, and centred slightly below the eyes — the same
 * canonical alignment the model was trained on.
 *
 * The output is L2-normalised, so identity similarity is just a dot product
 * (cosine similarity): ~1.0 for the same face, much lower for different people.
 *
 * Everything runs locally; no photo or vector ever leaves the phone.
 */
class FaceEmbedder(context: Context) : Closeable {

    private val interpreter: Interpreter
    private val side: Int
    private val dim: Int
    private val input: ByteBuffer
    private val output: Array<FloatArray>
    private val crop: Bitmap
    private val pixels: IntArray
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    init {
        val opts = Interpreter.Options().apply { setNumThreads(4) }
        interpreter = try {
            // Memory-map straight from the APK asset: no full copy of the model
            // into the heap on every worker start. The APK bundles the .tflite
            // uncompressed (noCompress) precisely so this works.
            context.assets.openFd(MODEL).use { fd ->
                val mapped = java.io.FileInputStream(fd.fileDescriptor).channel
                    .map(java.nio.channels.FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length)
                Interpreter(mapped, opts)
            }
        } catch (e: Exception) {
            val model = context.assets.open(MODEL).use { it.readBytes() }
            val mapped = ByteBuffer.allocateDirect(model.size).order(ByteOrder.nativeOrder())
            mapped.put(model)
            mapped.rewind()
            Interpreter(mapped, opts)
        }
        val inShape = interpreter.getInputTensor(0).shape()
        side = inShape[1]
        val outShape = interpreter.getOutputTensor(0).shape()
        dim = outShape[outShape.size - 1]

        input = ByteBuffer.allocateDirect(4 * side * side * 3).order(ByteOrder.nativeOrder())
        output = Array(1) { FloatArray(dim) }
        crop = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        pixels = IntArray(side * side)

        android.util.Log.d("FaceEmbedder", "ready: in=${inShape.toList()} out=${outShape.toList()}")
    }

    /**
     * Identity vector for one detected face, or null when the face is too small
     * or has no usable eye landmarks.
     */
    fun embed(
        src: Bitmap,
        left: PointF?,
        right: PointF?
    ): FloatArray? {
        if (src.isRecycled || left == null || right == null) return null
        // Use image-space left/right so the crop is always upright.
        val a = if (left.x <= right.x) left else right
        val b = if (left.x <= right.x) right else left

        val dx = b.x - a.x
        val dy = b.y - a.y
        val eyeDist = hypot(dx, dy)
        if (eyeDist < 8f) return null

        val theta = atan2(dy, dx)
        val size = eyeDist * 2.5f
        val midX = (a.x + b.x) / 2f
        val midY = (a.y + b.y) / 2f
        val ct = cos(theta)
        val st = sin(theta)
        // Centre a little below the eyes, as the model was trained.
        val offsetY = size * 0.15f
        val cx = midX - offsetY * st
        val cy = midY + offsetY * ct

        try {
            val canvas = Canvas(crop)
            canvas.drawColor(Color.BLACK)
            canvas.save()
            canvas.translate(side / 2f, side / 2f)
            canvas.rotate((-theta * 180.0 / PI).toFloat())
            canvas.scale(side / size, side / size)
            canvas.translate(-cx, -cy)
            canvas.drawBitmap(src, 0f, 0f, paint)
            canvas.restore()

            crop.getPixels(pixels, 0, side, 0, 0, side, side)
        } catch (e: Exception) {
            return null
        }

        input.rewind()
        for (p in pixels) {
            input.putFloat((((p shr 16) and 0xFF) - 127.5f) / 127.5f)
            input.putFloat((((p shr 8) and 0xFF) - 127.5f) / 127.5f)
            input.putFloat(((p and 0xFF) - 127.5f) / 127.5f)
        }
        input.rewind()

        return try {
            interpreter.run(input, output)
            normalize(output[0].copyOf())
        } catch (e: Exception) {
            null
        }
    }

    override fun close() {
        try {
            interpreter.close()
        } catch (_: Exception) {
        }
        if (!crop.isRecycled) crop.recycle()
    }

    companion object {
        const val MODEL = "mobilefacenet.tflite"
    }
}

// ---------------------------------------------------------------------------
// Vector helpers (all vectors are L2-normalised)
// ---------------------------------------------------------------------------

fun normalize(v: FloatArray): FloatArray {
    var sum = 0f
    for (x in v) sum += x * x
    val n = sqrt(sum)
    if (n <= 0f) return v
    for (i in v.indices) v[i] /= n
    return v
}

/** Cosine similarity; both inputs are already normalised. */
fun similarity(a: FloatArray, b: FloatArray): Float {
    if (a.size != b.size) return -1f
    var dot = 0f
    for (i in a.indices) dot += a[i] * b[i]
    return dot
}

fun FloatArray.toBytes(): ByteArray {
    val bb = ByteBuffer.allocate(size * 4).order(ByteOrder.LITTLE_ENDIAN)
    for (x in this) bb.putFloat(x)
    return bb.array()
}

fun ByteArray.toFloats(): FloatArray {
    val bb = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)
    val out = FloatArray(size / 4)
    for (i in out.indices) out[i] = bb.getFloat()
    return out
}
