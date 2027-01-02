# 墨境 Lite 0.3

Android 11+ 的独立轻量阅读器。应用 ID 为 `io.mojing.reader.lite`。与墨境完整版独立安装、独立存储、独立签名，不能覆盖完整版或读取其私有书架。采用 Android 系统控件和 Canvas 绘制单一 Mochi 风格，未引入完整主题库。没有广告、分析 SDK、漫画、音频媒体库、AI、翻译、段评或 Web 服务。

[下载 Lite](https://github.com/Serendiy-Coisini/MojingReader/releases/download/v0.3/MojingReader-Lite-0.3.apk) · [下载书源 JSON](https://github.com/Serendiy-Coisini/MojingReader/releases/download/v0.3/MojingReader-Lite-Text-28.json) · [保存导入页面](https://github.com/Serendiy-Coisini/MojingReader/releases/download/v0.3/MojingReader-Lite-Import.html)

## 使用

- 在「书架」顶部选择立体、网格或列表。滑动或点书脊选书，点已选封面阅读，长按管理。可从系统文档提供器多选 TXT、未加密文字 EPUB，或使用直链、HTTPS WebDAV 目录导入。WebDAV 仅导入，不做同步，使用同主机 Basic 认证，不存密码。单文件上限 120 MB。EPUB 按 spine 提取可重排文本与封面，不保留原始图文排版、脚本、DRM 或固定版式。
- 阅读时轻点中央呼出设置、目录、书签和查找，左右轻点翻页。朗读使用系统中文 TTS，需要设备有可用语音包，退到后台时暂停。可在「我的」选择原版 readConfig.json 迁移常用排版参数，外部字体、图片需重新导入。并非完整备份恢复。
- 书源默认空白。进入「书源 → 墨境书源包」确认导入，或选择本地文件、粘贴地址及 JSON。下方二维码使用 mojinglite 专用协议，若浏览器不支持唤起，请在应用内导入。

![墨境 Lite 书源导入二维码](sources/import.png)

- 书源来自 [墨境 v0.3 默认数据](https://github.com/Serendiy-Coisini/MojingReader/blob/v0.3/app/src/main/assets/defaultData/bookSources.json)，筛选 28 条文本规则，去除听书源及一个旧表单令牌。仅包含规则，不包含书籍正文。存在失效和仅下载型站点，数量不代表可读站点数。仅使用有权访问的内容。搜索会把关键词传给已启用的第三方网站。部分旧规则为明文 HTTP，建议仅启用可信 HTTPS 站点。
- 支持常用 CSS、class/tag/id、简单 JSON 路径、部分 XPath、GET/POST 及简单替换。不会执行导入的 JavaScript、登录验证、付费解锁和自定义脚本。无法保证兼容所有阅读书源。换源优先匹配同名章节，其次按序号，保留旧副本防止误覆盖。阅读过的章节自动缓存，长按可缓存全书，应用被终止后需手动继续。
- 获取书源或云端书籍时仅使用可信链接和文件。仅在本机保存阅读记录，卸载会删除本地副本及缓存，请保留原件。

## 构建

在独立目录检出 lite 分支，Windows PowerShell 7 设置 JAVA_HOME 为 JDK 21，ANDROID_HOME 为含 android-37.0 与 build-tools 37.0.0 的 Android SDK。运行 `./build.ps1`。首次构建从 Maven Central 下载已固定 SHA-256 的依赖，输出 build/lite-unsigned.apk。请用自己的证书签名。此分支不包含发布私钥。

## 来源与许可

源自 [墨境 0.3](https://github.com/Serendiy-Coisini/MojingReader/tree/v0.3) 的烟雨青墨背景、墨境图标和默认书源规则，沿用项目 GPL-3.0 许可及 [Legado 上游说明](https://github.com/Serendiy-Coisini/MojingReader/blob/v0.3/docs/upstream-README.md)。轻量版重新实现界面和阅读流程。第三方依赖包括 jsoup 1.16.2（MIT）、OkHttp 4.12.0、Okio 3.6.0 和 Kotlin 标准库 2.2.20（Apache-2.0）。许可见 assets 目录。
