# 故障注入实测：日志、幂等键与重复副作用

生成时间：2026-12-07  
环境：macOS 14 / Apple Silicon / JDK 19.0.2 / Spring Boot 3.5.16 / Spring Cloud 2025.0.3

## 实验设置

- 订单：`ORDER-1001`，金额 29900 分（¥299.00）
- 流程：`query_order → refund_order → notify_user → final_answer`
- 崩溃点：`refund_order` 的 `AFTER_TOOL`，即下游退款已经成功、`RESULT` 还没写入日志
- 崩溃方式：`Runtime.getRuntime().halt(137)`，不走 `finally`、不释放租约、不写终止事件
- 恢复方式：重启 Agent 进程，对同一个 `runId` 调用 `POST /api/runs/{id}/resume`
- 每个模式使用独立的下游数据目录，保证退款计数从 0 开始
- 命令：`AGENT_PORT=18083 DOWNSTREAM_PORT=18082 ./scripts/durability-matrix.sh`

## 三种持久化模式

| 模式 | 崩溃后退款记录 | 恢复后退款记录 | `s2-refund.replayed` | 最终状态 |
| --- | ---: | ---: | --- | --- |
| `NAIVE` | 1 | 2 | false | COMPLETED |
| `JOURNAL_ONLY` | 1 | 2 | false | COMPLETED |
| `DURABLE` | 1 | 1 | true | COMPLETED |

关键结论：

1. **只加日志不够。** `JOURNAL_ONLY` 能回到正确步骤，但重试换了一个新的幂等键，下游仍然把它当成第二笔退款。
2. **日志 + 确定性幂等键才够。** `DURABLE` 的恢复请求确实又发了一次（`refundCalls=2`），但下游按同一个 key 返回原记录，账本只有 1 条。
3. **恢复后流程能继续。** 三种模式最终都 `COMPLETED`，区别只在副作用是否重复。

## 崩溃点对照（DURABLE 模式）

| 崩溃点 | 崩溃时退款 | 恢复后退款 | 说明 |
| --- | ---: | ---: | --- |
| `BEFORE_TOOL` | 0 | 1 | 意图已落盘，副作用未发生；重试执行一次 |
| `AFTER_TOOL` | 1 | 1 | 最危险窗口；下游按 key 去重 |
| `AFTER_RESULT` | 1 | 1 | 结果已落盘；恢复时直接跳过，不再调用 |

## SSE 续传

真实进程演练中，客户端以 `Last-Event-ID: 3` 重连：

- 服务端补发 seq `4..11`，共 8 帧
- 其中 seq `4` 是崩溃前留下的 `tool.intent`，seq `5` 是重启后的 `run.resumed`
- 丢失帧：0
- 重复帧：0

SSE 帧在发布前先写入 `events.jsonl`，因此重连时可以从日志精确回放，而不是依赖进程内缓存。

## 自动化测试

`mvn test`：31 个测试全部通过。

- `journal-core`：12（JSONL 落盘、事件序号、fencing、幂等键）
- `downstream-service`：7（幂等退款、冲突检测、重启恢复）
- `agent-service`：11（崩溃窗口、三种持久化模式、SSE 回放、API 恢复）
- `gateway`：1（上下文加载）
