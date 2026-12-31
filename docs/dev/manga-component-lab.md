# 墨境 0.2 统一版漫画组件

最低 Android 11（API 30）。应用 ID 为 io.legato.kazusa，Debug 另带 .debug。统一构建使用 :app:assembleAppRelease 和 :app:assembleAppDebug，不再使用 engine 产品维度。不要对正式安装运行清理组件的测试。原 core、comic 0.1 使用同一应用 ID，升级时不要卸载。正式签名必须保留原证书轮换链。更新附件使用 MojingReader-<版本>-arm64-v8a.apk，不带旧产品标记。

本地翻译组件中单独下载 ML Kit（中日韩英识别与辅助定位），或下载 ONNX 及气泡检测、PaddleOCR、擦字所需模型。原有已验证的缓存可继续使用。模型与引擎的公网版本由 APK 内清单固定。断点续传需要重新触发下载。单独签名更新仍只用于本地模拟。

为保留已有工作区，src/comic/java、src/testComic/java 和 src/androidTestComic/java 作为统一版源码目录。src/core 旧装配不参与构建。src/componentLab/res 提供轻量图标。src/app/assets/manga-vision 内固定索引和许可证随源码提供，构建不依赖临时 build 目录。更新依赖时先用 scripts/prepare_manga_components.py 从受信任 AAR 生成候选文件，并与固定索引逐项核对，禁止直接信任下载服务器清单。scripts/check_manga_ranges.py 和 --mlkit 分别校验两组区间。只有显式 -PmangaComponentLab=true 的 Debug 使用本地镜像。

## 历史实验记录（0.1，命令已失效）

以下是合并前的复现记录，不适用于当前版本及其应用 ID。

# 漫画组件实验版

仅用于本地验证。默认构建继续生成 core 和 comic，正式版不读取实验目录。本机模式仅构建 appComicDebug。公网模式额外支持 appComicRelease。实验包 ID 分别为 io.legato.kazusa.components.debug 和 io.legato.kazusa.components。它和正式包可同时安装，不共享书架、模型或设置。实验包没有配置 Firebase。

## 如何使用

在漫画翻译全局设置或单书独立设置里打开“本地翻译组件”。下载 ONNX 引擎后按需选择气泡模型、PaddleOCR 或擦字模型。组件列表选择不会改动当前书籍的识别方式。ML Kit 需要单独点击下载，无需 ONNX。中、日、韩、英语言模型保留在应用内。未安装 ML Kit 时辅助文字定位回落到原有分栏路径。普通用户安装的基础版、漫画版没有此实验入口。

公网实验包无需电脑或额外安装。仅本机模式的 ONNX、ML Kit 引擎和气泡模型需要下述服务。服务关闭后已下载文件可以离线使用。界面里的 OCR 与擦字下载仍使用原模型仓库。只有下文带 mirror 参数的设备测试会使用 OCR 和擦字的本地镜像。

## 公网实验包

先正常构建一次漫画版以缓存 ONNX Android 依赖。公网模式的编译命令如下。此处只使用本地调试证书，不能作为正式升级包。

~~~powershell
python scripts/prepare_manga_components.py
python scripts/check_manga_ranges.py
python scripts/check_manga_ranges.py --mlkit
.\gradlew.bat -PmangaComponentLab=public -PSIGN_WITH_DEBUG_KEY=true -PbuildWeb=false :app:assembleAppComicRelease
~~~

从 app/build/outputs/apk/appComic/release 选择 arm64-v8a 的 APK。仅实验版需要这些参数。禁止将实验产物作为 core 或 comic 的线上更新。正常双包构建不传 mangaComponentLab。

