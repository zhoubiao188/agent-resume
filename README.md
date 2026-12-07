# AgentResume

**一个崩溃可恢复的 Java AI Agent 运行时：步进日志、fencing lease、幂等工具、SSE 断点续传。**

[![CI](https://github.com/zhoubiao188/agent-resume/actions/workflows/ci.yml/badge.svg)](https://github.com/zhoubiao188/agent-resume/actions/workflows/ci.yml)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-blue.svg)](https://adoptium.net/)
[![Spring Boot 3.5](https://img.shields.io/badge/Spring%20Boot-3.5-6db33f.svg)](https://spring.io/projects/spring-boot)
[![React 19](https://img.shields.io/badge/React-19-61dafb.svg)](https://react.dev/)
[![License: MIT](https://img.shields.io/badge/license-MIT-green.svg)](LICENSE)

> 一笔 299 元的退款，Agent 执行到第 3 步时 Pod 被滚动更新杀掉。重启后它从头再来，用户收到了两笔退款。
>
> 这不是模型的问题，是运行时缺少三样东西：**可恢复的步进日志、有 fencing 的执行租约、跨重试稳定的幂等键**。AgentResume 用一个可复现的 Spring Boot 项目把这三件事补齐。

![AgentResume Dashboard](docs/dashboard.png)

---

## 目录

- [它解决什么问题](#它解决什么问题)
- [架构](#架构)
- [核心设计](#核心设计)
- [故障注入实测](#故障注入实测)
- [快速开始](#快速开始)
- [崩溃演练](#崩溃演练)
- [API](#api)
- [测试](#测试)
- [数据目录](#数据目录)
- [生产化清单](#生产化清单)
- [代码地图](#代码地图)
- [License](#license)

## 它解决什么问题

普通后端接口失败可以重试，因为“重试一次”通常没有额外语义。Agent 不一样：它的每一步都可能调用有副作用的工具——退款、发通知、改工单、扣库存。一次崩溃恢复，可能把“重试请求”变成“重复退款”。

只做 `try/catch` 或只加日志，都覆盖不了下面四个缺口：

| 缺口 | 现场表现 | 本项目 |
| --- | --- | --- |
| 进程死了，内存里的步骤全丢 | 恢复后从头跑，重复副作用 | 每个 `INTENT` / `RESULT` 先落盘再继续 |
| 副作用成功、结果还没落盘 | 日志里只有意图，重试再扣一次钱 | 确定性幂等键 + 下游去重 |
| 两个 worker 同时恢复同一 run | 双跑、双退款 | 文件租约 + fencing token，旧 worker 写入被拒 |
| SSE 断线后前端从零开始 | 重复消息、丢消息、时间线错乱 | 事件持久化 + `Last-Event-ID` 精确回放 |

项目的目标不是“让 Agent 永不失败”，而是让失败之后**可恢复、可解释、不重复**。

## 架构

```mermaid
flowchart LR
    UI[React 19 Console] -->|REST + SSE| GW[Spring Cloud Gateway]
    GW --> AG[Agent Service]
    AG -->|journal append + fsync| J[(runs/&lt;id&gt;/steps.jsonl<br/>events.jsonl)]
    AG -->|INTENT / RESULT| J
    AG -->|Idempotency-Key| DS[Downstream Service]
    DS -->|dedupe by key| D[(refunds.jsonl<br/>notifications.jsonl)]
    AG -->|seq / Last-Event-ID| UI
```

四个进程：

- `gateway`：统一入口，SSE 长连接不被缓冲，CORS。
- `agent-service`：Agent 编排、日志、租约、故障注入、SSE。
- `downstream-service`：带幂等表的退款 / 通知服务，模拟真实下游。
- `web-react`：时间线、事件流、下游账本、断线重连。

## 核心设计

### 1. 步进日志：先写意图，再做副作用

每个步骤写两条记录：

```text
INTENT  {stepId, tool, args, idempotencyKey, phase=INTENT}
   ↓ 调用下游
RESULT  {stepId, tool, args, idempotencyKey, phase=RESULT, resultJson}
```

`INTENT` 在副作用之前 `fsync`。即使进程在 `AFTER_TOOL` 被 `kill -9`，日志里也一定有一条“我准备调用退款”的记录，恢复时知道从哪一步继续。

崩溃可能留下没有换行符的半行 JSON。`FileRunStore` 在下次追加前先补一个换行，避免新记录和残行粘在一起——这是一个很小但很真实的日志系统细节。

### 2. 危险窗口：副作用成功，结果未落盘

```text
write INTENT ──► call refund ──► write RESULT
                       ▲
                       └── 进程在这里被 kill：钱已经退了，日志还不知道
```

这个窗口无法靠日志本身消除，只能靠**幂等**兜底：

```text
idempotencyKey = sha256(runId + stepId + tool + canonical(args))
```

- 同一个 run、同一个步骤、同样的参数，重试得到同一个 key；
- 参数顺序不同不影响 key（递归 canonicalize）；
- 下游收到重复 key 时返回第一次的结果，并标记 `replayed=true`。

### 3. fencing lease：同一时刻只有一个 worker

`FileLeaseManager` 用 `FileChannel.tryLock()` 持有 run 级排它锁；每次重新获取租约，`epoch` 加一：

```text
worker A: lease epoch=1 ──► crash
worker B: lease epoch=2 ──► resume
worker A: append(token=1) ──► StaleLeaseException
```

OS 在进程死亡时自动释放文件锁，不需要 TTL 清理。生产环境把同样的语义映射到 Redis `SET NX PX` + 单调递增 fencing token，或 Postgres 行锁 + `WHERE epoch = ?`。

### 4. SSE：持久化后发布，按 seq 续传

- 每个事件有单调递增 `seq`，先写入 `events.jsonl`，再推给在线订阅者；
- 客户端断线重连带 `Last-Event-ID`（或 `?after=`）；
- 服务端在锁内完成“读 backlog + 注册订阅”，避免回放与实时流之间的空窗/重复；
- 心跳注释保持网关连接；终态事件后主动结束流。

前端收到事件先按 `seq` 去重，再渲染时间线。

## 故障注入实测

完整数据与复现命令见 [benchmark/durability-matrix.md](benchmark/durability-matrix.md)。

固定场景：`ORDER-1001` / ¥299.00，在 `refund_order` 的 `AFTER_TOOL` 执行 `halt(137)`，重启后恢复一次。

| 模式 | 崩溃后退款记录 | 恢复后退款记录 | `replayed` | 结论 |
| --- | ---: | ---: | --- | --- |
| `NAIVE` | 1 | 2 | false | 无日志，从头再跑 |
| `JOURNAL_ONLY` | 1 | 2 | false | 回到正确步骤，但换了新 key |
| `DURABLE` | 1 | 1 | true | 日志 + 稳定 key，下游去重 |

崩溃点对照（`DURABLE`）：

| 崩溃点 | 崩溃时退款 | 恢复后退款 |
| --- | ---: | ---: |
| `BEFORE_TOOL` | 0 | 1 |
| `AFTER_TOOL` | 1 | 1 |
| `AFTER_RESULT` | 1 | 1 |

> 关键结论：**日志决定“从哪继续”，幂等决定“会不会重复”。两者缺一不可。**

## 快速开始

前置：JDK 17+、Maven 3.9+、Node 20+。

```bash
git clone https://github.com/zhoubiao188/agent-resume.git
cd agent-resume

mvn -q -DskipTests package
./scripts/run-all.sh
```

脚本会依次启动 `downstream:8082`、`agent:8081`、`gateway:8080`、React `:5173`。

打开 [http://127.0.0.1:5173](http://127.0.0.1:5173)：

1. 选择 `ORDER-1001`，模式保持 `DURABLE`；
2. 点“开始运行”，看时间线走完 4 步；
3. 点“故障演练（退款后崩溃）”，观察 `s2-refund` 进入“危险窗口”；
4. 点“恢复运行”，`s2-refund` 显示“幂等重放”，下游账本仍只有 1 条退款；
5. 在事件流面板点“断开”，再点“按 Last-Event-ID 重连”，观察事件序号连续、无重复。

端口占用时可覆盖：

```bash
AGENT_PORT=18081 DOWNSTREAM_PORT=18082 GATEWAY_PORT=18080 WEB_PORT=15173 ./scripts/run-all.sh
```

只想看后端：

```bash
# terminal 1
DOWNSTREAM_DATA_DIR=./data/demo/downstream SERVER_PORT=8082 \
  java -jar downstream-service/target/downstream-service-1.0.0.jar

# terminal 2
AGENT_DATA_DIR=./data/demo/agent SERVER_PORT=8081 DOWNSTREAM_URL=http://localhost:8082 \
  java -jar agent-service/target/agent-service-1.0.0.jar

# terminal 3
AGENT_URI=http://localhost:8081 DOWNSTREAM_URI=http://localhost:8082 SERVER_PORT=8080 \
  java -jar gateway/target/gateway-1.0.0.jar
```

## 崩溃演练

进程级硬崩溃（`Runtime.halt(137)`，不走 `finally`）：

```bash
./scripts/crash-demo.sh
```

输出会验证：

```text
refunds in downstream: 1
dangling journal step:
  s1-query-order: RESULT
  s2-refund: INTENT
resume HTTP 202
RESULT
  final state        : COMPLETED
  refunds            : 1 after crash -> 1 after resume
  s2-refund replayed : True
PASS: one refund, one notification, no duplicated side effect.
```

三种模式对照：

```bash
./scripts/durability-matrix.sh
```

## API

| Method | Path | 作用 |
| --- | --- | --- |
| `POST` | `/api/runs` | 创建运行。`crashStep`/`crashMode`/`hardCrash` 用于故障演练 |
| `GET` | `/api/runs/{id}` | 运行状态、步骤、租约、摘要 |
| `POST` | `/api/runs/{id}/resume` | 获取租约并恢复执行 |
| `GET` | `/api/runs/{id}/events` | SSE；支持 `Last-Event-ID` 或 `?after=` |
| `GET` | `/api/plan` | 步骤与持久化模式 |
| `GET` | `/api/orders/{id}` | 演示订单 |
| `GET` | `/api/refunds` | 下游退款账本 |
| `GET` | `/api/notifications` | 下游通知账本 |

创建运行：

```bash
curl -X POST http://localhost:8080/api/runs \
  -H 'Content-Type: application/json' \
  -d '{
    "orderId": "ORDER-1001",
    "user": "alice",
    "amountCents": 29900,
    "reason": "用户申请退款",
    "durability": "DURABLE"
  }'
```

订阅事件：

```bash
curl -N -H 'Last-Event-ID: 3' \
  http://localhost:8080/api/runs/<runId>/events
```

## 测试

```bash
mvn test
cd web-react && npm ci && npm run build
```

31 个后端测试：

- `journal-core` 12：JSONL 追加/重载、事件序号、损坏尾行修复、租约互斥、fencing、幂等键 canonicalization；
- `downstream-service` 7：同 key 重放、不同 payload 冲突、重启恢复、API 校验；
- `agent-service` 11：三种持久化模式、三个崩溃点、SSE backlog/live、多订阅者、API 恢复；
- `gateway` 1：上下文加载。

## 数据目录

```text
data/demo/
├── agent/runs/<runId>/
│   ├── meta.json        # 不可变输入
│   ├── steps.jsonl      # INTENT / RESULT
│   ├── events.jsonl     # SSE 帧
│   ├── epoch            # fencing token
│   └── lease.lock       # OS 文件锁
└── downstream/
    ├── refunds.jsonl
    └── notifications.jsonl
```

## 生产化清单

这个仓库把“可恢复”做成可运行的最小闭环，上生产还需要：

1. **日志存储换成数据库**：`intent`、`result`、`event` 用同一事务写入；用 `(run_id, seq)` 唯一约束保证幂等；用 `WHERE fencing_token = ?` 拒绝旧 worker。
2. **租约换成 Redis/数据库**：`SET run:{id}:lease {owner} NX PX 30000`，续租失败立即停止；fencing token 必须单调递增。
3. **下游必须真的幂等**：`Idempotency-Key` 落唯一索引，键保留时间 ≥ 业务最大重试窗口；同 key 不同 payload 返回 409。
4. **工具边界**：每个工具都有超时、最大返回长度、错误分类；只对显式声明的可重试错误重试。
5. **SSE 保留策略**：事件表按时间分区/归档；`Last-Event-ID` 超出保留窗口时返回 `410`，前端转“重新拉快照”。
6. **可观测性**：每个 event 带 `traceId`、`runId`、`stepId`、`tool`、`attempt`、`latencyMs`；对“恢复次数/重放次数/悬挂意图数”建告警。
7. **权限与审批**：恢复接口、故障注入接口、下游幂等键重置接口都必须鉴权；高风险工具走人工审批。
8. **模型替换**：把 `ScriptedChatModel` 换成 OpenAI-compatible / Spring AI 实现，编排与恢复代码不变。

## 代码地图

```text
journal-core/
  FileRunStore.java        JSONL 追加、fsync、序号、fencing 校验
  FileLeaseManager.java    文件锁 + epoch
  IdempotencyKeys.java     确定性 key + 参数 canonicalization
agent-service/
  worker/AgentOrchestrator.java   步进循环、崩溃点、幂等键选择
  worker/FaultInjector.java       BEFORE_TOOL / AFTER_TOOL / AFTER_RESULT
  worker/RunEventBus.java         持久化后发布 + backlog
  api/SseController.java          Last-Event-ID 回放 + 心跳
  api/RunService.java             创建 / 恢复 / 状态
downstream-service/
  DownstreamStore.java             key 去重 + 冲突检测 + 文件持久化
web-react/
  src/lib/sse.ts                  断线重连与 seq 去重
  src/components/Timeline.tsx     危险窗口可视化
scripts/
  crash-demo.sh                   进程级硬崩溃演练
  durability-matrix.sh            三种模式对照
```

## 配套文章

- CSDN：[kill -9 之后，同一笔退款发了两次：Spring Boot 3 + Spring Cloud Gateway + React 做一套崩溃可恢复的 Agent 运行时（附完整源码）](https://blog.csdn.net/qwe86314/article/details/171972449)
- InfoQ 写作社区：[《Agent 崩在退款之后、记账之前：一次不重复退款的运行时实现》](https://xie.infoq.cn/article/c1ef764ba6e58546393c3abc1)

仓库内草稿：[docs/csdn-article.md](docs/csdn-article.md)。

## License

[MIT](LICENSE)
