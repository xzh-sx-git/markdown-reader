# Markdown 阅读器

一款面向 Android 的本地 Markdown 文档阅读器。它把文档、图片与阅读位置放在同一个应用里，适合在手机上查阅别人发来的 Markdown 资料。

[下载最新版本](https://github.com/xzh-sx-git/markdown-reader/releases/latest)

## 功能

- 选择本地目录，浏览其中的 Markdown 文档。
- 渲染标题、引用、列表、表格和正文排版。
- 显示与文档保存在一起的本地图片。
- 支持代码高亮与 Mermaid 图表。
- 在全部文档中搜索关键词，并显示摘要和匹配次数。
- 根据文档标题生成目录并快速跳转。
- 收藏常用文档。
- 保存阅读位置，下次从上次的章节继续。
- 调整字号、行距、主题与阅读方向。

## 支持环境

- Android 8.0 及以上。
- 当前公开版本：`1.1.0`。
- 包名：`io.github.xzhsxgit.markdownreader`。

## 安装

1. 打开 [最新 Release](https://github.com/xzh-sx-git/markdown-reader/releases/latest)。
2. 下载名称类似 `MarkdownReader-v1.1.0.apk` 的文件。
3. 按 Android 系统提示允许当前浏览器或文件管理器安装未知来源应用。
4. 安装完成后，选择包含 Markdown 文档和图片的目录。

首次公开版使用正式发布签名。如果你安装过早期调试版，请先卸载旧版再安装公开版；旧版的收藏和阅读位置不会迁移。

## 使用

1. 将包含 Markdown 文档与图片的文件夹保存到手机。
2. 点击右上角文件夹按钮并授权读取该目录。
3. 在首页打开文档，或使用全局搜索查找内容。
4. 在阅读页使用目录、文档内搜索、收藏和阅读设置。

应用只访问你主动选择并授权的目录，不会扫描其他文件。

## 隐私

- 不申请互联网权限。
- 没有账号、统计、广告或跟踪组件。
- 文档解析与本地图片读取都在设备上完成。
- 文档中的 HTTP/HTTPS 链接会交给系统浏览器处理。
- 已关闭 Android 系统云备份，收藏和阅读位置仅保存在本机应用数据中。

完整说明见 [PRIVACY.md](PRIVACY.md)。

## 从源码构建

需要 JDK 25 以及 Android SDK。源码兼容级别仍为 Java 17。

```powershell
$env:JAVA_HOME = "<Android Studio 的 jbr 目录>"
.\gradlew.bat assembleDebug
```

Debug APK 输出到：

```text
app/build/outputs/apk/debug/app-debug.apk
```

正式发布构建需要位于仓库外的签名属性文件。可参考 [keystore.properties.example](keystore.properties.example)，并通过环境变量指定：

```powershell
$env:MD_READER_KEYSTORE_PROPERTIES = "<签名属性文件路径>"
.\gradlew.bat assembleRelease
```

不要把真实密钥、`keystore.properties` 或密码提交到 Git。

## 发布

发布流程由 [.github/workflows/release.yml](.github/workflows/release.yml) 处理。推送形如 `v1.2.0` 的标签后，GitHub Actions 会：

1. 使用 JDK 25 构建 Release APK。
2. 从 GitHub Secrets 临时恢复发布密钥并签名。
3. 验证 APK 签名。
4. 生成 SHA-256 校验值。
5. 创建 GitHub Release 并上传 APK。

每次发布前应提升 `app/build.gradle.kts` 中的 `versionCode` 与 `versionName`。

## 项目结构

```text
app/src/main/java/      Android 应用代码
app/src/main/assets/    Markdown 渲染与第三方资源
app/src/main/res/       布局、图标与主题
.github/workflows/      自动签名发布流程
```

## 第三方组件

应用包含 markdown-it、Mermaid 和 Highlight.js。各自版权与许可证见 [THIRD_PARTY_NOTICES.txt](app/src/main/assets/THIRD_PARTY_NOTICES.txt)。

## 参与贡献

提交问题前请先搜索现有 issue。不要上传私人文档、客户资料、签名密钥或密码。参与方式见 [CONTRIBUTING.md](CONTRIBUTING.md)。

## 许可证

本项目使用 [Apache License 2.0](LICENSE)。
