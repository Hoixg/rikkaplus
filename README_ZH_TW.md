<div align="center">
  <img src="docs/icon.png" alt="RikkaPlus 圖示" width="96" />
  <h1>RikkaPlus · custom</h1>
  <p>基於 RikkaHub 的 Android AI 聊天用戶端，RikkaPlus 的早期分支。</p>
</div>

[English](README.md) · [简体中文](README_ZH_CN.md) · 繁體中文

`custom` 保留 RikkaPlus 早期原始碼與 3.0.0 版本。目前的開發與發布在 [`1.0` 分支](https://github.com/Hoixg/rikkaplus/tree/1.0) 進行。

## 下載安裝

- **目前版本** · [1.0 最新正式版](https://github.com/Hoixg/rikkaplus/releases/latest)
- **歷史版本** · [custom 3.0.0 發布說明](https://github.com/Hoixg/rikkaplus/releases/tag/3.0.0) · [ARM64](https://github.com/Hoixg/rikkaplus/releases/download/3.0.0/app-arm64-v8a-release.apk) · [通用版](https://github.com/Hoixg/rikkaplus/releases/download/3.0.0/app-universal-release.apk) · [x86_64](https://github.com/Hoixg/rikkaplus/releases/download/3.0.0/app-x86_64-release.apk)

3.0.0 需要 Android 8.0 或更新版本，套件名稱為 `me.rerere.rikkahub.custom`。1.0 分支的套件名稱為 `io.github.hoixg.rikkaplus`，會安裝為另一個應用程式。

## custom 現有功能

- **AI 對話** · 設定多個 AI 供應商與助理，傳送圖片和文件，切換訊息分支，呈現 Markdown、公式與 Mermaid 圖表。
- **上下文管理** · 查看 Token 用量，設定模型的上下文視窗，壓縮長對話並管理待傳訊息。
- **工作區與工具** · 在聊天中使用網路搜尋、MCP、本機 Linux 工作區與 Termux，也可設定排程來執行對話。
- **媒體創作** · 核准後可在聊天中產生圖片，也能在媒體創作頁透過相容的供應商產生圖片或影片。
- **記憶與備份** · 以 Markdown 管理助理記憶，支援本機匯出、WebDAV 與 S3 備份。

## 原始碼與意見回饋

使用 Kotlin 與 Jetpack Compose 開發，基於 [re-ovo](https://github.com/re-ovo) 與貢獻者維護的 [RikkaHub](https://github.com/rikkahub/rikkahub)，依循 [GNU AGPL v3 授權條款](LICENSE)。

[回報問題](https://github.com/Hoixg/rikkaplus/issues)時，請附上應用程式版本與分支。
