<div align="center">
  <img src="docs/icon.png" alt="RikkaPlus 圖示" width="96" />
  <h1>RikkaPlus · 1.0</h1>
  <p>支援工作區、瀏覽器工具與排程任務的 Android AI 聊天用戶端。</p>
</div>

[English](README.md) · [简体中文](README_ZH_CN.md) · 繁體中文

[**下載最新正式版 APK**](https://github.com/Hoixg/rikkaplus/releases/latest/download/app-github-release.apk) · [發布說明](https://github.com/Hoixg/rikkaplus/releases/latest) · [開發版](https://github.com/Hoixg/rikkaplus/releases/tag/1.0-nightly)

## 1.0 分支

`1.0` 是 RikkaPlus 目前的開發與發布分支。它持續同步 RikkaHub 上游，並維護本機和 SSH 工作區、內建瀏覽器、排程任務等擴充功能。[RikkaHub 上游](https://github.com/rikkahub/rikkahub)

應用程式的套件名稱為 `io.github.hoixg.rikkaplus`。正式版為單一通用 APK，支援 ARM64 和 x86_64，需要 Android 8.0 或更新版本。

## 主要功能

- **多模型聊天**。可設定 OpenAI、Anthropic、Google 及相容的提供商，依用途配置助理，傳送圖片和文件，支援語音輸入、訊息分支、待傳佇列及上下文壓縮。
- **工作區與終端機**。支援本機 Linux 工作區與遠端 SSH 工作區。本機工作區預設共用已安裝的工具，建立時也可選擇獨立環境。助理可使用 Termux 和 Shizuku。[工作區共用環境](docs/shared-workspace-environment.md)
- **瀏覽器與手機操作**。可手動使用內建瀏覽器，也可交由助理讀取和操作網頁。GitHub 版在 Android 11 及以上支援透過無障礙服務操作手機。[內建瀏覽器](docs/browser.md) · [手機操作](docs/phone-control.md)
- **排程任務**。在指定時間建立或繼續聊天，同一項任務可在指定日期、每天或每週設定多個執行時間。[排程任務](docs/scheduled-tasks.md)
- **媒體創作**。透過相容的提供商產生圖片或影片，也能在聊天中核准並開始創作。[聊天媒體創作](docs/chat-media-creation.md)
- **搜尋與 MCP**。可在聊天中使用網路搜尋，也可為助理連接 MCP 工具。[MCP 管理](docs/mcp-management.md)
- **資料備份**。支援本機匯出、WebDAV 和 S3，可備份聊天記錄、附件與工作區檔案。

## 歷史分支

- **`custom`** 是早期的 RikkaPlus 客製分支，現已停止維護。分支保留早期原始碼和 3.0.0 安裝套件。舊版套件名稱為 `me.rerere.rikkahub.custom`，可與目前版本分開安裝。[原始碼](https://github.com/Hoixg/rikkaplus/tree/custom) · [3.0.0 發布頁](https://github.com/Hoixg/rikkaplus/releases/tag/3.0.0)
- **`master`** 保留早期的 RikkaHub 上游原始碼快照，供查閱。[原始碼](https://github.com/Hoixg/rikkaplus/tree/master)

## 意見回饋與致謝

回報問題時請附上應用程式版本與重現步驟。[問題回報](https://github.com/Hoixg/rikkaplus/issues) · [開發指引](AGENTS.md)

RikkaPlus 基於 re-ovo 與貢獻者開發的 RikkaHub。瀏覽器改編了 Kelivo 的 DOM 自動化指令碼，並參考 Operit 的 WebView 架構。終端機與 Shizuku 的元件來源見各自說明。[RikkaHub](https://github.com/rikkahub/rikkahub) · [瀏覽器](docs/browser.md) · [終端機](terminal/README.md) · [Shizuku](docs/shizuku.md) · [GNU AGPL v3 授權條款](LICENSE)
