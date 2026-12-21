package com.endvision.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.roundToInt

private val ink = Color(0xFF112833)
private val mist = Color(0xFFF1F5F6)
private val muted = Color(0xFF566D77)
private val teal = Color(0xFF006F63)
private val mint = Color(0xFFDBF5EA)
private val soft = RoundedCornerShape(15.dp)
private val normal = Modifier.fillMaxWidth()
private fun percent(p: Float) = String.format(Locale.ROOT,"%.1f%%",p)

class MainActivity : ComponentActivity() {
    private val studio by viewModels<Studio>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = teal, background = mist,
                onBackground = ink, surface = Color.White, onSurface = ink)) { App(studio) }
        }
    }
}

@Composable private fun App(vm: Studio) {
    val state by vm.state.collectAsState()
    var page by rememberSaveable { mutableIntStateOf(0) }
    val idle = state.busy.isEmpty()
    var mode by rememberSaveable { mutableIntStateOf(1) }
    val picture = rememberLauncherForActivityResult(GetContent()) { it?.let(vm::image) }
    val movie = rememberLauncherForActivityResult(GetContent()) { it?.let(vm::video) }
    val save = rememberLauncherForActivityResult(CreateDocument("image/png")) { uri ->
        val result = if (page == 1) state.clip else state.still
        if (uri != null && result != null) vm.save(uri, result.display(mode))
    }
    val titles = listOf("图像分割","视频分析","性能诊断")
    val icons = listOf(Icons.Default.Home, Icons.Default.PlayArrow, Icons.Default.Settings)
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.notice) {
        if (state.notice.isNotEmpty()) {
            snackbar.showSnackbar(state.notice, duration = SnackbarDuration.Short)
            vm.dismiss()
        }
    }
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, bottomBar = {
        NavigationBar(containerColor = Color.White, tonalElevation = 0.dp, modifier = normal.height(66.dp)) {
            titles.forEachIndexed { i, title ->
                NavigationBarItem(selected = i == page, onClick = { page = i },
                    icon = { Icon(icons[i],null) },
                    label = { Text(title, fontSize = 12.sp) },
                    colors = NavigationBarItemDefaults.colors(indicatorColor = mint,
                        selectedIconColor = teal, selectedTextColor = teal, unselectedIconColor = muted))
            }
        }
    }) { padding ->
        key(page) {
            Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(normal, verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.mark), null, Modifier.size(35.dp).clip(RoundedCornerShape(11.dp)))
                    Spacer(Modifier.width(9.dp))
                    Text("EndVision", fontWeight = FontWeight.ExtraBold, fontSize = 21.sp, letterSpacing = (-.7).sp)
                    Spacer(Modifier.weight(1f))
                    val engine = (if (page == 1) state.clip ?: state.still else state.still)?.scan?.engine
                    Tag(if (!idle) state.busy else engine ?: "正在加载")
                }
                Row(normal, verticalAlignment = Alignment.CenterVertically) {
                    Text(titles[page], fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    if (page != 2) {
                        val isSample = if (page == 0) state.sample else state.videoSample
                        Text(if (isSample) "内置样例" else "本地文件", color = muted, fontSize = 13.sp)
                    }
                }
                if (page == 2) {
                    Diagnostics(state,vm)
                } else {
                    val clip = page == 1
                    val data = if (clip) state.clip else state.still
                    val preview = data ?: if (clip && state.sample) state.still else null
                    Box(normal.aspectRatio(4f / 3f).clip(soft).background(ink), contentAlignment = Alignment.Center) {
                        if (preview != null) Image(preview.display(mode).asImageBitmap(), "分析预览",
                            Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        if (clip && data == null) Button(onClick = { vm.video(null) },enabled = idle) {
                            Icon(Icons.Default.PlayArrow, null)
                            Text("分析示例视频")
                        }
                        if (data != null) {
                            val src = data.scan.original
                            Text(if (clip) "帧  ${state.frame} / $FRAMES" else "${src.width} × ${src.height}",
                                color = Color.White, fontSize = 11.sp,
                                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp)
                                    .background(ink.copy(.83f),RoundedCornerShape(6.dp)).padding(7.dp,3.dp))
                        }
                    }
                    Row(normal.background(Color(0xFFE1E9EB), RoundedCornerShape(13.dp)).padding(4.dp)) {
                        listOf("原图","叠加","掩膜").forEachIndexed { i, s ->
                            Box(Modifier.weight(1f).height(35.dp).clip(RoundedCornerShape(10.dp))
                                .background(if (mode == i) Color.White else Color.Transparent)
                                .clickable { mode = i }, contentAlignment = Alignment.Center) {
                                Text(s, color = if (mode == i) teal else muted, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }
                    }
                    if (data != null) {
                        Column(normal.background(Color.White,soft).padding(15.dp,12.dp)) {
                            Row(normal, horizontalArrangement = Arrangement.SpaceBetween) {
                                Stat("前景占比",percent(data.layers.percent))
                                Stat(if (clip) "平均推理" else "推理耗时", "${if (clip) state.mean else data.scan.millis} ms")
                                Stat("模型输入","256 × 256")
                            }
                            Spacer(Modifier.height(12.dp))
                            HorizontalDivider(color = mist)
                            Spacer(Modifier.height(8.dp))
                            if (clip) {
                                Row(normal, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("前景占比趋势（相对峰值）", fontSize = 13.sp, color = muted)
                                    Text("${state.frame} / $FRAMES", fontSize = 13.sp, color = teal)
                                }
                                Row(normal.height(35.dp),verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    repeat(FRAMES) { i ->
                                        val n = state.clipScores.getOrNull(i)
                                        val peak = state.clipScores.maxOrNull()?.coerceAtLeast(1f) ?: 1f
                                        Box(Modifier.weight(1f).fillMaxHeight(((n ?: 0f)/peak).coerceAtLeast(.08f))
                                            .background(if(n==null) mist else teal, RoundedCornerShape(3.dp)))
                                    }
                                }
                            } else {
                                var value by remember(state.threshold) { mutableFloatStateOf(state.threshold) }
                                Row(normal, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("分割阈值", color = muted, fontSize = 14.sp)
                                    Text(String.format(Locale.ROOT,"%.2f",value), color = teal,
                                        fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                }
                                Slider(value, { value = (it*100).roundToInt()/100f },
                                    modifier = normal.height(36.dp), valueRange = 0.05f..0.95f,
                                    onValueChangeFinished = { vm.threshold(value) }, enabled = idle)
                            }
                        }
                    }
                    Row(normal, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Button(onClick = { if (clip) movie.launch("video/*") else picture.launch("image/*") },
                            modifier = Modifier.weight(1f).height(47.dp), enabled = idle,shape = soft) {
                            Text(if (clip) "导入视频" else "导入图片")
                        }
                        if (clip && state.busy == "抽帧分析") {
                            OutlinedButton(onClick = vm::stop,modifier = Modifier.weight(1f).height(47.dp),shape = soft) { Text("停止分析") }
                        } else {
                            OutlinedButton(onClick = { save.launch("EndVision-${listOf("original","overlay","mask")[mode]}.png") },
                                modifier = Modifier.weight(1f).height(47.dp), enabled = idle && data != null,shape = soft) { Text("导出 PNG") }
                        }
                    }
                    if ((clip && data != null) || (clip && !state.videoSample) || (!clip && !state.sample)) Row(normal, horizontalArrangement = Arrangement.SpaceEvenly) {
                        if (clip && data != null) TextButton(onClick = vm::repeatVideo, enabled = idle) { Text("重新分析") }
                        if (!clip || !state.videoSample) TextButton(onClick = { if (clip) vm.video(null) else vm.image(null) },enabled = idle) { Text("使用内置样例") }
                    }
                }
                Text("暖色区域分割演示，仅供学习，不能用于医学诊断。", color = muted,fontSize = 12.sp,lineHeight = 18.sp)
            }
        }
    }
}