- 引擎从 Maven Central 的 ONNX Runtime Android 1.28.0 AAR 按安装架构读取两个 DEFLATE 数据区间，支持 Range 断点续传。主站连接中断或返回不符合区间要求时，依次尝试阿里云和华为云 Maven 镜像，每个源最多一次。所有源共用固定的压缩段和原生库摘要，校验失败时拒绝加载。脚本从已固定哈希的 AAR 提取偏移、大小与校验值。服务器若不支持区间请求则拒绝下载，不拉取全部架构。
- 先检查压缩片段，限制解压写入量，再核对原生库 SHA-256。只有通过校验的只读文件可用于加载。气泡模型从本项目固定提交的 GitHub Raw 地址获取。网络需要能访问 Maven Central、GitHub Raw 和所选模型的 Hugging Face 地址。
- 公网设备测试用同一属性构建 Debug 和 AndroidTest，安装后不用 adb reverse。下方首次测试命令将 -e mirror true 换成 -e publicModels true。离线复测保留 -e offline true。downloadAndInfer 测试会删除并重新下载实验版对应组件。仅检查网络时使用 publicRetryWithoutReplacingInstalledFiles，文件暂存在实验包缓存目录，不覆盖已安装组件。
- 脚本 check_manga_ranges.py 验证断点、哈希、文件架构和 ELF 对齐。模拟器原生桥与静态检查都不能代替实体设备验收。

## 本机复现

JDK 21，Python 3.10 以上，Android SDK 和已缓存的 onnxruntime-android 1.28.0、text-recognition-bundled-common 17.0.0 AAR。首次缺少 AAR 时先正常构建漫画版。仓库根目录下执行以下 PowerShell 命令。测试用的四个附加文件共约 34 MB，只测试引擎和气泡时可以省略 --test-models。

~~~powershell
python scripts/prepare_manga_components.py --test-models
.\gradlew.bat -PmangaComponentLab=true -PenableAbiSplits=false -PbuildWeb=false :app:assembleAppComicDebug :app:assembleAppComicDebugAndroidTest
python scripts/serve_manga_components.py
~~~

另开终端，选择目标模拟器。应用安装只需要主 APK，第二个 APK 仅是自动化测试工具。测试会清理实验版对应引擎和模型再重新下载，不要在需要保留实验数据的设备上运行。

~~~powershell
$env:ANDROID_SERIAL = 'emulator-5554'
adb install -r app/build/outputs/apk/appComic/debug/app-app-comic-debug.apk
adb install -r app/build/outputs/apk/androidTest/appComic/debug/app-app-comic-debug-androidTest.apk
adb reverse tcp:18963 tcp:18963
$test = 'io.legado.app.feature.manga.translation.MangaComponentInstrumentedTest'
$runner = 'io.legato.kazusa.components.debug.test/androidx.test.runner.AndroidJUnitRunner'
adb shell am instrument -w -e class $test -e models true -e mirror true $runner
adb reverse --remove tcp:18963
adb shell am force-stop io.legato.kazusa.components.debug
adb shell am instrument -w -e class "$test#downloadAndInfer" -e models true -e offline true $runner
~~~

省略附加模型时同时省略两次命令的 -e models true 和 -e mirror true。测试完在服务终端按 Ctrl+C。构建输出由同名变体共用，切回普通漫画版构建前请另存实验 APK。

## 验证边界

- APK 内保留 ORT Java 接口。按 ABI 取两份原生库，私有目录内按固定大小和 SHA-256 验证，原子替换并设为只读。只有 APK 自身的字节码进入类加载器。组件服务只绑定电脑回环地址。
- 引擎支持 HTTP Range 续传。服务器返回 200 时重下。气泡、OCR 和擦字沿用各自取消后重下的行为。删除引擎后新的调用会被拒绝，进程退出后释放原生库。
- 更新或修复使用 APK 固定的校验清单。旧文件不匹配时提示更新，单个文件验证通过才替换。没有开放远程下发任意版本的可执行代码。签名版本发布与跨版本回退仍需单独验证。
- 设备测试使用合成文字图片。测试确认能运行推理和修改遮罩区域，不评估识别准确率、排版质量、翻译供应商、费用或真机性能。

## 恢复与兼容性检查

