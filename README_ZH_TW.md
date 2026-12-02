<div align="center">
  <img src="docs/icon.png" alt="RikkaPlus 圖示" width="96" />
  <h1>RikkaPlus</h1>
  <p>支援工作區、瀏覽器工具與排程任務的 Android AI 聊天用戶端。</p>
</div>

[English](README.md) · [简体中文](README_ZH_CN.md) · 繁體中文

## 下載安裝

[**下載最新正式版 APK**](https://github.com/Hoixg/rikkaplus/releases/latest/download/app-github-release.apk) · [發布說明](https://github.com/Hoixg/rikkaplus/releases/latest) · [開發版](https://github.com/Hoixg/rikkaplus/releases/tag/1.0-nightly)

通用 APK 支援 ARM64 和 x86_64，需使用 Android 8.0 或更新版本。安裝後，在「設定 → 提供商」新增 AI 提供商，再選擇聊天模型。

## 主要功能

- **多模型聊天**。可設定 OpenAI、Anthropic、Google 及相容的提供商，依用途配置助理，傳送圖片和文件，支援語音輸入、訊息分支、待傳佇列及上下文壓縮。
- **工作區與終端機**。支援本機 Linux 工作區與遠端 SSH 工作區。本機工作區預設共用已安裝的工具，建立時也可選擇獨立環境。助理可使用 Termux 和 Shizuku。[工作區共用環境](docs/shared-workspace-environment.md)
- **瀏覽器與手機操作**。可手動使用內建瀏覽器，也可交由助理讀取和操作網頁。GitHub 版在 Android 11 及以上支援透過無障礙服務操作手機。[內建瀏覽器](docs/browser.md) · [手機操作](docs/phone-control.md)
- **排程任務**。在指定時間建立或繼續聊天，同一項任務可在指定日期、每天或每週設定多個執行時間。[排程任務](docs/scheduled-tasks.md)
- **媒體創作**。透過相容的提供商產生圖片或影片，也能在聊天中核准並開始創作。[聊天媒體創作](docs/chat-media-creation.md)
- **MCP 與資料備份**。可為助理連接 MCP 工具，並透過本機匯出、WebDAV 或 S3 備份聊天記錄、附件與工作區檔案。[MCP 管理](docs/mcp-management.md)

## 分支與意見回饋

`1.0` 是目前的開發與發布分支。回報問題時請附上應用程式版本與重現步驟。[問題回報](https://github.com/Hoixg/rikkaplus/issues) · [開發指引](AGENTS.md)

`custom` 已停止維護，3.0.0 安裝套件仍可下載。目前版本使用獨立套件名稱 `io.github.hoixg.rikkaplus`。[歷史分支](https://github.com/Hoixg/rikkaplus/tree/custom)

RikkaPlus 基於 re-ovo 與貢獻者開發的 RikkaHub。瀏覽器改編了 Kelivo 的 DOM 自動化指令碼，並參考 Operit 的 WebView 架構。終端機與 Shizuku 的元件來源見各自說明。[RikkaHub](https://github.com/rikkahub/rikkahub) · [瀏覽器](docs/browser.md) · [終端機](terminal/README.md) · [Shizuku](docs/shizuku.md) · [GNU AGPL v3 授權條款](LICENSE)
