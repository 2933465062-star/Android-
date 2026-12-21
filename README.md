# EndVision

Android 端侧图像分割与视频分析示例。打开应用即可用内置样例比较原图、叠加结果和二值掩膜，也可以导入自己的图片或短视频。应用在本机运行，无需账号或联网权限。

![Android 14 模拟器实测，图像分割、视频分析及设备端检查](docs/preview.jpg)

**使用范围**　内置图片由程序绘制，视频由该图缩放生成。ONNX 示例以固定权重识别暖色区域，适合检查预处理、掩膜对齐和异常回退。它没有使用患者数据或医学模型权重，不能用于医学诊断。

## 用一分钟复现

1. 在「图像分割」切换原图、叠加和掩膜。滑动阈值后松手，观察前景占比。重新绘制时复用上一次的模型输出。
2. 切换至「掩膜」，点击「导出 PNG」。将导出的黑白图重新导入，暖色前景应为 0%。导出的尺寸与解码后的预览一致。
3. 在「视频分析」点击「分析示例视频」，查看 16 个时间点的预览和前景占比。柱高相对于本次最大值。可中途停止，也可导出当前帧。
4. 在「性能诊断」运行 9 项检查，覆盖 ONNX 正负例、单像素输入、纵向补边、大图采样、阈值边界、非法尺寸、缺失模型回退和重复推理。

## 构建

使用 JDK 17、Android SDK 34、Gradle 8.7 和 Android Gradle Plugin 8.5.2。最低支持 Android 8.1（API 27）。在 Android Studio 打开仓库根目录，完成 Gradle 同步后运行 app。首次构建需要从 Google Maven 和 Maven Central 获取依赖。

- Windows 运行 `gradlew.bat :app:assembleDebug`。
- macOS 或 Linux 运行 `sh gradlew :app:assembleDebug`。
- 如只需 64 位 ARM 设备，追加 `-PdemoAbi=arm64-v8a`。
- 安装调试包可运行 `adb install -r app/build/outputs/apk/debug/app-debug.apk`。

## 实现

| 模块 | 关键实现 |
| --- | --- |
| [界面](app/src/main/java/com/endvision/app/MainActivity.kt) | Kotlin、Jetpack Compose 与 Material 3。系统选择器读取本地媒体，系统文档接口导出 PNG。 |
| [任务与状态](app/src/main/java/com/endvision/app/Studio.kt) | ViewModel 管理单线程工作队列、取消和资源回收。用 StateFlow 刷新状态。 |
| [媒体与检查](app/src/main/java/com/endvision/app/Media.kt) | 解码前按长边 1280 像素限制采样尺寸，处理 EXIF 方向。视频用 MediaMetadataRetriever 缩放到最长边 640 像素，Flow 逐帧发送。 |
| [分割与掩膜](app/src/main/java/com/endvision/app/Segmentation.kt) | 等比缩放与补边，复用输入位图和 RGB 缓冲区。移除补边后统计前景，映射回预览尺寸。通过 use 释放张量与结果。 |

### 模型约定

[示例模型生成脚本](tools/model.py) 使用 ONNX 1.17.0 创建 1×1 卷积和 Sigmoid。RGB 通道归一化到 0–1，计算 `sigmoid(10R − 5G − 5B − 1.6)`。分数大于等于阈值的有效像素计入前景。可用 [图像脚本](tools/sample.py) 和 NumPy、Pillow 重新生成演示图。仓库已包含这些资源，运行时无需 Python。

如需替换模型，将兼容的 ONNX 文件放到 `app/src/main/assets/models/segmentation.onnx` 后重新构建。输入为 float32 RGB NCHW `[1,3,256,256]`，第一个输出为 float32 概率图 `[1,1,256,256]`。加载或推理失败时界面会标出「Kotlin 回退」，此时只执行示例颜色规则。更换模型时请同时调整自检的预期结果。

## 验证记录

在 Android 14 x86_64 模拟器上，内置检查 9/9 通过，示例视频完成 16/16 次采样。内置图阈值从 0.50 调至 0.81 时，前景占比从 14.7% 下降到 10.9%。导出的 1280 × 960 二值 PNG 仅包含 0 与 255 两个灰度值。重新导入后暖色前景为 0.0%。

页面耗时包含预处理、模型计算与输出读取，未包含媒体解码、掩膜绘制和界面刷新。模拟器结果仅用于复现功能，尚未在实体手机上测量性能。

代码与合成演示素材在 Codex 辅助下制作。

