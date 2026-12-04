# 缓存调优记录（v1.9.4）

> 本文件记录 2026-12 对「Gemini 3.8 Flash 缓存优化 + DeepSeek RP 长对话缓存」提案（外部 md，169 行）的落地结果与**实施偏差**。
> 结论一句话：提案里三条「源码 Gap」中有两条属实、一条是死改；RP 六层顺序与现实现相反，按提案改会回退缓存命中率，因此只落地了不冲突的部分。

## 1. 缓存门槛（现行口径）

实现位置：`app/src/main/java/com/aichat/app/plugins/cache/GCache.kt` 的 `minCacheTokens(model)`。诊断面板（`GCache.diagnose`）与断点决策（`decide` / `decideHistory`）都走这同一把尺子。

| 模型族 | 门槛（Token） | 说明 |
|---|---|---|
| `*pro*`（含 Gemini Pro、DeepSeek Pro） | 4096 | 原有口径，未变 |
| **Gemini 3.x / 4.x（含 `gemini-3.8-flash`）** | **4096** | 本次新增；`google/gemini-3.8-flash` 同样命中 |
| `flash-lite` / `lite`（2.x 系） | 2048 | 原有口径，未变 |
| 其他 | 1024 | 原有口径，未变 |

- 判定顺序：`pro` → `gemini-[34]` → `flash[-_]?lite|lite` → 1024。`gemini-[34]` 刻意放在 flash-lite 之前——`gemini-3.5-flash-lite` 这类 3.x Lite 也按 4096 算（多家云厂商的 3.x Flash 显式缓存最低值都是 4096）。
- 关于 **6144**：那是 Vertex AI 通道「仅隐式缓存（implicit caching only）」的门槛，不适用于本 App 走的 OpenRouter / Google AI Studio 路径。Google AI Studio 文档对 3.8 Flash 的隐式门槛写的是 4096。
- **不要只改 `CachePolicy.pick` 的 `minTokens`**：`CachePlan.minTokens` 全仓没有任何读取点（只序列化进 `cachePlan` meta，`PluginRegistryImpl` 只读 `owner`/`reason`），改它零效果。真正的行为开关是 `GCache.minCacheTokens`。
- 同一套逻辑在旧 JS 实现 `app/src/main/assets/www/plugins/cache/gcache.js` 有一份镜像（Node 测试与旧 WebView 页用），已在本次同步；Release 包 `assets.srcDirs = []`，JS 不进 APK。

## 2. 价目表（Gemini 3.8 Flash）

已加入 `app/src/main/assets/www/cost-core.js` 与 Kotlin 侧 `app/src/main/java/com/aichat/app/domain/cost/CostCoreJs.kt` 的 `BUILTIN_PRICES`：

```json
"gemini-3.8-flash": {"hit":0.075,"miss":0.75,"out":3.75,"match":"gemini-3.8-flash,google/gemini-3.8-flash","peak":false,"builtin":true}
```

- 单位：美元 / 百万 Token；`hit` 是缓存命中价（miss 的 10%）。
- **有效期**：这是 2026-12-31 前的入门价；2027-01-01 起恢复标准价 `hit 0.15 / miss 1.50 / out 7.50`，届时需更新此表（代码注释里也标了）。
- `peak: false` 表示无峰谷价（`CostCoreJs.factorFor` 只在值严格为布尔 false 时返回 1.0）。
- 加条目之前，`priceFor("gemini-3.8-flash")` 返回 `null`——费用是**算不出来**，不是算错。

## 3. 与提案的偏差（重要）

提案第三部分（DeepSeek RP L1–L6）与 `RpCacheCore.kt` 现状有四处冲突，本次**不按提案改**，理由如下：

1. **层序**：提案写 L1 永久锚点 → L2 长期记忆 → L3 章节摘要；实现是 **L1 → L3 → L2**（`RpCacheCore.buildSystem` / `buildSystemSegments`）。实现刻意把变动频率低的摘要放前面，注释原文「memory 变动不再毒化 summary 缓存」。按提案改会重新引入该问题。
2. **世界书触发**：提案说「每轮按关键词插入 system 尾部」，实际 `RpLoreCore` 命中后**冻结到锚点消息**（`[LORE_TRIGGERED 名字]` 追加在触发那条 user 末尾），历史前缀天然稳定。提案的「后置到最新 user 开头」会破坏该机制。
3. **动态状态位置**：提案要求 `[CURRENT_STATE]` 放在本轮 user **开头**、用户输入放最后；实现是**输入在前、状态在后**（`finalUserContent`），这样上一轮与本轮的公共前缀能延伸到上一轮输入末尾。
4. **摘要时机**：提案把 `summaryTiming` 当调优旋钮，但默认 `summary.mode` 缺失 → 走 `trigger` 分支，`summaryTiming` 根本不参与。真要推迟摘要，改这些设置：
   - `summary.trigger_tokens`（默认 30000）
   - `summary.min_new_turns`（默认 15）
   - `summary.min_interval_turns`（默认 10）
   - 或把 `summary.mode` 设为 `"adaptive"`（会启用 `summaryTiming` + `adaptive_min_tokens`，默认 4000）

## 4. 验收与回归

- Kotlin：`GcacheModelThresholdTest`（3.8 Flash / 3.x Lite / 2.x 旧口径）、`Gemini38FlashPriceTest`（价目存在 + 手算对账 + 写缓存不重复计费）、`RpCachePrefixStabilityTest`（10 轮只追加、system 逐字不变、层序 L1→L3→L2）。
- Node：`tests/gemini-3.8-flash-price.test.js`。
- 全量：`./gradlew --no-daemon --offline --console=plain :app:testDebugUnitTest` 与 `node --test "tests/*.test.js"`。
