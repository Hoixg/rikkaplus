<div align="center">
  <img src="docs/icon.png" alt="RikkaPlus 图标" width="96" />
  <h1>RikkaPlus · custom</h1>
  <p>基于 RikkaHub 的 Android AI 聊天客户端，RikkaPlus 的早期分支。</p>
</div>

[English](README.md) · 简体中文 · [繁體中文](README_ZH_TW.md)

`custom` 保留 RikkaPlus 早期源码和 3.0.0 版本。当前开发和发布在 [`1.0` 分支](https://github.com/Hoixg/rikkaplus/tree/1.0) 进行。

## 下载安装

- **当前版本** · [1.0 最新正式版](https://github.com/Hoixg/rikkaplus/releases/latest)
- **历史版本** · [custom 3.0.0 发布说明](https://github.com/Hoixg/rikkaplus/releases/tag/3.0.0) · [ARM64](https://github.com/Hoixg/rikkaplus/releases/download/3.0.0/app-arm64-v8a-release.apk) · [通用版](https://github.com/Hoixg/rikkaplus/releases/download/3.0.0/app-universal-release.apk) · [x86_64](https://github.com/Hoixg/rikkaplus/releases/download/3.0.0/app-x86_64-release.apk)

3.0.0 要求 Android 8.0 或更高版本，包名为 `me.rerere.rikkahub.custom`。1.0 分支的包名为 `io.github.hoixg.rikkaplus`，安装后是独立的应用。

## custom 已有功能

- **AI 对话** · 配置多个 AI 供应商与助手，发送图片和文档，切换消息分支，渲染 Markdown、公式和 Mermaid 图表。
- **上下文管理** · 查看 Token 用量，设置模型的上下文窗口，压缩长对话并管理待发消息。
- **工作区与工具** · 在聊天中使用网络搜索、MCP、本地 Linux 工作区和 Termux，也可以设置定时任务来运行对话。
- **媒体创作** · 审批后可在聊天中生成图片，也可在媒体创作页用兼容的供应商生成图片或视频。
- **记忆与备份** · 以 Markdown 管理助手记忆，支持本地导出、WebDAV 和 S3 备份。

## 源码与反馈

使用 Kotlin 和 Jetpack Compose 开发，基于 [re-ovo](https://github.com/re-ovo) 与贡献者维护的 [RikkaHub](https://github.com/rikkahub/rikkahub)，遵循 [GNU AGPL v3 许可证](LICENSE)。

[反馈问题](https://github.com/Hoixg/rikkaplus/issues)时，请附上应用版本与分支。
