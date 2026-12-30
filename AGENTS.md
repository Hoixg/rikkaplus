# Repository Guidelines

## Project Overview

RikkaPlus is a native Android LLM chat client based on RikkaHub that supports switching between different AI providers
for conversations.
Built with Jetpack Compose, Kotlin, and follows Material 3 Expressive (MD3 Expressive) design language.

## Design Language

The UI follows Material 3 Expressive. New and reworked screens should match it rather than the older baseline
Material 3 look (cards with dividers, plain forms).

- The app theme is `MaterialExpressiveTheme` (app/src/main/java/me/rerere/rikkahub/ui/theme/Theme.kt); prefer the
  expressive variants of components, shapes (`MaterialShapes`), emphasized typography (e.g. `titleSmallEmphasized`)
  and motion from `androidx.compose.material3` over hand-rolled equivalents.
- Settings-style and form pages use segmented groups via `CardGroup` (
  app/src/main/java/me/rerere/rikkahub/ui/components/ui/CardGroup.kt) instead of a card with dividers.
- Favor larger corner radii, filled/tonal containers, and whole-row click targets.
- Assistant local tools use upstream Phone Use and retain the Media Creation switch without duplicate global settings shortcuts. Phone Use follows upstream setup through Android accessibility and the existing floating-window preference; do not restore the old Phone Control settings page.
- Phone Use tool cards display upstream action-specific titles and icons; retain MCP and Termux renderer registrations when merging the shared tool registry.
- The chat input shows a terminal shortcut immediately before the plus button when enabled in General preferences and its bound workspace supports a terminal. The terminal and workspace shortcuts have independent switches. Reuse the workspace shortcut style and existing workspace terminal route.
- Quick messages follow upstream behavior: a tap appends with a separating newline when needed; a long press replaces the input text. Preserve queued-message draft restoration and attachment protection when merging `ChatInputState`.
- The workspace list's top-right Shared Environment entry shows usage and Rootfs, with installed tools behind a compact count row. Open the searchable tool list within the same sheet. The legacy environment cleanup feature has been removed.
- Local workspace storage mounts apply per workspace to file tools, shell commands and new terminals, including shared and independent environments. Preserve the existing shared Rootfs and per-workspace temporary directories; SSH continues using its remote environment. Keep existing database schemas unchanged and append migrations after this branch's current version.

## Build, Test, and Development Commands

```bash
./gradlew assembleGithubDebug    # 构建 GitHub 渠道的 Debug APK
./gradlew assembleGithubRelease  # 仅供云端工作流构建 GitHub Release APK
./gradlew buildAll               # 云端仅构建一个 GitHub Release 通用 APK
./gradlew test                   # 运行所有模块的 JVM 单元测试
./gradlew lint                   # 运行 Android Lint
./gradlew spotlessApply          # 用 ktlint 格式化相对 origin/master 改动过的 Kotlin 文件
./gradlew spotlessCheck          # 只检查格式不改文件
```

## Branch, commits and releases

Build Debug APKs locally when explicitly requested. Build Release APKs through GitHub Actions
`release.yml` on branch `1.0` with `variant=release`; do not run Release packaging locally unless the user
explicitly changes this preference. Local compilation, resource checks and JVM tests remain allowed.
Ordinary commit-and-build requests keep the version unchanged and use workflow_dispatch without publishing a tag.

The active development branch is `1.0`. Keep the historical `custom` branch on GitHub; do not recreate a local
`custom` checkout unless the user requests it. Preserve the removal of the Web server when syncing upstream.

The `1.0` application ID is `io.github.hoixg.rikkaplus` (`.debug` for Debug). The Debug build type sets the installed
application label to `RikkaPlus Debug` through `appLabel`; Release keeps `@string/app_name` (`RikkaPlus`).
Debug uses the user-supplied goggles-and-wrench rabbit artwork through `app/src/debug/res` overlays; preserve its
source at `tools/branding/launcher-debug-source.jpg` and the existing Release artwork. Both use the branding generator.
Build only the universal APK
containing ARM64 and x86_64. Each build request produces exactly one APK: Release by default, or Debug only when
explicitly requested. Never build extra variants, per-ABI APKs, or Play AABs alongside it. `buildAll` also builds
only the GitHub Release universal APK. Cloud uploads use the APK path produced by the build, and release pages
must contain exactly one APK. Daily builds remove obsolete APK attachments from `1.0-nightly`; keep historical
versioned releases unchanged. Release signing uses ignored `signing-1.0.properties`; cloud builds use dedicated
`KEY_BASE64_1_0` / `SIGNING_CONFIG_1_0` secrets. Never fall back to the historical custom signing configuration.

