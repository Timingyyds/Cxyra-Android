# Cxyra

**一个跑在 Android 手机上的 AI Agent 客户端。** 纯 Kotlin + Jetpack Compose 写成的原生应用：玻璃拟态 UI、可插拔 MCP 工具、虚拟屏手机操控、设备端终端与浏览器自动化。

> 本仓库只包含**源码**。构建需要的大体积二进制（内置终端引导环境、语音识别模型、ffmpeg）不在仓库里，见 [构建](#构建)。

---

## 亮点一：UI

原生 Jetpack Compose 界面，玻璃拟态材质贯穿全局，亮暗双主题、可拖拽面板、过程可视。

| 能力 | 实现 |
| --- | --- |
| 玻璃拟态 / 毛玻璃 | `ui/liquid/` 里的 `Vibrancy`、`Lens`、`FlatBackdrop`，基于 MIUIX blur + Haze 实时背景模糊，面板与弹层随滚动透出背后内容 |
| 设计令牌 | `ui/Theme.kt` 里一整套 `Palette` / 字号 / 圆角 / 缓动曲线，亮暗两套主题，从 CSS 变量 1:1 抄来的色阶 |
| 图标系统 | `ui/Icons.kt` `Icons2.kt` `Icons3.kt` `LucideAll.kt` `LingxiIcons.kt` `ChatcnIcons.kt` `ReplyIcons.kt` — 内置上千枚矢量图标，按名字取用 |
| 开场动画 | `assets/particle/particle-title.html` + `LogoBurst.kt`：粒子粒子汇聚成标题（WebView 渲染，与 Compose 无缝衔接） |
| 过程流 | `AgentTrace.kt` `TaskThinkingOverlay.kt` `TaskToastOverlay.kt`：工具调用逐条展开、逐行生长，可回看每一步 |
| 生成式 UI | `GenUI.kt` + 内置 `render_ui` 工具：模型直接输出图表/流程/对比卡，客户端渲染成可交互卡片 |
| 面板体系 | `Sidebar` `CodePanel` `BrowserPanel` `ChangedFilesPanel` `GitGraph` `RepoMap` `PermissionsPanel` `RootPanel` `McpServersPage` `VisualStylePanel` — 全部可拖拽调宽（`Resizable.kt`） |
| 细节 | 自定义光标 `AgentCursor`、任务通知 `TaskNotifier`、文件类型图标 `FileTypeIcons`、语法高亮 `SyntaxHighlight`、滑块 `Slider.kt` |

界面结构：`ChatApp.kt`（根）→ `ChatScreen.kt`（会话，3700 行，主战场）→ `ModelPicker` / `Menus` / `SettingsModal` 等浮层。

---

## 亮点二：手机 MCP 控制

不是"把手机当屏幕截图"，而是真的把手机变成 Agent 的手脚。

### 虚拟屏（VirtualDisplay）

默认把目标 App 拉到**虚拟屏**里跑 —— 不抢主屏焦点、不打断你正在做的事，Agent 在里面点按滑动，屏幕上看不到任何弹窗乱飞。`VirtualScreenOverlay.kt` + `PhoneControl.kt` 里的 `VirtualDisplayController` 负责这层隔离；需要真人操作时可一键切回主屏直控。

### 无障碍 + adb 两条通道

- **无障碍服务**（`CxyraAccessibilityService.kt`）：读屏文字、按文字点击、`ACTION_SET_TEXT` 直接把文字写进输入框（不用剪贴板，不污染你的剪贴板）。
- **无线调试**（`WirelessDebug.kt` `WirelessDebugPanel.kt`，基于 libadb-android）：设备端自带 ADB 客户端，能做配对、TLS 连接、`adb shell` —— 等价于在电脑上敲 adb，不需要电脑。
- **root shell**（`RootShell.kt` `RootManager.kt` `RootKeepAlive.kt`）：授权后可直接读写 `/data`、改系统设置。

### 标准 MCP 协议

`mcp/McpClient.kt` `mcp/McpConfig.kt` 支持 **stdio / HTTP / SSE** 三种传输，配置格式与 Claude Desktop、Cursor、mcp-hub 完全一致，可以直接互相粘贴：

```json
{
  "mcpServers": {
    "files":  { "command": "npx", "args": ["-y", "@modelcontextprotocol/server-filesystem", "/sdcard"] },
    "remote": { "url": "https://example.com/mcp", "headers": { "Authorization": "Bearer xxx" } }
  }
}
```

外部 MCP 工具会自动挂进模型工具表（`mcp__<server>__<tool>`），和内置工具同等对待。

### 内置工具集（47 个）

| 分组 | 工具 |
| --- | --- |
| 文件 | `read` `write` `edit` `glob` `grep` |
| 执行 | `shell` `root_shell` `adb_status` `adb_shell` `adb_reconnect` `job_output` `job_list` `job_kill` |
| 手机 | `phone_control`（open_app / read_virtual / tap_text / type_text / screen / tap / swipe / key / apps / 剪贴板） |
| 浏览器 | `browser_open` `browser_navigate` `browser_read` `browser_click` `browser_type` `browser_js` `browser_network` `browser_response` `browser_download` `browser_console` `browser_devtools` `browser_screenshot` |
| 网络 | `web_search` `web_fetch` `github_api` `github_download_repo` |
| 多媒体 | `image_analyze`（离线 OCR + 二维码）`analyze_video`（内置 ffmpeg 抽帧 + OCR） |
| 编排 | `subagent` `schedule_create` `schedule_list` `schedule_delete` `todo_write` `submit_plan` `ask_user_question` `request_approval` `present` `render_ui` |
| 凭据 | `browser_credentials_save` `browser_credentials_list` `browser_credentials_delete` `browser_autofill`（Keystore AES/GCM 加密） |

---

## 其他功能

**Agent 引擎**（`agent/`，30 个模块）

- 多厂商：DeepSeek / 混元 / 通义千问 / 豆包 / 文心 / Kimi / 智谱 / MiniMax / 硅基流动 / OpenAI / Claude / Gemini / xAI / OpenRouter / Ollama / 任意 OpenAI 兼容端点。`Vendors.kt` 存目录，`LlmClient.kt` 做流式，`fetchVendorCatalog` 自动拉 `/models` 并识别上下文窗口。
- 上下文窗口识别四段回退：厂商接口实测 `context_length` → LiteLLM 开放模型库（`assets/model_windows.json`，约 4700 个模型）→ 模型名后缀推断（`-128k` / `-1m`）→ 厂商默认值。
- 自动压缩：`Compactor.kt` 按阈值 + 保留比例裁剪历史，溢出后压缩重试。
- 多会话并行：`SessionStore.kt` 一会话一引擎，切换不打断后台任务。
- 精确 token 计数：`TokenCounter.kt`（jtokkit / cl100k_base）。
- 子代理：`Subagents.kt`。

**终端**（`TermuxEnv.kt` `ShellRunner.kt` `ScriptRunner.kt` `ExecutableSupport.kt`）

内置一套 Termux 用户空间：装好后设备上就有 bash + coreutils + git + curl + python3 + node。首次启动解压 `bootstrap-aarch64.zip` 并做等长二进制前缀替换。

**语音**（`VoiceInput.kt` `EdgeTts.kt` `VoiceTts.kt`）

sherpa-onnx 流式中文识别（本地 int8 模型，不联网）+ 合成朗读。

**安全与权限**

`approvalMode` 可选「自动」或「写文件/执行命令前弹审批卡」；`PermissionsPanel.kt` 集中管理存储、悬浮窗、无障碍、root 各项授权；API Key 与登录凭据存 SharedPreferences，浏览器密码走 Android Keystore。

---

## 项目结构

```
app/src/main/
├── java/cxyra/agent/
│   ├── ChatApp.kt ChatScreen.kt       主界面与会话（Compose）
│   ├── ModelPicker.kt SettingsModal.kt Menus.kt Sidebar.kt ...
│   ├── agent/                         引擎：LlmClient、Tools(47 个工具)、Compactor、Subagents…
│   ├── mcp/                           MCP 客户端与配置
│   ├── ui/                            主题、调色板、图标库、liquid glass
│   └── res/                           资源与图标
├── res/xml/accessibility_service_config.xml
└── assets/                            vendor logo、模型窗口库、粒子开场页、keepalive 脚本
```

- 语言：Kotlin（Compose）
- `compileSdk 37` / `minSdk 26` / `targetSdk 28`（高权限能力需要较低的 targetSdk）
- ABI：仅 `arm64-v8a`

## 构建

需要：JDK 17、Android SDK、Gradle 8.14。

```bash
bash build.sh          # debug
bash build.sh release  # release
```

签名通过环境变量提供，仓库不含密钥：

```bash
export DSH_KEYSTORE=/path/to/your.keystore
export DSH_STOREPASS=...
export DSH_KEYALIAS=...
export DSH_KEYPASS=...
```

### 需要自行补齐的二进制

为让仓库保持纯源码，以下大文件未提交（`build.sh` 会检测并提示）：

| 路径 | 用途 |
| --- | --- |
| `app/src/main/assets/bootstrap-aarch64.zip` | 内置终端引导环境（约 90 MB） |
| `app/src/main/assets/sherpa/zh14m/*.onnx` | 中文语音识别模型（约 25 MB） |
| `app/src/main/assets/ff9/ffmpeg.bin`、`ffprobe.bin` | 视频分析用的 ffmpeg（约 15 MB，gzip 后改名 .bin） |
| `app/src/main/jniLibs/arm64-v8a/libonnxruntime.so` 等 | sherpa-onnx 原生库 |
| `app/src/main/assets/particle/LXGWWenKai-Regular.ttf` | 开场粒子动画字体（约 19 MB） |

## 许可证

**GNU 通用公共许可证第 3 版（GPL-3.0）**，全文见 [LICENSE](LICENSE)。

一句话：**随便用、随便改、可以商用收费，但改完再发布就必须开源。**

只要你的修改版对外发布 —— 分发 APK、上架商店、提供下载、预装进设备 —— 就必须把**编译这个 APK 所用的完整源码**同样以 GPL-3.0 公开，并标注你改了什么。只改了自己用、不发布，则无需公开。

完整的义务清单、常见误解、第三方组件许可证见 [NOTICE.md](NOTICE.md)。

Copyright (C) 2026 Timingyyds

## 免责声明

本程序按「现状」提供，不提供任何担保。请遵守各模型服务商的用户协议，不要用它绕过任何平台的计费或授权机制。使用设备控制、root、无障碍等能力时请自行评估风险。
