# EndVision — 端侧图像/视频处理 Android 应用

把 **PyTorch 训练 / 图像分割 / 视频处理** 能力嫁接到 Android 端，形成一条可验证的**端侧推理集成链路**，而不是三个孤立的算法关键词。

工程内置降级引擎：**不放任何模型文件也能编译运行**，完整走通「模型加载 → 输入预处理 → 推理 → 输出解析 → UI 异步衔接 → 性能埋点」全流程；放入真实 ONNX 模型后自动切换到 ONNX Runtime 引擎。

---

## 1. 技术栈

| 层次 | 选型 | 说明 |
| --- | --- | --- |
| 推理引擎 | ONNX Runtime Android 1.17 | 支持 CPU / NNAPI，JNI 层执行 |
| 语言 / UI | Kotlin 1.9 + Jetpack Compose | 声明式 UI，Material 3 |
| 异步 | Coroutines + StateFlow + Flow | 推理不阻塞主线程，视频逐帧流式输出 |
| 架构 | MVVM + Repository 雏形 | ViewModel 统一收口状态与引擎生命周期 |
| 最低版本 | API 24 (Android 7.0) | 覆盖低端机，NNAPI 可用区间 |
| 图像处理 | Canvas / ImageDecoder / MediaMetadataRetriever | 无额外 native 依赖 |

---

## 2. 架构分层

```
ui/                      Compose 页面 + MainViewModel（StateFlow 状态中心）
 ├── MainScreen          底部导航：图像分割 / 视频处理 / 性能诊断
 ├── ImageSegmentationScreen
 ├── VideoProcessingScreen
 └── DiagnosticsScreen   内存采样、边界用例结果、实时埋点日志

inference/               端侧推理核心（与 UI 完全解耦）
 ├── InferenceEngine     引擎抽象接口
 ├── OnnxInferenceEngine ONNX Runtime 实现：加载 / warmup / 推理 / 异常兜底
 ├── DemoInferenceEngine 无模型时的降级实现（开箱可运行）
 ├── EngineFactory       按模型是否就绪自动选择引擎
 ├── ModelManager        assets → 内部存储落盘、校验和、旧版本清理
 ├── ImagePreprocessor   letterbox → RGB → 归一化 → NCHW（中间 Bitmap 复用）
 ├── MaskParser          logits → 概率 → mask → 反 letterbox → 半透明叠加
 └── InferenceConfig     与训练侧导出约定对齐的唯一配置源

video/                   视频链路
 ├── VideoFrameExtractor 按时间点抽帧，限制帧数与分辨率
 └── VideoProcessor      逐帧推理 Flow，帧 Bitmap 用完即回收

util/                    稳定性与可观测性
 ├── PerfLogger          Logcat + 环形缓冲 + Flow 事件流
 ├── MemoryMonitor       系统 / native / dalvik 内存采样与压力判定
 ├── BoundaryCaseValidator  真机边界用例套件
 └── ImageUtils          解码即降采样，防大图 OOM
```

**数据流**：

```
Uri → ImageUtils(降采样) → Bitmap
    → [后台] ImagePreprocessor(复用 buffer) → FloatArray(NCHW)
    → [后台] InferenceEngine.infer() → 耗时埋点
    → MaskParser(独立结果 Bitmap) → StateFlow → Compose 重组
```

---

## 3. 快速开始

1. 用 Android Studio (Hedgehog 及以上) 打开 `EndVision/` 目录。
2. 等待 Gradle 同步（首次需下载 AGP 8.2.1 / Compose / ONNX Runtime）。
3. 连接真机或模拟器，运行 `app`。
4. **无需模型**：首页选择一张图片 → 点「开始推理」，会看到绿色区域被高亮（内置演示算法）。
5. 进入「性能诊断」页 → 点「运行边界用例」，查看真机验证结果。
6. 进入「视频处理」页 → 选一段视频，观察逐帧进度与平均耗时。

> 用系统文件选择器（GetContent）选图，Android 13+ 无需运行时存储权限。

---

## 4. 接入自己的 PyTorch 模型

### 4.1 训练侧导出 ONNX

```python
import torch

model = torch.load("segmentation.pt", map_location="cpu")
model.eval()

dummy = torch.randn(1, 3, 512, 512)
torch.onnx.export(
    model,
    dummy,
    "segmentation.onnx",
    input_names=["input"],
    output_names=["output"],
    opset_version=11,
    do_constant_folding=True,
    dynamic_axes={"input": {0: "batch"}, "output": {0: "batch"}},
)
```

导出后用 `onnxruntime` 在 PC 上跑一遍，确认输出 shape 与端侧 `MaskParser` 的约定一致。

### 4.2 端侧接入

把 `segmentation.onnx` 放到 `app/src/main/assets/models/`，重新安装即可。
`EngineFactory` 检测到文件后自动切到 `OnnxInferenceEngine`；若加载失败会降级到 Demo 引擎并给出日志。

若模型约定不同，只改 `InferenceConfig.kt`：

