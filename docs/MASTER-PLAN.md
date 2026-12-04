# 统一路线图（Master Plan）

> **状态：活跃，唯一执行优先级与当前状态来源。** 核对日期 **2026-12-04**。
> 基线：main @ `87776bb` = [v1.9.5 测试版](https://github.com/ccao43043-jpg/ai-chat-native/releases/tag/v1.9.5)（versionCode 195，pre-release；墨绿 UI 改版 + Gemini 3.8 Flash 缓存门槛与价目 + 采样参数）。上一发布基线 [v1.9.4](https://github.com/ccao43043-jpg/ai-chat-native/releases/tag/v1.9.4) `c6c9b3a`（2026-12-04，缓存优化），其并行界面预览线 [v1.9.4-ui-preview.1](https://github.com/ccao43043-jpg/ai-chat-native/releases/tag/v1.9.4-ui-preview.1) `6c9ed49` 已合入。评估证据见 [ASSESS-2026-11-28.md](ASSESS-2026-11-28.md)。
> **历史重建说明**：本仓库 git 历史于 2026-11-24 以 v1.8.1 发布提交为初始提交重建（`e5a9646`）。旧文档引用的 SHA（`5e4502a` / `29a349f` / `2e7794d` 等）不在当前本地历史中；旧提交在 GitHub 远端仍可按固定 SHA 查阅（孤儿历史），各版本发布事实以 [GitHub Releases](https://github.com/ccao43043-jpg/ai-chat-native/releases) 为准。
> 证据：各版 Release notes、PR #120–#127 状态、CI run 记录，以及本轮源码抽查（B2 接线、`recall.unified` 默认值、lint 配置、`ChatController`/`JsConvLog` 行数）。

**维护规则**：本文维护优先级、完成状态与待办；专项计划保存设计、实现细节和局部验收依据。历史 REVIEW / ASSESS / ADVISORY 不再承担滚动进度表职责。完成一项时回写本文，并同步专项计划与索引；不能只更新发布说明。上一轮核对基线为 v1.7.9（2026-11-21），本文上一次回写滞后于 v1.8.0–v1.9.1 四个版本，本轮补齐。

## 1. 项目评估与当前基线

| 维度 | 已核实事实 | 不能据此推出 |
|---|---|---|
| 版本 | main 与 v1.9.1 tag 同为 `4d69d31`；Release 发布时间 **2026-11-27**；versionCode **191** / versionName **1.9.1** | 已在真机验收（真实设备未验，见模拟器行） |
| JVM 测试 | v1.9.1 发布验证：**723 个 `@Test` / 104 suite 全过**；main CI android 工作流绿（run 46042169641） | 新功能的线上节费/语义质量指标 |
| 编译与签名 | 同版 `assembleRelease`（R8）成功，`aapt2` 版本核对、`apksigner` 固定证书（`a228…2f52`）核对通过 | release 的运行时行为已全部验证 |
| 模拟器 | 同版 **16/0（CI tracked 实跑；发布说明的 18 含当时未跟踪的 DialogueShotTest 2 例，未入库不受 CI 保护）**（AVD `dsh34` / Android 14）；完成 `v1.9.0 → v1.9.1` 覆盖安装 + 冷启动 | 真机、真实付费服务商、TalkBack/大字号已验收 |
| 本轮文档整理 | 读 git log、GitHub Releases / PR / CI run，源码抽查关键接线 | 没有重跑功能测试、构建、模拟器或覆盖安装 |

不再使用「85% / 89%」等混合百分比：代码落地、自动化验证、发布、真机验收是四个不同维度。

## 2. 统一优先级与状态

原有编号保留，避免旧文档引用失效。下面的优先级是现有待办的整理，不是新增发版承诺。

### P0 · 当前阻塞与验收

- v1.8.0 / v1.8.1 / v1.9.0 / v1.9.1 四个版本已发布且 CI 绿；**未发现新的已证实 P0 阻塞**。
- 模拟器侧覆盖安装链已验证：v1.8.0 支持从 1.7.9 覆盖（versionCode 179→180），v1.9.1 完成 `1.9.0 → 1.9.1` 覆盖 + 冷启动。**真机覆盖安装、真实模型请求、R8 release 运行时仍需每次发版单独验收**，不随「CI 绿」自动完成。
- **T5 账单对账仍无回填记录**：原排期 2026-11-23（周日）晚，截至 2026-11-28 [ASSESS-2026-11-21.md](ASSESS-2026-11-21.md) §2 四指标表仍为待填状态。工具已入库（`tools/billing/`），欠的是真实账单数字，不是脚本。
- EXPERIENCE-GUARD（PR [#122](https://github.com/ccao43043-jpg/ai-chat-native/pull/122)）截至 2026-11-28 **仍为 OPEN 未合并**。
- 固定签名仍为发布硬门：[SIGNING.md](SIGNING.md)。发布证书为 `a228…2f52`，v1.5.1+ 各版一致。

### P1 · 先补齐既有承诺与保护网

| 编号 / 批次 | 当前状态 | 证据与剩余出口 |
|---|---|---|
| **周末省钱收口 T1–T6** | **T1/T2/T3 已随 v1.8.0 发布；T4 已关账；T5 待回填（欠账最久的一项）；T6 B2 已接线（见 §2 P2）** | #120（Flex 按服务商持久化 + 选择器单价）、#121（摘要省钱档 + T4 关账）合入 v1.8.0（`2e7794d`，2026-11-21 发布）；T4 结论见 [ASSESS-2026-11-21.md](ASSESS-2026-11-21.md)；T5 四指标表至今无实测值，要么补对账要么明确写「样本不足/放弃」，不能无限期挂起 |
| **EXPERIENCE-GUARD** | 代码完成 + 单测/编译通过；**PR #122 仍 OPEN，长期未合并** | 失败恢复入口、思考胶囊守卫、a11y 快集合、测试保护网；合并前需按 PR 内审计报告真机 smoke；若决定不做，也应显式关闭而不是挂着 |
| #18 / AUTOCHAR S3 | **主体已随 v1.8.1 发布；专项测试与真机验收仍欠** | 三档 `off/ask/auto`、世界作用域询问状态持久化、RP 面板手动生成、批次进度、失败批次重跑、开场白去重已发布（`af21539`/`bb9163b`，v1.8.1 Release notes）；剩余：`AutoCharServiceTest` 回复队列 + 批次级断言、新增 `AutoCharControllerTest`、安全提示/AutoChar 设置页等 Compose 测试项、真实模型生成质量验收。专项现状见 [PLAN-AUTOCHAR-WORLD.md](PLAN-AUTOCHAR-WORLD.md) |
| #14 发布工程 | **R8 + 验签已在 v1.8.0/v1.8.1/v1.9.1 三版实际执行；lint 门仍关** | `app/build.gradle:74` 仍为 `lint { checkReleaseBuilds false; abortOnError false }`；detekt/ktlint 未接。2026-11-28 lintDebug 首次取证：**118 项 = 87 Error（全部 NewApi，即 minSdk 24 与新 API 的常规差距）+ 20 Warning + 10 Information**；`abortOnError=false` 故 exit 0，未接入门禁（报告 `app/build/reports/lint-results-debug.xml`，2026-11-28 23:54）。release 编译 + 验签 ≠ 运行验收（真机项每版单独记） |
| #15 数据保护 | **不再是「三个目录零测试」；仍有缺口** | `FileTextTest`、`FileStoreTest`、`MigrationTest`、`BlobStoreTest`，CI 含 `DeviceRegressionTest` 备份往返。真实 SecretStore（AndroidKeyStore）此前零专测；2026-11-28 整改轮已补专项 androidTest（`SecretStoreTest.kt`），本地模拟器（AVD `dsh34`）真跑 **5 tests / 0 failures**（XML 报告 `app/build/outputs/androidTest-results/connected/debug/`），CI instrumented 尚未覆盖该文件（待下次推送后由 CI 承担）。`unitTests.returnDefaultValues` 已于 2026-11-28 翻转为 false（`app/build.gradle:77`），翻转后全量单测 104 suite / 725 tests / 0 failures（本地 XML 审计）；导入中断/磁盘写失败恢复需补证 |
| CONTEXT M4 / B6 验收 | **代码已合入发布，统一召回默认仍未启用** | `PluginRegistryImpl.assembleRecall`、`RecallBudgetTest`、`RecallBusSoftDedupeTest`；本轮复核 `ContextSlots.kt:131`：`recall.unified` 缺省仍为 false。转正需显式开启/关闭的端到端验证 |

### P2 · 算法与工程存量

| 编号 / 批次 | 当前状态 | 证据与剩余出口 |
|---|---|---|
| #4 / B1 | **已完成并随版本发布** | 统一 `TokenEstimator` 与 provider 图片公式进入 RP 预算，PR #72 / #98 |
| #5 / structured-diff B/C/D | **代码完成，已发布** | PR #74 / #76；`Repositories.saveLocked` 无键序/缺键补丁，`JsConvLog.diff` 语义判等与显式 null |
| #6 三套 Js | **未收敛** | `data/json/Js.kt`、`plugins/js/Js.kt`、`net/JsCompat.kt` 仍独立；先共享纯语义算法，值模型迁移另评估 |
| #7 / D8 摘要最优停止 | **已实现**（随 #121 省钱档入 v1.8.0） | `RpCacheCore.summaryTiming`；线上节费幅度未独立实测 |
| #7b / D4/D5 背包与粘滞 | **关闭，不排队** | 历史范围决定见 §5.3；不要重新列成欠账 |
| #7c / B2 | **已接线（v1.8.0 C5），auto 档默认关、转正待验证** | v1.8.0：`rpcache.budgetProfile = legacy\|auto`（默认 legacy），auto 按能力表取窗口，gemini 1M 窗口不再被 200k 封顶；本轮复核 `RpCacheCore.kt:619` 有生产调用方。剩余：auto 档真实会话验证后转正；同一图片重复尺寸解析/memo 保留为优化候选 |
| #8 / D6 op-log 真追加 | **已完成** | `JsConvLog.commit` 用 `store.append`；`ConvLogD6Test` |
| #9 / B4 路由 | **Beta 已有，埋点/受控探索/统计衰减仍待做** | `Router.chooseUpstream` 已有 Beta 估计、idle sticky、切换成本；无 epsilon/UCB 与时间衰减。先埋点拿观察数据，再决定是否做算法 |
| #10 ChatController / #11 JsConvLog 拆分 | **第一步已落地（`e74081b`，2026-11-28），剩余组待做** | 拆出 `JsConvLogDiff.kt`（125 行）与 `RpOpsJson.kt`（43 行）纯函数，行为保持；模式为「既有套件先补回归测试（`ChatControllerTest` :432/:457）+ 纯函数抽取」，拆分后全量单测绿。当前行数（2026-11-28 复核）：`ChatController.kt` **900 行**、`JsConvLog.kt` **855 行**。剩余组：ChatController 的「RP / 冻结」(:537) 操作块与流式管线块（`DeltaBuffer`:784 / `startStream`:786 / `onEvent`:833 / `finish`:858）；JsConvLog 的 `applyOp`(:205，12 个 op 分支) 按域拆分或先拆 store 会话层(:610 起)。拆分决策应尽快做，否则拆分成本继续上升 |
| #12 / B1 重试 | **Retry-After 已完成** | `NetRetry.delayFor`、`RetryAfterTest`；退避为 ±20% 乘性 jitter，不是 Full Jitter |
| #13 静态检查 / Compose smoke | **部分完成** | CI instrumented 已从 12 例增至 **16/0（CI tracked 实跑；发布说明的 18 含当时未跟踪的 DialogueShotTest 2 例，未入库不受 CI 保护）**（v1.9.1，AVD `dsh34`）；detekt/ktlint 未接 |
| #16 图片外置 / B3 文件检索 | **已完成并发布 v1.7.0** | `ChunkRetrieval`、`BlobStore`、引擎/输入栏接线；120k 是入库字符上限；未引用 blob 回收未接调用方 |
| #17 卫生 | **原批次 + CI 权限已处理** | v1.9.1：`android`/`instrumented` 工作流权限收窄为 `contents: read`，失败日志改 artifact 上传（原 `contents: write` 推分已移除）。不表示再无静默失败 |

### P3 · 原有产品/长线观察（不扩大路线）

- RP 对话分层渲染（台词/动作/内心/旁白四类 + 每角色独立气泡、去盒中盒）已随 v1.9.0 发布（PR #126，`DialogueDesignTest`）；解析器与流式逻辑未改。
- v1.8.1 做了一轮 UI 收口：对比度（`AccentText`、`Fg3` 提亮）、44dp 触控目标、宽屏 720dp 收口、「回到底部」浮标；**存量仍明确记录在 v1.8.1 Release notes**（102 个 `TextButton` 默认 primary 文字、Markdown 链接、`InputBar.ToolPill` 等低于 4.5:1），整套无障碍验收仍待。
- 生图已有参考图与相册保存入口；**历史仍仅当前页面会话内存，不是持久化图库**（`ImageScreen`）。
- 检索困难集/同义改写/指代/跨条目评测、首帧/流式帧率/检索耗时门禁仍待证据；RLS token 校准与有效价格学习保留长线观察，不先改算法。
- [规格 §3.5](NATIVE_REWRITE_SPEC.md#35-行为对齐政策与有意差异契约变更-l) 的续写 system 后缀、provider.order 与 session sticky 诊断仍是后续候选。

### 明确不做（沿用原决定）

不新增会话搜索/书签/分支、不重写 Compose 视觉层（v1.9.0 分层渲染是对消息呈现层的定点重做，不改变这一决定）、不做 i18n、不关闭用户自填 HTTP 网关所需的 cleartext、不批量消 `!!`；无验证不开大重构。开关转正需要独立依据，不能把拟议开关写成已实现配置。

## 3. 里程碑：已发布事实与未承诺部分

| 版本 | 已进入该版本及后续版本的内容 | 依据 |
|---|---|---|
| v1.6.0 | 上下文槽位/trace、统一召回可选路径、AutoChar 作用域与首条提示条、事实账本、缓存公共骨架 | 旧历史 `19b1ff9`（GitHub 固定 SHA 可查）；不代表所有原设计 UI 已完成 |
| v1.6.1 | 缓存接线补课、R8、落盘测试与卫生 | #106–#111 |
| v1.6.2 | B6 召回预算/路由单轮 memo/软去重/异常体检 | #112–#113；统一召回仍受开关约束 |
| v1.7.0 | B3 文件分块 + 图片 CAS + 含 blobs 的备份 | #114–#116 |
| v1.7.1–v1.7.9 | OpenRouter Flex、Gemini 缓存修复、按模型思考等级持久化、消息操作栏横滑 | #117/#118 等（旧历史，发布事实见 Releases） |
| **v1.8.0（2026-11-21）** | 旁路调用分账（摘要/记忆/搜索改写/角色生成按任务类型独立入账）+ 旁路小出参上限/低思考档 + `summary_model` 对记忆抽取生效；图片请求侧退役 `media.retireOldImages`（默认关）；自适应附件检索预算 `files.adaptiveBudget`（默认关）；**B2 预算能力表接线 `rpcache.budgetProfile`（默认 legacy）**。单测 693/0、instrumented 12/0；可从 1.7.9 覆盖安装 | PR #123/#124，[Release notes](https://github.com/ccao43043-jpg/ai-chat-native/releases/tag/v1.8.0) |
| **v1.8.1（2026-11-24）** | Flex 统一生效（`ProviderRules.effectiveModel` 单一入口 + 顶栏实际模型）；安全拦截独立结果 `SAFETY_BLOCKED`（不计成功率、不重试、草稿保留）；旁路任务类型入账；**AutoChar 三档 + 世界作用域询问状态 + 分批角色书（失败批次可重跑）**；UI 对比度/触控/宽屏 720dp/回到底部浮标。单测 698/103 suite、instrumented 13/0；**真机未验** | PR #125，[Release notes](https://github.com/ccao43043-jpg/ai-chat-native/releases/tag/v1.8.1)；实现细节见 [HANDOVER-1.8.0-2026-11-23.md](HANDOVER-1.8.0-2026-11-23.md)（注意：该交接的 §3 内容实际随 v1.8.1 发布） |
| **v1.9.0（2026-11-24）** | RP 对话脚本化分层：台词卡片（角色色相 + 徽记）、动作/内心/旁白四类分离、每角色独立气泡、去盒中盒；解析器与 `isDialogue()` 闸门未改；`DialogueDesignTest`。单测 722/104 suite | PR #126，[Release notes](https://github.com/ccao43043-jpg/ai-chat-native/releases/tag/v1.9.0) |
| **v1.9.1（2026-11-27）** | 世界书正则/整词 256 项 LRU 编译缓存；知识库 MMR 3-gram 预计算；图片缓存按 `maxDim` 分键 + 图片专用 OkHttp（连接 15s/读取 30s，不携带认证头）+ 缩放后 bitmap 回收；CI 工作流收窄为 `contents: read` + 失败日志 artifact。单测 723/104 suite、instrumented 16/0（CI tracked 实跑；发布说明的 18 含当时未跟踪的 DialogueShotTest 2 例，未入库不受 CI 保护）、`1.9.0→1.9.1` 覆盖安装验证 | PR #127，[Release notes](https://github.com/ccao43043-jpg/ai-chat-native/releases/tag/v1.9.1) |
| **v1.9.2 测试版（2026-11-29，pre-release）** | 聊天页菜单精简（导出本对话/RP 面板/数据与备份，extraMenu 保留）；RP 六面板+本对话插件合并为 RpHubDialog Tab 面板；**主角形象独立栏**（BLOCK_IDS/BLOCK_DEFS/STATIC_DEFS 全链路，空块零输出不破坏 golden，世界模板可携带）；状态面板各栏默认折叠；`unitTests.returnDefaultValues=false`（双变体各 725/0 审计）；新增 SecretStore 真实 KeyVault 专项 androidTest；文档基线回写（ASSESS-2026-11-28 等）。JVM 733 @Test、instrumented 23 例（16 tracked + 5 SecretStore + 2 未跟踪）；R8 + 固定证书验签 + 模拟器安装冷启动（logcat 0 FATAL）；**真机未验** | 本轮 5 提交（`4779d43`/`d124613`/`b32e876`/`1988996` 前的 release 与 docs 提交），[Release notes](https://github.com/ccao43043-jpg/ai-chat-native/releases/tag/v1.9.2) |
| **v1.9.3 测试版（2026-11-29，pre-release）** | 角色数值插件：好感/心情原校准数学不变，新增**欲望/堕落值**（模型 `<state>` 报 d/f 0-100 绝对值、缺省沿用、无衰减）+ **心情自由描述**（≤12 字、报了就用没报沿用，词表/向量退居兜底）；显示口径统一 0-100；协议文本四维化；徽章 `心情·档·欲N 堕N`；数值 Tab 进度条行；修复无数据心情 "null"。JVM 755 @Test（+AffectDimsTest 9 例）全绿；R8+固定证书验签+模拟器安装冷启动（logcat 0 FATAL）；**真机未验** | `26a5935`，[Release notes](https://github.com/ccao43043-jpg/ai-chat-native/releases/tag/v1.9.3) |
| **v1.9.4 测试版（2026-12-04，pre-release）** | 缓存成本优化：`GCache.minCacheTokens` 补 Gemini 3.x/4.x → 4096 分支（3.8 Flash 此前按 1024 判定，1024–4095 前缀的显式断点被跳过），诊断文案改为按真实模型门槛；`BUILTIN_PRICES`/`cost-core.js` 补 `gemini-3.8-flash`（hit 0.075 / miss 0.75 / out 3.75，2026-12-31 前入门价）；新增可选 `top_p` / `frequency_penalty` 设置（留空不下发、请求体逐字节不变）；同步 `gcache.js` 与 `costCore.jsonl`。**未照外部文档改**：RP 层序 L1→L3→L2、世界书冻结到锚点、动态状态在 user 末尾、summaryTiming 默认不参与（偏差记录见 [plugins/cache-tuning-1.9.4.md](plugins/cache-tuning-1.9.4.md)）。JVM 753 @Test 全绿（新增 GcacheModelThresholdTest / Gemini38FlashPriceTest / RpCachePrefixStabilityTest / SamplingParamsTest）；Node 540 tests / 536 pass（4 个基线既有失败）；R8+固定证书验签+aapt2 版本核对；**真机未验（无 adb 设备）** | `62992f1`/`c6c9b3a`，[Release notes](https://github.com/ccao43043-jpg/ai-chat-native/releases/tag/v1.9.4) |
| **v1.9.5 测试版（2026-12-04，pre-release）** | **合并两条线**：墨绿 UI 改版（三条界面预览线 `126e7db`/`3c07ad7`/`6c9ed49` 合入 main）+ v1.9.4 缓存优化（Gemini 3.x/4.x 门槛 4096、3.8 Flash 价目、诊断按模型门槛、`top_p`/`frequency_penalty`）。界面：墨绿配色/两行顶栏/无框正文、RP 全屏面板与分层排版、设置空状态与版本信息、用量未估价区分与余额分卡、生图缺项提示、Flex 开关分服务商保存。JVM 753 @Test / 110 suite 全绿；Node 540 tests / 536 pass（4 个基线既有失败）；R8+固定证书验签+aapt2；**真机与界面走查均未验（无 adb 设备）** | `87776bb`（merge），[Release notes](https://github.com/ccao43043-jpg/ai-chat-native/releases/tag/v1.9.5) |
| 下一版本 | 未指定 | 不做版本预测；从 §2 存量里选了再定 |

## 4. 验收口径

1. **代码完成**：有真实消费入口与写回；纯函数和单测存在不等于功能接通。
2. **自动化通过**：明确 SHA、run、变体、实际执行结果；源码注解数仅作统计。golden 锁定已覆盖样例，不证明线上节费/语义质量指标。
3. **已发布**：有 tag/Release 且包含相应提交；不能由文档勾选推断。
4. **待真机验收**：固定证书覆盖安装、备份恢复、真实服务商、release/R8 运行时等，没有独立记录就保留待验。模拟器验收可以作为中间证据，但**不能替代真机**。
5. 目标仍保留：长会话流式不明显掉帧、冷启动可输入 <1.2s、检索质量可回放；目前不是全部已接入 CI 的门禁。

## 5. 盘点、范围决定与追溯

### 5.1 各线完成度

不再给混合百分比。算法/工程状态统一看 §2；专项设计分别看 [算法缓存](PLAN-ALGO-CACHE.md)、[上下文架构](PLAN-CONTEXT-ARCH.md)、[角色生成](PLAN-AUTOCHAR-WORLD.md)。S3 UI 的主体已发布，但专项测试、静态门禁、默认关闭路径验收与真机验收不能抹掉。

### 5.2 验收范围决定（历史决定，继续适用）

路由探索先埋点观察；RLS 降为长线；知识/记忆检索先补困难评测再谈 PRF/RRF。原定工时与旧版本目标不再滚动沿用。

### 5.3 背包关闭与 Js 收敛范围（保留决定依据）

- **精确背包 + 选择集粘滞已在 2026-11-17 的记录中关闭**：动态记忆主要注入末条 user，而非 system 前缀；小额召回预算下尚无证据支持复杂背包。若后续出现行为漂移，先评估轻量粘滞，不恢复原方案全套。
- 三套 Js 收口涉及 cost 域的 JsonElement 值模型，不是简单删适配器；先共享纯语义核心，值模型迁移单独评估。

### 5.4 发布与 CI 历史

固定证书自 v1.5.1 起使用（`a228…2f52`）；早期临时证书导致不能覆盖安装的根因与迁移提示保留在 [SIGNING.md](SIGNING.md)。CI 的 KVM/PM 就绪问题已修复；**v1.9.1 起两条工作流权限收窄为 `contents: read`，失败日志改 artifact 上传**。绿灯不撤销每版的签名与装机门。

### 5.5 算法与缓存细化

B1/B3/B5/B6 已合入；**B2 已接线（v1.8.0 C5，默认 legacy）**，B4 尚有存量；详细证据与局部限制见 [PLAN-ALGO-CACHE.md](PLAN-ALGO-CACHE.md)（该专项的「autoBudget 无生产调用方」表述已过时，以本文与源码为准）。B5 不能混指所有 CONTEXT/AutoChar UI 承诺。

### 5.6 历史核对与本轮变化

- [ASSESS-2026-11-17.md](ASSESS-2026-11-17.md)：v1.5.2 快照，保留当时的风险与依据。
- [ASSESS-2026-11-20.md](ASSESS-2026-11-20.md)：v1.7.9 代码/CI/发布核对；纠正「做了没回写」和「部分做了却标全完成」。
- [ASSESS-2026-11-21.md](ASSESS-2026-11-21.md)：周末执行记录（T4 关账、**T5 四指标表至今未回填**）。
- 本文被整理前的完整滚动记录仍可在 [v1.7.9 固定版本](https://github.com/ccao43043-jpg/ai-chat-native/blob/5e4502a2f39a7372a1e552d3026ccdb8bc215ce6/docs/MASTER-PLAN.md) 查阅（孤儿历史，GitHub 固定 SHA 仍可访问；本地历史重建后旧 SHA 不在本地）。
- **本轮（2026-11-28）变化**：基线从 v1.7.9 补齐到 v1.9.1；T1–T3/T6/B2/AUTOCHAR S3 主体回写为已发布；T5 与 PR #122 的长期挂起状态显式点名；`ChatController`/`JsConvLog` 行数与 lint 配置按源码复核更新。
- [ASSESS-2026-11-28.md](ASSESS-2026-11-28.md)：2026-11-28 第二轮四路评估（代码架构 / 测试质量门 / 发布与 git / 文档体系）。复核确认拆分第一步 `e74081b`（`ChatController.kt` 900 行 / `JsConvLog.kt` 855 行）与推送状态（本轮 3 个提交已推送，本地与 origin/main 同步）；单测规模复核 725/104/0（本地 XML 审计）；勘误 ui 层 `plugins.js` import 引用 12→11、instrumented「18/0」实为 CI 16 + 未跟踪 `DialogueShotTest.kt` 2 例（对应口径行已在其后的 2026-11-28 整改轮回写为 16/0，见下一条）。
- **2026-11-28 整改轮（评估发现修复，未 commit/push）**：① lint 首次取证——`:app:lintDebug` 118 项（87 Error 全 NewApi / 20 Warning / 10 Information），`abortOnError=false` 故 exit 0，报告 `app/build/reports/lint-results-debug.xml`（2026-11-28 23:54），是否接门禁留决策；② `unitTests.returnDefaultValues` true→false 翻转并保留（`app/build.gradle:77`），翻转后全量单测 104 suite / 725 tests / 0 failures（本地 XML 审计，2026-11-28 23:46）；③ instrumented 口径统一为 16/0（§1/§2 #13/§3 三处，18 的构成见 #13 行）；④ 文档修复：[PLAN-ALGO-CACHE.md](PLAN-ALGO-CACHE.md) 顶部勘误标注、[HANDOVER-2026-11-28.md](HANDOVER-2026-11-28.md) 顶部更正块、[README.md](README.md) 历史与参照表补 3 行、[RELEASE.md](RELEASE.md) 基线改 v1.9.1 并补 v1.9.1 CI 变更、[NATIVE_REWRITE_SPEC.md](NATIVE_REWRITE_SPEC.md) 快照行改相对表述、本文 §1/§2/§3/§5.6 回写。**本轮已补**：真实 SecretStore 专项 androidTest（`SecretStoreTest.kt`）已落库，本地模拟器（AVD `dsh34`）真跑 5 tests / 0 failures，终态门禁（全量单测 + androidTest 编译）通过；**留给用户**：lint 门禁与 detekt/ktlint 接入、DialogueShotTest.kt 与 .shots/ 处置、PR #122 合并或关闭、T5 对账、大重构排序。
