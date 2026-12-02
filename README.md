<div align="center">
  <img src="docs/icon.png" alt="RikkaPlus icon" width="96" />
  <h1>RikkaPlus · custom</h1>
  <p>The original RikkaPlus branch, an Android AI chat client based on RikkaHub.</p>
</div>

English · [简体中文](README_ZH_CN.md) · [繁體中文](README_ZH_TW.md)

The `custom` branch preserves the original RikkaPlus codebase and its 3.0.0 release. Current development and releases are on [the `1.0` branch](https://github.com/Hoixg/rikkaplus/tree/1.0).

## Download

- **Current RikkaPlus** · [Latest 1.0 release](https://github.com/Hoixg/rikkaplus/releases/latest)
- **Original RikkaPlus** · [3.0.0 release notes](https://github.com/Hoixg/rikkaplus/releases/tag/3.0.0) · [ARM64](https://github.com/Hoixg/rikkaplus/releases/download/3.0.0/app-arm64-v8a-release.apk) · [Universal](https://github.com/Hoixg/rikkaplus/releases/download/3.0.0/app-universal-release.apk) · [x86_64](https://github.com/Hoixg/rikkaplus/releases/download/3.0.0/app-x86_64-release.apk)

Version 3.0.0 requires Android 8.0 or later. Its application ID is `me.rerere.rikkahub.custom`. The 1.0 build uses `io.github.hoixg.rikkaplus` and installs as a separate app.

## Features in custom

- **Chat** · Configure multiple AI providers and assistants, send images and documents, branch conversations, and render Markdown, equations and Mermaid diagrams.
- **Conversation context** · See token usage, set model context limits, compact long conversations and manage queued messages.
- **Tools** · Use web search, MCP, a local Linux workspace or Termux from chat. Scheduled tasks can run conversations at set times.
- **Media creation** · Generate images from chat after approval. Use the Media Creation screen to generate images or videos with a compatible provider.
- **Memory and backup** · Organize assistant memories as Markdown, export data locally, and back up through WebDAV or S3.

## Source and feedback

Built with Kotlin and Jetpack Compose. Based on [RikkaHub](https://github.com/rikkahub/rikkahub) by [re-ovo](https://github.com/re-ovo) and its contributors. Licensed under [GNU AGPL v3](LICENSE).

When [reporting an issue](https://github.com/Hoixg/rikkaplus/issues), include the app version and branch.
