# docs 索引

> **活跃入口 · 最后核对：2026-11-29，main @ `091a180`（= [v1.9.3 测试版](https://github.com/ccao43043-jpg/ai-chat-native/releases/tag/v1.9.3) pre-release）。**
> 注意：本仓库 git 历史于 2026-11-24 以 v1.8.1 发布提交重建（初始提交 `e5a9646`）；旧文档中的 SHA（`5e4502a` / `29a349f` / `2e7794d` 等）不在本地历史，GitHub 固定 SHA 链接与 Releases 仍可查。

## 一眼规则

1. 当前状态/优先级只看 [MASTER-PLAN.md](MASTER-PLAN.md) §2；代码完成、自动化验证、已发布、真机验收分开记。
2. 具体设计看三个专项 PLAN；标成「原方案/拟议」的 API、开关、UI 不表示已经可用。源码与文档冲突时先核对，不能凭勾选宣称实现（例：[PLAN-ALGO-CACHE.md](PLAN-ALGO-CACHE.md) 中「autoBudget 无生产调用方」的表述已过时，B2 已随 v1.8.0 接线，以源码与总计划为准）。
3. 契约看 [NATIVE_REWRITE_SPEC.md](NATIVE_REWRITE_SPEC.md)（起点是旧重写规格，文首有当前覆盖说明）；签名只按 [SIGNING.md](SIGNING.md)，发版操作按 [RELEASE.md](RELEASE.md)。

## 当前入口

| 文件 | 类型 / 本次核对状态 | 用途 |
|---|---|---|
| [HANDOVER-2026-11-28.md](HANDOVER-2026-11-28.md) | 活跃交接 · **自包含，可整份交给接手 AI** | 交接点状态（两个未推送提交）、拆分第一步明细与后续步骤、边界规则、本机构建环境 |
| [MASTER-PLAN.md](MASTER-PLAN.md) | 活跃 · 唯一执行清单 · **2026-11-28 已回写至 v1.9.1** | 当前基线、完成项、剩余任务与优先级 |
| [ASSESS-2026-11-28.md](ASSESS-2026-11-28.md) | 活跃 · 本轮评估 · 基线核对快照，非执行清单 | 四维评估（代码架构/质量门/发布与 git/文档体系）：推送状态澄清、拆分第一步复核、勘误（ui `plugins.js` 引用 12→11、instrumented 18→CI 16 + 未跟踪 2）与未复核/未覆盖边界 |
| [ASSESS-2026-11-21.md](ASSESS-2026-11-21.md) | 执行记录 · **T5 四指标表截至 2026-11-28 仍无回填**（原排期 2026-11-23 周日晚） | T4 关账结论（旁路误认）、四指标表、真机验收记录区 |
| `tools/billing/`（仓库根，不在 docs） | 对账工具 · fixture 自测通过 · **等待真实账单跑 T5** | OpenRouter CSV 对账三件套（shape/phase/flex），口径三条内建，见其 README |
| [PLAN-ALGO-CACHE.md](PLAN-ALGO-CACHE.md) | 活跃专项 · B1/B3/B5/B6 已落地；**B2 已随 v1.8.0 接线（默认 legacy，auto 转正待验证）**；B4 待做 | 算法/缓存细节与已实现、拟议开关的区别 |
| [PLAN-CONTEXT-ARCH.md](PLAN-CONTEXT-ARCH.md) | 实施记录 + 剩余范围 | M1–M7 核心已落地；统一召回默认 false（源码复核于 2026-11-28）；AutoChar 完整 S3 另记欠账 |
| [PLAN-AUTOCHAR-WORLD.md](PLAN-AUTOCHAR-WORLD.md) | **主体已随 v1.8.1 发布**；专项测试与真机验收待做 | 三档设置、世界作用域询问状态、分批角色书已发布；批次级测试断言、Compose 测试项、真实模型验收仍欠 |
| [HANDOVER-1.8.0-2026-11-23.md](HANDOVER-1.8.0-2026-11-23.md) | 交接记录 · **其 §3 功能实际随 v1.8.1（2026-11-24）发布**，内部所称「1.8.0」≠ GitHub 的 v1.8.0 | 实现范围、原定验收与测试欠账（AutoChar 测试、lint、release 流程） |
| [RELEASE-1.8.0-PLAN-2026-11-23.md](RELEASE-1.8.0-PLAN-2026-11-23.md) | 执行计划 · **对应功能已作为 v1.8.1 发布；GitHub v1.8.0（旁路分账批次）已于 2026-11-21 发布** | 1.8 批次的五项口径、验收证据与发布边界；历史执行记录 |
| [PLAN-WEEKEND-2026-11-22.md](PLAN-WEEKEND-2026-11-22.md) | 执行计划 · **收口期已过；T5 对账未完成，其余项以 MASTER-PLAN 回写为准** | 周末收口的时段、判据与装机记录 |
| [ASSESS-2026-11-20.md](ASSESS-2026-11-20.md) | 历史审计快照，非执行清单 | v1.7.9 的代码/测试/CI/发布证据、勘误及未确认边界 |
| [GLM-WEEKEND-AUDIT.md](https://github.com/ccao43043-jpg/ai-chat-native/pull/122/files) / [GLM-WEEKEND-REPORT.md](https://github.com/ccao43043-jpg/ai-chat-native/pull/122/files) | **PR #122 截至 2026-11-28 仍 OPEN**，合并后转正式条目 | EXPERIENCE-GUARD 只读审计（17 项）与周末报告 |
| [NATIVE_REWRITE_SPEC.md](NATIVE_REWRITE_SPEC.md) | 契约 + 历史起点 | 行为对齐与 §3.5 差异登记；旧证书和旧里程碑不是当前发布指令 |
| [SIGNING.md](SIGNING.md) | 现行手册 | 固定指纹（`a228…2f52`）与覆盖安装前提；私钥/密码永不入库 |
| [RELEASE.md](RELEASE.md) | 现行手册 | debug/release 区别、R8、签名门与装机 smoke；仅编译不代表运行验收 |
| [GitHub Releases](https://github.com/ccao43043-jpg/ai-chat-native/releases) | 发布事实来源 | v1.8.0（2026-11-21）/ v1.8.1（11-24）/ v1.9.0（11-24）/ v1.9.1（11-27）四版产物、SHA-256 与验证记录 |

## 历史与参照（保留原路径）

| 文件 | 快照 / 状态 | 用途 |
|---|---|---|
| [ASSESS-2026-11-17.md](ASSESS-2026-11-17.md) | v1.5.2 核对快照 | 保留当时的发现、评分与证据；不是当前欠账 |
| [REVIEW-2026-11-16.md](REVIEW-2026-11-16.md) | 历史评审，含后续回写 | 查历史问题根因；§6 不再滚动维护 |
| [OPTIMIZATION-ADVISORY.md](OPTIMIZATION-ADVISORY.md) | 历史战略/算法评估 | 当时的 D1–D11 映射与建议；实现状态看总计划 |
| [ROADMAP.md](ROADMAP.md) | 已归档 | 早期功能追赶过程，不恢复为活跃路线 |
| [structured-diff-plan.md](structured-diff-plan.md) | 实现已落地，历史方案归档 | 原案与实际显式 null 方案、验证边界；真机清单不自动勾选 |
| [UI_DIFF.md](UI_DIFF.md) | 历史逐屏对照 | v0.29 与原生 v1.0.0 的参照 |
| [plugins/README.md](plugins/README.md) 及同目录设计稿 | 旧 JS 插件历史参照 | 不能当作 Kotlin 插件接口或当前启用状态；当前边界看 CONTEXT，算法看 ALGO-CACHE |
| [COST-AUDIT-2026-11-21.md](COST-AUDIT-2026-11-21.md) | 历史审计快照 · **唯一归档候选**：全仓 0 引用、内容已被 v1.8.0 批次吸收；保留原路径不移动 | 成本第一轮只读审计（基线 `70be70b`）；实现状态看 MASTER-PLAN 与 RELEASE-1.8.0-PLAN |
| [COST-OPTIMIZATION-REPORT-2026-11-22.md](COST-OPTIMIZATION-REPORT-2026-11-22.md) | 历史执行记录 · 内容 = v1.8.0 批次（PR #123）；全仓 1 处引用（RELEASE-1.8.0-PLAN-2026-11-23.md:187） | 周末成本守卫 C1–C5 执行报告与四维口径 |
| [PLAN-WEEKEND-2026-11-21.md](PLAN-WEEKEND-2026-11-21.md) | 历史存档（自标 📦）；其任务书 `PLAN-COST-OPTIMIZATION-WEEKEND-2026-11-21.md` 不在仓库，属断链 | 周末计划与时段安排；后续排期由 PLAN-WEEKEND-2026-11-22.md 接管 |

## 维护约定

- 完成项同时记录实现提交、测试范围、发布版本与未验部分，不再用混合百分比。
- 历史评估不重写成今天的结果；补顶部跳转与后续更正即可，避免断旧链接。
- 新增/整理文档同步本索引；完成状态回写 MASTER-PLAN，不要求再回写历史 REVIEW §6。
- 变更后检查本地相对链接、锚点与 `git diff --check`；检查文档不等于重跑功能测试。
