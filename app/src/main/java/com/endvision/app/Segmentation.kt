package com.endvision.app

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import java.nio.FloatBuffer
import kotlin.math.*

const val SIZE = 256
private const val COUNT = SIZE * SIZE

/** Affine mapping between the preview and the padded network grid. */
data class Fit(val w: Int, val h: Int) {
    init { require(w > 0 && h > 0) }
    private val scale = SIZE.toDouble() / max(w, h)
    val width = max(1, (scale * w).roundToInt())
    val height = max(1, (scale * h).roundToInt())
    val left = (SIZE - width) / 2
    val top = (SIZE - height) / 2
    val rect get() = Rect(left, top, left + width, top + height)
}

data class Scan(val original: Bitmap, val grid: FloatArray, val millis: Long, val engine: String)
data class Overlay(val image: Bitmap, val mask: Bitmap, val percent: Float)

fun render(scan: Scan, threshold: Float): Overlay {
    require(threshold in 0f..1f && scan.grid.size == COUNT)
    val src = scan.original
    val fit = Fit(src.width, src.height)
    val colors = IntArray(COUNT)
    val binary = IntArray(COUNT) { Color.BLACK }
    var selected = 0
    for (y in fit.top until fit.top + fit.height) {
        for (x in fit.left until fit.left + fit.width) {
            val i = y * SIZE + x
            if (scan.grid[i] < threshold) continue
            selected++
            binary[i] = Color.WHITE
            val edge = x == fit.left || y == fit.top || x == fit.left + fit.width - 1 ||
                y == fit.top + fit.height - 1 || scan.grid[i-1] < threshold ||
                scan.grid[i+1] < threshold || scan.grid[i-SIZE] < threshold || scan.grid[i+SIZE] < threshold
            colors[i] = if (edge) 0xFF8CFFDE.toInt() else 0x6600F2BE
        }
    }
    fun layer(pixels: IntArray, background: Bitmap?): Bitmap {
        val result = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        if (background != null) canvas.drawBitmap(background, 0f, 0f, null)
        val tile = Bitmap.createBitmap(pixels, SIZE, SIZE, Bitmap.Config.ARGB_8888)
        canvas.drawBitmap(tile, fit.rect, Rect(0, 0, src.width, src.height), Paint().apply { isFilterBitmap = false })
        tile.recycle()
        return result
    }
    return Overlay(layer(colors, src), layer(binary, null), 100f * selected / (fit.width * fit.height))
}

/** One worker at a time. The UI never owns the mutable scratch buffers. */
class Segmenter(context: Context, model: String = "models/segmentation.onnx") : AutoCloseable {
    private val tile = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
    private val rgb = IntArray(COUNT)
    private val tensor = FloatArray(3 * COUNT)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var session: OrtSession? = try {
        val bytes = context.assets.open(model).use { it.readBytes() }
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(2)
            OrtEnvironment.getEnvironment().createSession(bytes, options)
        }
    } catch (_: Exception) { null } catch (_: LinkageError) { null }

    private fun runModel(ort: OrtSession): FloatArray {
        val shape = longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong())
        val input = OnnxTensor.createTensor(OrtEnvironment.getEnvironment(), FloatBuffer.wrap(tensor), shape)
        input.use {
            ort.run(mapOf(ort.inputNames.single() to input)).use { results ->
                val mask = results[0] as OnnxTensor
                require(mask.info.shape.contentEquals(longArrayOf(1, 1, SIZE.toLong(), SIZE.toLong())))
                val scores = FloatArray(COUNT)
                mask.floatBuffer.get(scores)
                require(scores.all { it in 0f..1f })
                return scores
            }
        }
    }

    @Synchronized fun scan(src: Bitmap): Scan {
        val start = SystemClock.elapsedRealtimeNanos()
        tile.eraseColor(Color.BLACK)
        Canvas(tile).drawBitmap(src, null, Fit(src.width, src.height).rect, paint)
        tile.getPixels(rgb, 0, SIZE, 0, 0, SIZE, SIZE)
        for (i in rgb.indices) {
            tensor[i] = Color.red(rgb[i]) / 255f
            tensor[i + COUNT] = Color.green(rgb[i]) / 255f
            tensor[i + 2 * COUNT] = Color.blue(rgb[i]) / 255f
        }
        val scores = try { session?.let { runModel(it) } } catch (_: Exception) {
            session?.close()
            session = null
            null
        }
        val output = scores ?: FloatArray(COUNT) {
            val logit = tensor[it] * 10 - 5 * (tensor[it + COUNT] + tensor[it + COUNT * 2]) - 1.6f
            1f / (1f + exp(-logit))
        }
        return Scan(src, output, (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000,
            if (scores == null) "Kotlin 回退" else "ONNX Runtime")
    }

    @Synchronized override fun close() {
        session?.close()
        session = null
        tile.recycle()
    }
}