private fun Result.display(mode: Int) = when (mode) {
    0 -> scan.original
    1 -> layers.image
    else -> layers.mask
}

@Composable private fun Stat(label: String, value: String) {
    Column {
        Text(label, color = muted,fontSize = 12.sp)
        Text(value, fontWeight = FontWeight.Bold,fontSize = 19.sp)
    }
}

@Composable private fun Tag(value: String) {
    Text(value, Modifier.background(mint, RoundedCornerShape(20.dp)).padding(11.dp,5.dp),
        fontSize = 12.sp, color = teal, fontWeight = FontWeight.SemiBold)
}

@Composable private fun Diagnostics(state: State,vm: Studio) {
    val runtime = Runtime.getRuntime()
    val mb = (runtime.totalMemory() - runtime.freeMemory())/1048576
    Column(normal.background(ink,soft).padding(18.dp),verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("设备运行概况", color = Color(0xFF9BEDD8),fontSize = 13.sp)
        Text("Android ${android.os.Build.VERSION.RELEASE}   /   ${android.os.Build.SUPPORTED_ABIS.first()}",
            color = Color.White,fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Text("Java 堆  $mb MB       计算设备  CPU",color = Color.White,fontSize = 13.sp)
        Text("预处理、推理和输出读取计入耗时，解码与渲染除外。",color = Color(0xFFC0D1D9),fontSize = 12.sp)
    }
    Button(onClick = vm::test, enabled = state.busy.isEmpty(),modifier=normal.height(46.dp),shape = soft) {
        Text(if (state.tests.isEmpty()) "运行边界检查" else "重新检查")
    }
    if (state.tests.isNotEmpty()) {
        Row(normal,verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("检查结果",fontWeight = FontWeight.Bold,fontSize = 17.sp)
            Tag("${state.tests.count { it.second }} / ${state.tests.size} 通过")
        }
        Column(normal.background(Color.White,soft).padding(horizontal = 16.dp)) {
            state.tests.forEach { (name,ok) ->
                Row(normal.height(31.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(name,fontSize = 14.sp)
                    Text(if (ok) "通过" else "失败",color=if(ok) teal else Color(0xFFB63233),fontSize=13.sp)
                }
            }
        }
    } else Text("检查模型加载、输入尺寸、掩膜阈值和连续推理的稳定性。",color = muted,fontSize = 14.sp)
}
