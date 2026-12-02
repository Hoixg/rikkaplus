<div align="center">
  <img src="docs/icon.png" alt="RikkaPlus 图标" width="96" />
  <h1>RikkaPlus</h1>
  <p>支持工作区、浏览器工具和定时任务的 Android AI 聊天客户端。</p>
</div>

[English](README.md) · 简体中文 · [繁體中文](README_ZH_TW.md)

## 下载安装

[**下载最新正式版 APK**](https://github.com/Hoixg/rikkaplus/releases/latest/download/app-github-release.apk) · [发布说明](https://github.com/Hoixg/rikkaplus/releases/latest) · [开发版](https://github.com/Hoixg/rikkaplus/releases/tag/1.0-nightly)

通用 APK 支持 ARM64 和 x86_64，要求 Android 8.0 或更高版本。安装后，在「设置 → 提供商」添加 AI 提供商，再选择聊天模型。

## 主要功能

- **多模型聊天**。可配置 OpenAI、Anthropic、Google 及兼容的提供商，按场景设置助手，发送图片和文档，支持语音输入、消息分支、待发队列和上下文压缩。
- **工作区与终端**。支持本地 Linux 工作区和远程 SSH 工作区。本地工作区默认共享已安装的工具，创建时也可选择独立环境。助手可接入 Termux 和 Shizuku。[工作区共享环境](docs/shared-workspace-environment.md)
- **浏览器与手机操作**。可手动使用内置浏览器，也可交给助手读取和操作网页。GitHub 版在 Android 11 及以上支持基于无障碍服务的手机操作。[内置浏览器](docs/browser.md) · [手机操作](docs/phone-control.md)
- **定时任务**。按指定时间新建或继续聊天，同一个任务可在指定日期、每天或每周设置多个执行时间。[定时任务](docs/scheduled-tasks.md)
- **媒体创作**。使用兼容的提供商生成图片或视频，也可在聊天中审批并发起创作。[聊天媒体创作](docs/chat-media-creation.md)
- **MCP 与数据备份**。可为助手接入 MCP 工具，并通过本地导出、WebDAV 或 S3 备份聊天记录、附件和工作区文件。[MCP 管理](docs/mcp-management.md)

## 分支与反馈

`1.0` 是当前开发和发布分支。反馈问题时请附上应用版本和复现步骤。[问题反馈](https://github.com/Hoixg/rikkaplus/issues) · [开发指引](AGENTS.md)

`custom` 已停止维护，3.0.0 安装包仍可下载。当前版本使用独立包名 `io.github.hoixg.rikkaplus`。[历史分支](https://github.com/Hoixg/rikkaplus/tree/custom)

RikkaPlus 基于 re-ovo 与贡献者开发的 RikkaHub。浏览器改编了 Kelivo 的 DOM 自动化脚本，并参考 Operit 的 WebView 架构。终端和 Shizuku 的组件来源见各自说明。[RikkaHub](https://github.com/rikkahub/rikkahub) · [浏览器](docs/browser.md) · [终端](terminal/README.md) · [Shizuku](docs/shizuku.md) · [GNU AGPL v3 许可证](LICENSE)