Successful completion of Gradle or GitHub Actions is sufficient for APK delivery. Use the produced APK directly.
Locally keep only the latest successfully built installer in `../artifacts/`. After the replacement APK is available
there, remove older installers, downloaded build-artifact ZIPs and extracted APK duplicates.

Use Chinese commit subjects in the form `type(scope): 改动摘要`. Explain the changes and their reason in the body
when needed. After pushing, report the changes, verification result and commit hash in Chinese. Do not rewrite
published commits merely to improve their wording.

Build workflows:

- `daily-build.yml`: daily signed development builds published as `1.0-nightly`; skip if the source has not changed.
- `release.yml`: manual Debug/Release cloud builds uploaded as Actions artifacts. Tags `1.0-v<versionName>` publish
  an explicitly versioned release. Keep these tags separate from the historical custom releases.
- Use `docs/releases/<versionName>.md` for curated Chinese release notes. Describe user-visible changes by category;
  avoid generic merge titles. The workflow falls back to categorized commit subjects and bodies.

When the user says only `提交`, prepare the next rebuild release: review local changes, sync upstream while preserving
the rebuild's changes, increment the final versionName component and versionCode, verify the necessary code, commit
and push `1.0`, then create an annotated `1.0-v<versionName>` tag. Verify the tag is unused first. Wait for the workflow
and APK assets before reporting a successful release. Ordinary push requests do not publish a version tag.

For local verification, leave CPU headroom: use roughly half the available logical cores, below-normal priority where
supported, and a small Gradle worker limit. Prefer focused checks and avoid repeated full builds. Never commit signing
keys, passwords, Google Services configuration, or generated build metadata.

App 有一个 `distribution` 维度的 product flavor：`github`（默认）和 `play`，共用同一个 applicationId。
渠道差异用 `BuildConfig.IS_PLAY_STORE` 判断（如 Play 版不检查更新、不显示更新提醒）。

## Upstream merge boundaries

Read `docs/upstream-sync.md` before syncing upstream. The built-in Web server is intentionally removed from `1.0`.
Phone control now uses upstream Phone Use (`25b70392`), including its GitHub-only Android 11+ service, single `phone_use` tool, floating-window integration and restrictions; see `docs/phone-control-sources.md`. Alipay (`com.eg.android.AlipayGphone`) and WeChat (`com.tencent.mm`) are explicitly exempt from the blocked-app list at the user's request; preserve both exceptions during upstream syncs. Do not restore the removed ExTV-based framework, old tools, global AI/approval settings or dedicated settings page. Preserve the existing assistant selection's `phone_control` serialization identifier on `LocalToolOption.PhoneUse` so stored assistant data is not reset; no new database or parallel legacy execution path is needed.
Phone Use can launch and operate RikkaPlus itself. Include RikkaPlus application windows in the screen tree and keep the background control overlay excluded.
Never restore `web/`, `web-ui/`, the app's `web` source/test packages, server settings/routes/startup hooks, or direct
Web-server-only JWT / JmDNS dependencies. Keep the OAuth loopback callback receiver and its Ktor Core/CIO dependencies
required for subscription sign-in. Resolve upstream modify/delete conflicts by keeping these deletions, and
discard newly added server files even when Git reports no conflict. Check newly added locale resources for orphaned
server strings. Keep WebView/HTML/Markdown previews, web search, WebDAV, MCP, SSH and their client networking support.
Run the documented removal checks before committing an upstream merge.

Keep the standalone AI Translator removed during upstream merges, including its page, chat drawer and profile entries,
launcher shortcut, navigation and dedicated resources. Use the shared translation service for chat messages and
retain the history table for databases created before the standalone page was removed.

Keep the standalone Image Generation page, its entries and its dedicated provider operations removed during upstream merges.
Use Media Creation for image and video creation.

## Backup and restore

Keep local ZIP, WebDAV and S3 backup/restore. Backup content uses a shared group of full-width switch rows for
chat records, files and workspace files. Allow labels to wrap, put workspace-only help under its own row, and
group local import and export actions separately from the backup content.
Imports from other apps (ChatBox, Cherry Studio and DeepSeek), their dedicated parsers, UI and strings are removed;
do not restore them during upstream merges.

