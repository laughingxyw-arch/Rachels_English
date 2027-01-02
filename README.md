# 拾句

> **听懂真实美语，有 10 秒就学 10 秒。**

极简、低负担的真实语境美语口语精听与语块抽查工具。随时开始，随时中断，随时继续——支持 **Android 手机竖屏**、**平板横屏双栏** 与 **免安装网页端**。

- **官方网站与在线试用**：[https://rachels-english.pages.dev/](https://rachels-english.pages.dev/)（[直接进入练习页](https://rachels-english.pages.dev/app.html)）
- **Android 正式安装包**：前往 [GitHub Releases](https://github.com/laughingxyw-arch/Rachels_English/releases/latest) 下载最新 `rachels-english-v*.apk`（附 SHA-256 校验文件，支持 Android 8+，目标平台 Android 16；已安装版本可在「学习记录 → 更多设置 → 检查更新」直接应用内校验并覆盖升级）

---

## 核心特性

### 1. 原声精听与智能连读提示
- 收录 26+ 门来自美剧、经典访谈、纽约街采与演讲的真实原声课程，全库统一 `-16 LUFS` 响度标准。
- **自然完整单句切分**（约 10–17 词 / 2.8–5.5 秒），绝不在从句或动宾结构中间硬切；支持整句连续听读、Drill 分段复读（2–5 遍可调）、跟读留白与「先想后听」反射模式。
- **视觉清爽、按需递提示**：默认只呈现英文原文、核心表达高亮与按需中文翻译；当你切到 `0.65×` 慢速精听或短时间内反复回听同一句时，自动展开 `spoken` 实听连读转写与 `cues` 连读要点。
- **无打扰跟读跟随**：播放中 6 秒无手势操作自动平滑居中当前句并保留上下文视野，手指轻触随时接管。
- **后台与熄屏播放**：原生 Media3（ExoPlayer）媒体会话，支持锁屏卡片控制、进度拖动与耳机拔出自动暂停。

### 2. 表达本与右滑 FSRS 零压力抽查
- 首页轻轻右滑一镜到底进入独立全屏「抽查」，**只抽学过的课程与已读句子**，学一个算一个，零任务负债感。
- **原句语境挖空 + 原声实词**：四选一与主动回想直接展示原课中文对白与英文原句挖空（如 `Joey, I ____ tell you something.`），选项全部采用真实说出的活语块（`have got to`、`did our job`、`clog things up`），告别抽象词典公式；揭晓后原位高亮并附极轻「通用表达」脚注。
- **FSRS（DSR）记忆调度**：根据反应耗时与提示使用情况自动调度，沿「四选一 → 主动回想 → 盲听原声」三阶递进，快遗忘时优先捞回；课内听音也能温和加固记忆。
- **零羞耻阶梯退路**：真想不起来绝不逼着瞎蒙——底部提供 **`听原声提示 ▸`** 与 **`真忘了 · 看答案`**（无红叉、无卡片抖动），卡壳词右上角可 **`回原课 ›`** 直达对应原句语境。
- **物理隔离的 `1.0×` 原速抽查播放器**：独立按需单次播放，不受主课程循环/反射/跟读模式干扰，不等播完随时切下一题 0ms 硬切零串音，不覆盖首页在听进度。

### 3. 多端适配、学习记录与每周自动上新
- **平板横屏 30/70 双栏工作台**（宽屏自动启用，左选课右跟读/抽查/记录）与 **网页端浅色 / 深色 / 自动跟随系统主题**。
- **学习记录与云端同步**：本周/今日/累计时长、近 7 天节律、历史热力图与收藏句库通过 Cloudflare Pages Functions + D1 跨设备同步，顶部灵动轻胶囊优雅反馈同步与更新状态；支持可选使用与错误诊断开关。
- **每周自动上新酒窖**：`site/queue/` 预置已校验的精酿课程，GitHub Actions 每周五自动发布一节并部署到 Cloudflare Pages，手机下拉刷新即可同步新课，无需重装 APK。

---

## 技术架构与协作规范

- **Android 原生客户端**（`android/`）：Kotlin + Jetpack Compose + Media3（ExoPlayer），无 WebView 壳子，课程来自静态 JSON 与离线校验包（断网可学）。
- **网页端与云端后端**（`site/dist/`、`cloud/`）：零构建原生 HTML / CSS / JS + Cloudflare Pages Functions + D1（严格运行在免费额度内，校验文件数与单文件体积上限）。
- **性能与动画目标**：以小米 15 / Android 16 的 120Hz 体验为目标，遵循 [性能验收标准](docs/performance.md)（注重每帧重组/绘制/分配与局部玻璃过滤范围、手势可打断、减少动态效果与高对比度回退；真机帧时间未实测时明确标注「未验证」）。

### 常用本地校验命令

开发电脑无需安装 Android SDK，Android 编译、Lint、单元测试与云端模拟器回归全部在 GitHub Actions 完成：

```bash
# 构建课程包与 catalog.json（静态发布）
python3 scripts/build_content.py

# 校验全部课程音频、时间轴、哈希、翻译与表达精确匹配
python3 scripts/check_content.py

# 检查每周自动上新队列完整性
python3 scripts/release_next_course.py --check-queue

# 运行云端 API 与同步/诊断单元测试
npm test --prefix cloud
```

### 版本与发布流程

- 版本定义统一维护在 [release/version.properties](release/version.properties)，采用严格 SemVer 三段式 `0.y.z`（成长期保持 `0` 主版本，成熟对外后再进 `1.0.0`）：日常打磨递增修订号 `z`，里程碑级架构/核心功能才提升次版本 `y`；底层 Android `versionCode` 严格单调递增，确保覆盖安装 100% 保留本地数据。
- 每个版本的更新与验证记录位于 `release/v<版本号>.md`。
- 推送 `v<版本号>` 标签后，`.github/workflows/android.yml` 自动完成 Release 编译、Lint、单元测试、Android 模拟器原生交互回归、私钥签名校验，并在 GitHub Releases 发布正式 APK 与 `.sha256` 文件；日常课程更新走 `.github/workflows/content.yml` 独立部署至 Cloudflare Pages，不触发 APK 编译。
