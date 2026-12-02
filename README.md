<div align="center">
  <img src="docs/icon.png" alt="RikkaPlus icon" width="96" />
  <h1>RikkaPlus · 1.0</h1>
  <p>An Android AI chat client with workspaces, browser tools, and scheduled tasks.</p>
</div>

English · [简体中文](README_ZH_CN.md) · [繁體中文](README_ZH_TW.md)

[**Download the latest stable APK**](https://github.com/Hoixg/rikkaplus/releases/latest/download/app-github-release.apk) · [Release notes](https://github.com/Hoixg/rikkaplus/releases/latest) · [Development builds](https://github.com/Hoixg/rikkaplus/releases/tag/1.0-nightly)

## The `1.0` branch

`1.0` is the main development and release branch of RikkaPlus. It follows RikkaHub upstream and maintains RikkaPlus features such as Linux and SSH workspaces, browser tools, and scheduled tasks. [RikkaHub upstream](https://github.com/rikkahub/rikkahub)

The app uses the package ID `io.github.hoixg.rikkaplus`. The universal APK supports ARM64 and x86_64 on Android 8.0 and later.

## Features

- **Chat with different AI models.** Configure OpenAI, Anthropic, Google, and compatible providers. Customize assistants, send images and documents, dictate messages, switch between message branches, queue messages, and compact long conversations.
- **Work with files and terminals.** Create local Linux or remote SSH workspaces. Local workspaces share installed tools by default and can use a separate environment when created. Termux and Shizuku are available as assistant tools. [Shared workspace environment](docs/shared-workspace-environment.md)
- **Browse and use Android apps from chat.** The built-in browser lets you browse manually or hand the page to your assistant. The GitHub build also supports Phone Use through Android accessibility on Android 11 and later. [Browser](docs/browser.md) · [Phone Use](docs/phone-control.md)
- **Schedule conversations.** Run a new or existing conversation at selected times, including multiple times on a given date or each day or week. [Scheduled tasks](docs/scheduled-tasks.md)
- **Generate images and videos.** Use Media Creation with a compatible provider, or approve generation requests directly in chat. [Chat media creation](docs/chat-media-creation.md)
- **Search and connect tools.** Use web search in chat and connect MCP servers to assistants. [MCP management](docs/mcp-management.md)
- **Back up app data.** Back up chats, attachments, and workspace files through local export, WebDAV, or S3.

## Historical branches

- **`custom`** was the original RikkaPlus branch and is no longer maintained. It retains the early source code and 3.0.0 packages. That release uses the package ID `me.rerere.rikkahub.custom` and installs separately from the current app. [Source](https://github.com/Hoixg/rikkaplus/tree/custom) · [3.0.0 release](https://github.com/Hoixg/rikkaplus/releases/tag/3.0.0)
- **`master`** preserves an older snapshot of RikkaHub upstream for reference. [Source](https://github.com/Hoixg/rikkaplus/tree/master)

## Feedback and credits

Include your app version and steps to reproduce when reporting an issue. [Issues](https://github.com/Hoixg/rikkaplus/issues) · [Contributor notes](AGENTS.md)

RikkaPlus is based on RikkaHub by re-ovo and its contributors. The browser adapts Kelivo’s DOM automation and draws on Operit’s WebView architecture. Terminal and Shizuku component credits are in their respective notes. [RikkaHub](https://github.com/rikkahub/rikkahub) · [Browser](docs/browser.md) · [Terminal](terminal/README.md) · [Shizuku](docs/shizuku.md) · [GNU AGPL v3 license](LICENSE)