## In-app browser

Read `docs/browser.md` before changing the browser. The chat plus menu opens a standalone full-screen browser;
assistant local tools independently enable its single `browser` tool. Reuse Android WebView, DownloadManager,
WorkspaceRepository, FilesManager and existing assistant settings. Tabs belong to conversations while website
cookies are shared; tool calls must never target another conversation's tabs or dialogs. Retain the limit of
three live native views and three AI-created tabs per chat, with idle views released independently of saved tabs.
Browser metadata uses `filesDir/browser/state.json` through AtomicFile; do not add a database, server, external
browser APK or parallel browser framework. Retain Kelivo DOM attribution and the existing workspace previews.
Browser screenshots use CSS viewport coordinates and do not change Phone Use screenshots or gestures.
The browser home contains only a centered web-search field. Never place bookmarks, history, introductory text
or library filters on the home page. Keep the address bar at the top and navigation controls at the bottom.
Refresh/stop is inside the address field; the bottom groups back/forward, new tab, tab count and the menu.
Tabs use adaptive title/site cards without extra screenshot captures. Loading progress overlays the address
field and never adds height above the WebView. Bookmarks,
history and downloads stay in their own panels. Browser settings use grouped search/browsing/advanced/site-data
sections with a fixed save button; website data cleanup belongs there and retains its existing confirmation.
AI status is a compact overlay inside the browser viewport; never resize the page when it appears. Gesture
feedback uses a separate Canvas above the native view and uses CSS viewport coordinates. Keep it independent
of Phone Use and out of browser screenshots. The page bridge delivers script results and visual coordinates only;
it exposes no native operations. Follow Kelivo's DOM-ready navigation waits and asynchronous result callbacks;
do not restore loading-flag polling, result-slot polling or fixed startup delays. Chat summaries show one
clickable page card for navigation actions; do not repeat raw URLs and open buttons for every browser step.
Keep progress separate from page/metadata state so only the compact address bar observes it. Do not flush cookies
on the UI thread or reset the user agent when unrelated settings change. Let WebView handle verification subframes
and normal embedded documents; retain the workspace-only resource interception and the existing login profile.

## Scheduled tasks

The `1.0` scheduled-task feature is an independent implementation in `data/automation` and
`ui/pages/extensions/automation`; read `docs/scheduled-tasks.md` before changing it. The `automation_task` and
`automation_run` tables contain only this branch's data. Do not import historical custom task/job schemas,
Worker shims, migration chains, or timed approvals. Reuse ChatService,
ConversationSession, existing model/assistant pickers, and the normal agent tool approvals. Scheduled executions
can query tasks and may queue only existing tasks that the user selected in the source task's editor. Check the selected
IDs before approval and at enqueue time. Triggered runs cannot trigger another task. Model overrides must not change
the assistant or conversation default.
Compression shares the session job slot with generation; queued messages and scheduled executions must wait for it to finish.
AI task updates accept only changed definition fields, including partial schedule fields, and retain omitted values.
Apply multiple prompt edits in order in one `update` with `prompt_edits`, reusing the workspace's `replaceText`.
Keep base instructions and named execution prompts in the same definition and run snapshots. Give the agent prompt
names at runtime and return a single named body from the active snapshot through the scheduled task tool.
Create, update, delete and run each use one final operation. Read the latest per-action approval exemptions
from Settings/DataStore. Freeze the prepared definition and changed fields before applying the normal approval policy,
then recheck task ownership and revision at execution through the existing repository.
Show changed fields and bounded red/green snippets directly in chat only while a task edit awaits approval. Use the shared chat
approval buttons and show a compact result after execution. Reuse the workspace diff renderer and keep task detail,
schedule editing and history presentation separate.

## Module Structure

- **app**: Main application module with UI, ViewModels, and core logic
- **ai**: AI SDK abstraction layer for different providers (OpenAI, Google, Anthropic)
- **common**: Common utilities and extensions
- **document**: Document parsing module for handling PDF, DOCX, PPTX, and EPUB files
- **material3**: Material color utility extensions used by the app UI
- **ui**: Reusable Compose UI components that do not depend on app logic
- **search**: Search functionality SDK for multiple providers (Exa, Tavily, Zhipu, Bing, Brave, SearXNG, and others)
- **speech**: Speech module for TTS and ASR implementations
- **workspace**: Per-workspace project files with a shared local Linux environment by default and an independent environment option at creation; SSH workspaces use their remote environment.
- **terminal**: Terminal emulator core taken from termux-app's `terminal-emulator` (package `com.termux.terminal`, kept
  binary compatible with the `terminal-view` aar). `TerminalSession` runs over a `TerminalTransport`: local PRoot
  terminals use `LocalPtyTransport`, SSH and cloud sandbox workspaces use the app's `RemoteTerminalTransport`. Origin and local
  changes are listed in terminal/README.md.

