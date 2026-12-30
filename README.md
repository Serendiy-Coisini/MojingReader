# 墨境 · MojingReader

<img src="app/src/main/res/drawable-nodpi/mojing_logo.png" width="128" alt="墨境">

墨境是一款 Android 阅读器，支持小说阅读、朗读、有声书、喜马拉雅搜索和 WebDAV 备份。

[下载最新版本](https://github.com/Serendiy-Coisini/MojingReader/releases/latest) · [反馈问题](https://github.com/Serendiy-Coisini/MojingReader/issues)

## 安装与更新

Android 8.0 及以上的 arm64 设备可选 core 基础版或 comic 漫画增强版。两者共用应用 ID，安装时会互相覆盖。升级前建议先将书架和阅读进度备份到应用外。

墨境从 0.1 开始独立发布，承接原项目 3.4.1。保留原应用 ID 和签名轮换记录，Android 13 起使用新签名，更早系统继续使用原签名。

## 开发

使用 JDK 21 和 Android SDK 37，克隆时加上 --recurse-submodules。执行以下命令准备界面依赖并构建基础版。

~~~sh
python scripts/prepare-ui-forks.py
./gradlew :app:assembleAppCoreDebug
~~~

在 app/version.properties 设置版本号，通过 Actions 中的 Mojing Reader APK 同时构建两个版本。勾选 publish 后，工作流会检查版本和签名并发布 APK 与对应的 R8 映射文件。私钥和密码仅通过 Actions Secrets 提供。

## 来源与许可

本项目基于 [原项目 3.4.1](https://github.com/Serendiy-Coisini/legado-loong-reader4.0/tree/v3.4.1)、[Legado with MD3](https://github.com/HapeLee/legado-with-MD3) 和 [阅读](https://github.com/gedoor/legado) 开发，延续 GPL-3.0 许可。感谢原作者与所有贡献者。详见[上游说明](docs/upstream-README.md)。
