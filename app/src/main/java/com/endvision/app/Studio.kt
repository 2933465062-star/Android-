package com.endvision.app

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.concurrent.Executors

data class Result(val scan: Scan, val layers: Overlay)
data class State(
    val still: Result? = null,
    val clip: Result? = null,
    val threshold: Float = .5f,
    val frame: Int = 0,
    val mean: Long = 0,
    val clipScores: List<Float> = emptyList(),
    val tests: List<Pair<String, Boolean>> = emptyList(),
    val busy: String = "",
    val notice: String = "",
    val sample: Boolean = true,
    val videoSample: Boolean = true
)

class Studio(private val ctx: Application) : AndroidViewModel(ctx) {
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val engine = lazy { Segmenter(ctx) }
    private val current = MutableStateFlow(State())
    val state = current.asStateFlow()
    private var running: Job? = null
    private var lastVideo: Uri? = null
    init { image(null) }

    private fun run(label: String, task: suspend () -> Unit) {
        if (current.value.busy.isNotEmpty()) return
        current.update { it.copy(busy = label, notice = "") }
        running = viewModelScope.launch(worker) {
            try { task() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                current.update { it.copy(notice = "处理失败，请检查文件格式或重新选择") }
            } finally { current.update { it.copy(busy = "") } }
        }
    }

    fun image(uri: Uri?) = run("分析图像") {
        val scan = engine.value.scan(readImage(ctx, uri))
        val result = Result(scan, render(scan, .5f))
        current.update { it.copy(still = result, sample = uri == null, threshold = .5f) }
    }

    fun threshold(t: Float) = run("更新掩膜") {
        val scan = current.value.still?.scan ?: return@run
        val result = Result(scan, render(scan, t))
        current.update { it.copy(still = result, threshold = t) }
    }

    fun video(uri: Uri?) = run("抽帧分析") {
        lastVideo = uri
        current.update { it.copy(frame = 0, clip = null, mean = 0, clipScores = emptyList(),videoSample = uri == null) }
        var total = 0L
        frames(ctx, uri).collect { frame ->
            val scan = engine.value.scan(frame)
            val result = Result(scan, render(scan, .5f))
            total += scan.millis
            current.update { it.copy(clip = result, frame = it.frame + 1, mean = total / (it.frame + 1),
                clipScores = it.clipScores + result.layers.percent) }
            // Pace the preview, not the measured inference interval.
            delay(100)
        }
    }

    fun repeatVideo() = video(lastVideo)
    fun stop() { running?.cancel() }
    fun test() = run("运行检查") {
        val checks = checks(ctx, engine.value)
        current.update { it.copy(tests = checks) }
    }

    fun save(uri: Uri, bmp: Bitmap) = run("保存图片") {
        requireNotNull(ctx.contentResolver.openOutputStream(uri)).use {
            check(bmp.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        current.update { it.copy(notice = "PNG 已保存") }
    }
    fun dismiss() { current.update { it.copy(notice = "") } }

    override fun onCleared() {
        running?.cancel()
        worker.executor.execute { if (engine.isInitialized()) engine.value.close() }
        worker.close()
    }
}