```kotlin
val config = InferenceConfig(
    modelName = "my_model.onnx",
    inputSize = 512,
    mean = floatArrayOf(0.5f, 0.5f, 0.5f),
    std = floatArrayOf(0.5f, 0.5f, 0.5f),
    numThreads = 2,
    useNnapi = true,
)
```

### 4.3 视频世界模型的现实取舍

完整世界模型在端侧不现实，本项目采用**算法侧训练 → 轻量模型导出 → 端侧逐帧推理**的折中路径：
视频链路对帧数（默认 16）与分辨率（默认 512）做硬限制，逐帧跑轻量分割/超分模型，
用 Flow 把结果流式推给 UI。这样既保留「视频处理」的完整性，又能在低端机上稳定跑。

---

## 5. 关键实现与优化点

### 5.1 端侧推理链路
- `ModelManager` 把 assets 模型复制到 `filesDir`（ONNX Runtime 不支持直接读 assets），提供 SHA-256 校验和清理旧版本。
- `OnnxInferenceEngine` 配置 `OptLevel.ALL_OPT`、intra-op 线程数、可选 NNAPI；`warmup()` 抵消首次 JNI/算子初始化开销。
- 输入张量在 `finally` 中 `close()`，避免连续推理时 native 内存堆积。

### 5.2 Kotlin 异步衔接
- 所有推理在 `Dispatchers.IO` 执行；结果通过 `StateFlow` 一次性推送，Compose 只做重组。
- 视频用 `Flow` 逐帧发射进度，`flowOn(IO)` 保证抽帧与推理不占主线程。
- 引擎生命周期绑定 ViewModel，页面销毁时 `close()` 释放 native session。

### 5.3 低端机内存与耗时优化
- **中间 Bitmap 复用**：`ImagePreprocessor` 只在尺寸变化时重建，避免逐帧 GC 抖动。
- **解码即降采样**：`ImageUtils` 用 `ImageDecoder.setTargetSize` 在解码阶段限尺寸，而非解码后再缩。
- **帧即开即收**：`VideoProcessor` 每帧推理完成立即 `recycle()` 输入帧，内存不随帧数线性增长。
- **结果独立**：`MaskParser` 返回独立 Bitmap，防止复用导致 UI 持有内容被覆盖。
- **按机型分级**：`MemoryMonitor` 识别 `isLowRamDevice`，诊断页展示压力状态，可据此调低线程/帧数。

### 5.4 稳定性验证
- `PerfLogger` 同时写 Logcat、400 条环形缓冲、Flow 事件流，诊断页实时可见。
- `BoundaryCaseValidator` 覆盖：极小输入、连续帧、常规输入、非法配置拦截、内存阈值。
- 三层兜底：引擎加载失败 → Demo 降级；单帧推理异常 → `InferenceResult.Error`；全局未捕获异常 → 落日志后交还系统处理器。

---

## 6. 简历可写要点

**可直接使用的项目描述**（比模板更具体、可追问）：

> 将 PyTorch 训练的图像分割模型导出为 ONNX 并集成至 Android 端，基于 ONNX Runtime 搭建端侧推理链路，负责模型加载、预处理（letterbox / 归一化 / NCHW）、输出解析（mask 反映射与叠加）与客户端调用封装。使用 Kotlin Coroutines + StateFlow 实现推理结果与 UI 层的异步衔接，视频场景通过 Flow 逐帧输出进度。针对低端机型做内存与耗时优化：中间 Bitmap 复用、解码阶段降采样、输入张量及时释放、逐帧回收，单帧端到端耗时控制在 XX ms。通过日志埋点（Logcat + 环形缓冲 + 事件流）与边界用例套件（极小输入 / 连续帧 / 非法配置 / 内存阈值）验证推理稳定性，并设计模型加载失败自动降级策略保障可用性。

**面试可追问且能答上来的点**：
1. 为什么 ONNX Runtime 不能直接读 assets？→ 需要落盘到内部存储，见 `ModelManager`。
2. letterbox 为什么要记录 padX/padY？→ 后处理要反映射回原图坐标，见 `MaskParser`。
3. 连续推理内存为什么不会涨？→ 输入张量 `finally close()`、中间 Bitmap 复用、视频帧 `recycle()`。
4. 主线程为什么不卡？→ `withContext(IO)` + StateFlow，UI 只重组不等待。
5. 模型没准备好 App 怎么办？→ `EngineFactory` 降级 Demo 引擎，全链路仍可演示。

**技术关键词**：端侧推理、ONNX Runtime、NNAPI、Kotlin Coroutines、StateFlow、Jetpack Compose、量化、内存复用、性能埋点、边界用例。

---

## 7. 目录结构

```
EndVision/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── gradle/wrapper/gradle-wrapper.properties
└── app/
    ├── build.gradle.kts
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── assets/models/          ← 放 segmentation.onnx
        ├── java/com/endvision/app/
        │   ├── EndVisionApp.kt
        │   ├── inference/  (9 files)
        │   ├── video/      (2 files)
        │   ├── util/       (4 files)
        │   └── ui/         (8 files)
        └── res/
```