- 安装包的原生库目录用于识别实际安装架构，无法识别时按进程位数选择系统 ABI。x86 设备转译 ARM 包时，本地 ONNX 调用会在 JNI 前被拒绝。请安装 universal 包。不能把转译测试当作 ARM 实体机测试。
- 运行时写入前检查可用空间。断点文件保留在应用私有目录，重试时处理截断、已完整下载和上次退出遗留的解压临时文件。已验证文件通过同目录原子替换安装，下载与推理共享互斥锁。校验仍以 APK 内的版本为准，没有开放服务端任意升级。
- 使用 Android 8.0 起可用的文件 API。ELF 对齐只能检查原生库布局，仍需分别验证真实系统上的加载、存储、联网和权限行为。
- 真机和模拟器同时连接时，为 adb 命令指定 -s 参数，避免选错设备。仅在实验包上运行测试，手机保持解锁。组件交互测试使用合成状态和 ActivityScenario，在不访问书架的情况下触发实际按钮及确认框。
- 检查已安装的模型并执行冷启动推理时使用下方命令。不要传 publicModels 或 mirror。该模式跳过组件下载，不会切换设备系统网络开关。

~~~powershell
$runner = 'io.legato.kazusa.components.debug.test/androidx.test.runner.AndroidJUnitRunner'
$test = 'io.legado.app.feature.manga.translation.MangaComponentInstrumentedTest'
adb shell am force-stop io.legato.kazusa.components.debug
adb shell am instrument -w -e class "$test#downloadAndInfer" -e models true -e offline true $runner
adb shell am instrument -w -e class "$test#activeLeaseDelaysDeletionAndConcurrentRetryReusesFiles" $runner
adb shell am instrument -w -e class "$test#partialAndCorruptLibrariesAreNotExecutable" $runner
adb shell am instrument -w -e class io.legado.app.feature.manga.translation.MangaComponentUiTest $runner
~~~

## ML Kit 原生库实验

实验构建从固定摘要的 Google Maven AAR 生成四种架构的区间索引。公网依次使用 Google、阿里云及华为云。主包仅排除 libmlkit_google_ocr_pipeline.so 与 ONNX 两个库。ML Kit SDK 仍通过 AssetManager 读取模型。首次使用时在应用加载器中按绝对路径预加载只读库，再按 SDK 使用的名称确认可解析。若名称解析失败，保留错误提示，不能据单个系统的实验推断所有 Android 版本均可用。实验版另用同分辨率 WebP 图标覆盖原 PNG。正式包资源与依赖不变。

安装公网实验 Debug 和 AndroidTest 包后，使用上文 runner 和 test 变量。第二条命令跳过下载，第三条需独立进程运行。仅在实验目录测试。
~~~powershell
adb shell am instrument -w -e class "$test#mlProbe" $runner
adb shell am instrument -w -e class "$test#mlProbe" -e offline true -e rounds 10 $runner
adb shell am instrument -w -e class io.legado.app.feature.manga.translation.SignedBundleDeviceTest $runner
~~~

## 本地签名版本实验

SignedMangaBundle 的调用方必须固定可信公钥、应用版本、ABI、引擎和模型接口版本、文件白名单及独占私有目录。测试在内存生成临时 RSA 密钥，签名算法 SHA256withRSA。清单使用 UTF-8、LF、无末尾换行。首行为 mojing-bundle-v1、递增版本号、ABI、最低和最高应用 versionCode、引擎接口、模型接口，空格分隔。后续各行按白名单顺序列文件名、字节数、SHA-256。流式写入大小受限，整组验签验哈希和探测通过后原子更新 active，记录最高已接受版本、当前及上一个版本。重新打开会复验。可捕获的加载失败允许回到上一个已验证版本，拒绝再次安装低于或等于最高版本的清单。

此通道只供本地模拟，公网下载仍按 APK 固定清单。测试使用相同库的两个版本号和注入的加载异常。未实现生产密钥托管、撤销、跨进程协调、硬件防回滚、断电持久性保证和原生进程崩溃自动恢复。不能在已加载的进程中热换 JNI 库。更新后需用隔离新进程验证。用户删除应用数据会丢失本地版本记录。

版本目录由调用方以可信私有根目录的 canonicalFile 传入。API 37 实测临时目录的原路径和规范路径不同。子目录和组件文件仍检查规范路径，拒绝符号链接替换。不要将服务端返回的路径作为根目录。

Android 8 至 10 的 AOSP Runtime.loadLibrary0 在默认库目录找不到文件时直接抛错。Android 11 起默认 PathClassLoader 可尝试按 SONAME 查找。轻量包未提高 minSdk，旧系统仍可安装，但不应依赖外置 ML Kit，建议保留上一轮内置 ML Kit 的独立实验包。API 37 之外尚未设备验证。
