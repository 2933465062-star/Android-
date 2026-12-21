package com.endvision.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.flow
import kotlin.math.max
import kotlin.math.roundToInt

fun sampleSize(width: Int, height: Int, limit: Int = 1280): Int {
    require(width > 0 && height > 0 && limit > 0)
    var divisor = 1
    while (max(width, height).toLong() > limit.toLong() * divisor) divisor *= 2
    return divisor
}

fun readImage(ctx: Context, uri: Uri?): Bitmap {
    fun open() = if (uri == null) ctx.assets.open("sample.jpg")
        else requireNotNull(ctx.contentResolver.openInputStream(uri))
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, opts) }
    opts.inSampleSize = sampleSize(opts.outWidth, opts.outHeight)
    opts.inJustDecodeBounds = false
    val raw = open().use { requireNotNull(BitmapFactory.decodeStream(it, null, opts)) }
    val exif = runCatching { open().use { ExifInterface(it) } }.getOrNull() ?: return raw
    if (!exif.isFlipped && exif.rotationDegrees == 0) return raw
    val matrix = Matrix().apply {
        if (exif.isFlipped) postScale(-1f, 1f)
        postRotate(exif.rotationDegrees.toFloat())
    }
    return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
}

const val FRAMES = 16
fun frames(ctx: Context, uri: Uri?) = flow {
    val reader = MediaMetadataRetriever()
    try {
        if (uri == null) ctx.assets.openFd("demo.mp4").use {
            reader.setDataSource(it.fileDescriptor, it.startOffset, it.length)
        } else reader.setDataSource(ctx, uri)
        fun number(key: Int) = requireNotNull(reader.extractMetadata(key)?.toLongOrNull())
        val duration = number(MediaMetadataRetriever.METADATA_KEY_DURATION)
        val width = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
        val height = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
        require(duration > 0 && width > 0 && height > 0)
        val ratio = minOf(1.0, 640.0 / max(width,height))
        for (i in 0 until FRAMES) {
            currentCoroutineContext().ensureActive()
            val bmp = reader.getScaledFrameAtTime(duration * 1000 * i / FRAMES,
                MediaMetadataRetriever.OPTION_CLOSEST, max(1,(width * ratio).roundToInt()),
                max(1,(height * ratio).roundToInt()))
            emit(requireNotNull(bmp))
        }
    } finally { reader.release() }
}

fun checks(ctx: Context, engine: Segmenter): List<Pair<String,Boolean>> {
    val result = mutableListOf<Pair<String,Boolean>>()
    fun test(title: String, run: () -> Boolean) {
        result += title to runCatching(run).getOrDefault(false)
    }
    fun solid(color: Int, w: Int = 256, h: Int = 256) =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
    val red = solid(android.graphics.Color.RED)
    test("ONNX 会话与红色正例") {
        val scan = engine.scan(red)
        scan.engine == "ONNX Runtime" && scan.grid.all { it > 0.99f }
    }
    test("灰色负例，无前景") { engine.scan(solid(android.graphics.Color.GRAY)).grid.all { it < .5f } }
    test("极小输入 1 × 1") { render(engine.scan(solid(-65536,1,1)), .5f).percent == 100f }
    test("纵向画面排除补边") { render(engine.scan(solid(-65536,73,235)),.5f).percent == 100f }
    test("大图预降采样") { sampleSize(8100, 6300) == 8 && sampleSize(1280, 960) == 1 }
    test("阈值相等时计入前景") {
        render(Scan(red, FloatArray(SIZE*SIZE){.5f},0,"test"),.5f).percent == 100f
    }
    test("非法尺寸拦截") { runCatching { Fit(0, 1) }.isFailure }
    test("缺失模型自动回退") {
        Segmenter(ctx, "missing.onnx").use { alt ->
            val scan = alt.scan(red)
            scan.engine == "Kotlin 回退" && scan.grid.all { it > .99f }
        }
    }
    test("重复推理输出稳定") {
        val first = engine.scan(red).grid
        (1..8).all { first.contentEquals(engine.scan(red).grid) }
    }
    return result
}