## Concepts

- **Assistant**: An assistant configuration with system prompts, model parameters, and conversation isolation. Each
  assistant maintains its own settings including context size, custom headers, tools, memory options, regex
  transformations, and prompt injections (mode/lorebook). Assistants provide isolated chat environments with specific
  behaviors and capabilities. (app/src/main/java/me/rerere/rikkahub/data/model/Assistant.kt)

- **Conversation**: A persistent conversation thread between the user and an assistant. Each conversation maintains a
  list of MessageNodes in a tree structure to support message branching, along with metadata like title, creation time,
  update time, pin status, chat suggestions, optional conversation-level system prompt, and prompt injection bindings.
  Once a conversation is persisted it also holds a `ConversationConfig` snapshot (chat model, reasoning level, search,
  MCP servers, workspace, skills) taken from the assistant; from then on chat-page changes to those settings stay on
  the conversation, and code should read them through `Settings.getAssistantOf(conversation)` /
  `Settings.getChatModelOf(conversation)` instead of the assistant directly. Once loaded, the in-memory
  `ConversationSession` is the single source of truth: change a conversation through `ChatService` (which applies
  `session.update { latest -> ... }` and then `flush()`), never by saving a whole `Conversation` snapshot or one read
  back from the database; deleting also goes through `ChatService` so a running generation cannot re-insert it. (
  app/src/main/java/me/rerere/rikkahub/data/model/Conversation.kt,
  app/src/main/java/me/rerere/rikkahub/data/model/ConversationConfig.kt,
  app/src/main/java/me/rerere/rikkahub/service/ConversationSession.kt)

- **UIMessage**: A platform-agnostic message abstraction that encapsulates chat messages with different types of content
  parts (text, images, documents, reasoning, tool calls/results, etc.). Each message has a role (USER, ASSISTANT,
  SYSTEM, TOOL), creation timestamp, model ID, token usage information, and optional annotations. UIMessages support
  streaming updates through chunk merging. (ai/src/main/java/me/rerere/ai/ui/Message.kt)

- **MessageNode**: A container holding one or more UIMessages to implement message branching functionality. Each node
  maintains a list of alternative messages and tracks which message is currently selected (selectIndex). This enables
  users to regenerate responses and switch between different conversation branches, creating a tree-like conversation
  structure. (app/src/main/java/me/rerere/rikkahub/data/model/Conversation.kt)

- **Message Transformer**: A pipeline mechanism for transforming messages before sending to AI providers (
  InputMessageTransformer) or after receiving responses (OutputMessageTransformer). Transformers can modify message
  content, add metadata, apply templates, handle special tags, convert formats, and perform OCR. Common transformers
  include:
  - TemplateTransformer: Apply Pebble templates to user messages with variables like time/date
  - ThinkTagTransformer: Extract `<think>` tags and convert to reasoning parts
  - RegexOutputTransformer: Apply regex replacements to assistant responses
  - DocumentAsPromptTransformer: Convert document attachments to text prompts
  - Base64ImageToLocalFileTransformer: Convert base64 images to local file references
  - OcrTransformer: Perform OCR on images to extract text

  Output transformers support `visualTransform()` for UI display during streaming and `onGenerationFinish()` for final
  processing after generation completes.
  (app/src/main/java/me/rerere/rikkahub/data/ai/transformers/Transformer.kt)

## Internationalization

- String resources are usually located in `app/src/main/res/values*/strings.xml`; feature modules such as `search`
  may also maintain their own `values*/strings.xml`
- Use `stringResource(R.string.key_name)` in Compose
- Page-specific strings should use page prefix (e.g., `setting_page_`)
- If the user does not explicitly request localization, prioritize implementing functionality without considering
  localization. (e.g `Text("Hello world")`)
- Add, translate or clean up strings with the `tools/i18n` CLI (Bun); see the `i18n-localization` skill.
