一笔 299 元的退款，用户收到了两笔。

监控上看，这次运行几乎是“完美”的：接口全部 200，P95 耗时 412ms，错误率 0，没有一条 ERROR 日志。Agent 也确实完成了任务——它只是完成了两次。

事故复盘时，时间线是这样的：

```text
10:42:11.203  run 创建，开始执行
10:42:11.417  query_order 成功
10:42:11.663  refund_order 调用下游成功，退款 299 元
10:42:11.981  Pod 收到 SIGTERM（滚动更新）
10:42:12.104  进程退出，RESULT 还没写进日志
10:42:12.736  新 Pod 启动，用户点了“重试”
10:42:12.988  Agent 从头开始，再次调用 refund_order
10:42:13.201  第二笔 299 元退款成功
```

第一笔退款成功、结果没落盘，进程就没了。新进程不知道“钱已经退了”，于是又退了一次。

这不是模型不够聪明，也不是提示词没写好。这是 Agent 运行时缺少三样工程能力：**可恢复的步进日志、有 fencing 的执行租约、跨重试稳定的幂等键**。

本文用一个完整可运行的项目 AgentResume 把这三件事讲清楚。技术栈是 Spring Boot 3.5 + Spring Cloud Gateway + React 19，后端 31 个测试，配一套真实的 `kill -9` 故障注入实验。完整源码在文末 GitHub。

## 一、为什么 Agent 的“重试”比普通接口危险

普通后端接口失败，重试通常是安全的：查询失败了再查一次，列表拉取失败了再拉一次，最多多消耗一点资源。

Agent 不一样。它的每一步都可能调用有副作用的工具：

- `refund_order`：退款；
- `notify_user`：发短信/邮件；
- `update_ticket`：改工单状态；
- `deduct_stock`：扣库存；
- `create_invoice`：开票。

这些动作执行两次，就是两次真实业务。更麻烦的是，Agent 的执行链路比普通接口长：模型决策、工具调用、结果回传、下一轮决策。任何一步崩溃，恢复时都要回答三个问题：

1. 上次执行到哪了？
2. 那一步的副作用到底发生了没有？
3. 如果发生了，我能不能安全地再问一次结果？

只加日志，只能回答第一个问题。只加幂等，回答不了第一个问题。两个都要。

我把这类系统的缺口整理成一张表：

| 缺口 | 现场表现 | 常见“修复” | 为什么不够 |
| --- | --- | --- | --- |
| 进程死了，内存状态全丢 | 恢复后从头跑 | 加 `try/catch` | 进程被 kill 时 catch 不会执行 |
| 副作用成功、结果没落盘 | 日志只有意图，重试再扣钱 | 加日志 | 日志不知道下游到底成功没有 |
| 两个 worker 同时恢复 | 双跑、双退款 | 加分布式锁 | 锁过期后旧 worker 可能继续写 |
| SSE 断线 | 前端从零开始、重复消息 | 前端去重 | 服务端没有可回放的事件流 |

## 二、先把失败模型画出来

一个带副作用的 Agent 步骤，正确写法是两段式：

```text
写 INTENT（我要调用 refund_order，参数、幂等键）
        ↓
调用下游 refund_order
        ↓
写 RESULT（退款单号、是否重放）
        ↓
下一步
```

围绕这段流程，崩溃只可能发生在三个位置：

```text
        A                 B                       C
        │                 │                       │
写 INTENT ──► 调用下游 ──► 写 RESULT ──► 下一步
        │                 │                       │
    崩溃在这里        崩溃在这里               崩溃在这里
    副作用没发生      副作用已发生             结果已落盘
```

- **A（BEFORE_TOOL）**：意图写了，副作用没发生。恢复时重试一次，安全。
- **B（AFTER_TOOL）**：副作用发生了，结果没写。这是最危险的窗口。
- **C（AFTER_RESULT）**：结果已落盘。恢复时直接跳过，安全。

真正难的是 B。日志只能告诉你“我准备调用退款”，不能告诉你“退款到底成功没有”。要跨过这个窗口，必须让下游具备幂等能力：**同一个幂等键，无论来多少次，只产生一次副作用**。

所以结论不是“加日志”，而是：

> **日志决定恢复时从哪里继续，幂等决定继续时会不会重复。两者缺一不可。**

## 三、整体架构

项目拆成四个进程，尽量贴近真实生产，而不是一个大 Demo：

```text
┌────────────────────┐
│  React 19 Console  │  时间线 / 事件流 / 下游账本 / 断线重连
└─────────┬──────────┘
          │ REST + SSE
┌─────────▼──────────┐
│ Spring Cloud       │  统一入口、CORS、SSE 长连接
│ Gateway            │
└─────────┬──────────┘
          │
┌─────────▼──────────┐        ┌─────────────────────┐
│ Agent Service      │───────►│ Downstream Service  │
│ 编排 / 日志 / 租约 │  HTTP  │ 退款 / 通知（幂等） │
│ 故障注入 / SSE     │        │ refunds.jsonl       │
└─────────┬──────────┘        └─────────────────────┘
          │
┌─────────▼──────────────────────────────────────────┐
│ runs/<runId>/                                      │
│   meta.json      不可变输入                        │
│   steps.jsonl    INTENT / RESULT                   │
│   events.jsonl   SSE 帧（seq 单调递增）            │
│   epoch          fencing token                     │
│   lease.lock     OS 文件锁                         │
└────────────────────────────────────────────────────┘
```

Agent 的流程只有四步，够短，便于把故障窗口说清楚：

```text
s1-query-order  查询订单（只读）
s2-refund       发起退款（副作用）
s3-notify       通知用户（副作用）
s4-answer       生成结论（纯函数）
```

## 四、步进日志：先写意图，再做副作用

核心记录只有两种 phase：

```java
public record StepRecord(
        String stepId,
        String tool,
        Map<String, Object> args,
        String idempotencyKey,
        StepPhase phase,      // INTENT / RESULT
        boolean ok,
        String resultJson,
        boolean replayed,
        String error,
        Instant at
) {
    public static StepRecord intent(String stepId, String tool, Map<String, Object> args,
                                    String idempotencyKey, Instant at) {
        return new StepRecord(stepId, tool, args, idempotencyKey, StepPhase.INTENT,
                false, null, false, null, at);
    }

    public static StepRecord result(StepRecord intent, boolean ok, String resultJson,
                                    boolean replayed, String error, Instant at) {
        return new StepRecord(intent.stepId(), intent.tool(), intent.args(),
                intent.idempotencyKey(), StepPhase.RESULT, ok, resultJson, replayed, error, at);
    }
}
```

编排器在调用工具前写 `INTENT`，在工具返回后写 `RESULT`。写 `INTENT` 时必须 `fsync`，否则进程崩溃时这条记录可能还在页缓存里：

```java
private void appendLine(String runId, String fileName, byte[] bytes) {
    Path path = runDir(runId).resolve(fileName);
    ByteBuffer buffer = ByteBuffer.allocate(bytes.length + 1);
    buffer.put(bytes);
    buffer.put((byte) '\n');
    buffer.flip();

    try (FileChannel channel = FileChannel.open(path,
            StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {

        // 崩溃可能留下没有换行符的半行 JSON。
        // 不先补换行，下一条记录会和残行粘在一起，两条都读不出来。
        if (channel.size() > 0 && !endsWithNewline(path)) {
            channel.write(ByteBuffer.wrap(new byte[]{'\n'}));
        }
        while (buffer.hasRemaining()) {
            channel.write(buffer);
        }
        channel.force(true);
    }
}
```

这段“补换行”的代码不是洁癖。故障注入时真的会留下半行：

```text
{"seq":2,"runId":"run-abc","type":"tool.intent"
```

如果下一次追加直接写，就会变成：

```text
{"seq":2,...{"seq":3,...}
```

两条事件一起坏掉。日志系统的健壮性，往往就藏在这种一行代码里。

## 五、幂等键：同一个步骤，重试必须是同一个 key

幂等键不能随机，也不能用“第几次尝试”参与计算。它必须由**业务上同一个动作**唯一决定：

```java
public static String of(String runId, String stepId, String tool, Map<String, Object> args) {
    String material = runId + "\n" + stepId + "\n" + tool + "\n"
            + JsonCodec.write(canonical(args));
    return "idem_" + sha256Hex(material);
}
```

`canonical` 会递归排序 Map 的 key。`{orderId, amountCents, reason}` 和 `{reason, amountCents, orderId}` 必须得到同一个 key，否则一次普通的参数重排就会变成一笔新退款。

下游是最后一道防线：

```java
public synchronized RefundRecord refund(String idempotencyKey, RefundRequest request) {
    RefundRecord existing = refundsByKey.get(idempotencyKey);
    if (existing != null) {
        if (!existing.orderId().equals(request.orderId())
                || existing.amountCents() != request.amountCents()
                || !existing.reason().equals(request.reason())) {
            throw new IdempotencyConflictException(idempotencyKey);
        }
        return existing.asReplay();   // replayed = true
    }

    RefundRecord record = new RefundRecord(
            "rf_" + UUID.randomUUID().toString().substring(0, 12),
            request.orderId(), request.amountCents(), request.reason(),
            idempotencyKey, false, Instant.now());
    refundsByKey.put(idempotencyKey, record);
    refunds.add(record);
    refundLog.append(record);         // 和内存写入一起落盘
    return record;
}
```

这里有两个细节：

1. **同 key 同 payload**：返回第一次的结果，标记 `replayed=true`，不新增记录。
2. **同 key 不同 payload**：返回 409。这说明调用方把 key 用错了，不能悄悄接受。

Agent 侧只在 `DURABLE` 模式下复用日志里的 key：

```java
String attemptKey = mode == DurabilityMode.DURABLE
        ? intent.idempotencyKey()
        : "idem_" + UUID.randomUUID().toString().replace("-", "");

faults.maybeCrash(runId, plan.id(), CrashMode.BEFORE_TOOL);

ToolResult result;
try {
    result = tools.get(intent.tool())
            .execute(new ToolContext(meta, intent, completed, attemptKey));
} catch (SimulatedCrashException e) {
    throw e;
} catch (Exception e) {
    result = ToolResult.fail(e.getMessage());
}

// 危险窗口：副作用已经发生，RESULT 还没写
faults.maybeCrash(runId, plan.id(), CrashMode.AFTER_TOOL);

StepRecord done = StepRecord.result(intent, true, result.json(),
        result.replayed(), null, Instant.now());
if (mode != DurabilityMode.NAIVE) {
    store.appendStep(runId, fencingToken, done);
}
```

注意 `AFTER_TOOL` 的位置：它在工具返回之后、`RESULT` 落盘之前。故障注入就是在这里 `halt(137)`，精确复现“钱退了但日志不知道”的窗口。

## 六、fencing lease：同一时刻只能有一个 worker

有了日志和幂等，还不够。两个 worker 同时恢复同一个 run，会发生什么？

- 两个都读到 dangling INTENT；
- 两个都调用退款；
- 两个都用同一个 key。

下游会去重，所以副作用只有一次。但两个 worker 会同时往后写事件、写步骤，日志里出现重复的 `RESULT`，SSE 出现重复帧，甚至一个 worker 把另一个覆盖掉。

所以还需要一把带 fencing token 的租约：

```java
FileChannel channel = FileChannel.open(dir.resolve("lease.lock"),
        StandardOpenOption.CREATE, StandardOpenOption.WRITE);
FileLock lock = channel.tryLock();
if (lock == null) {
    return Optional.empty();   // 已有 worker
}

long epoch = incrementEpoch(dir.resolve("epoch"));  // 1, 2, 3...
```

每次重新获取租约，`epoch` 加一。所有写操作都要带 token：

```java
private void verifyFencing(String runId, long fencingToken) {
    long current = currentEpoch(runId);
    if (fencingToken != current) {
        throw new StaleLeaseException(runId, fencingToken, current);
    }
}
```

旧 worker 如果没死透、醒来继续写，会拿到 `StaleLeaseException`，而不是把新 worker 的日志搅乱。

文件锁的好处是：进程被 kill，OS 自动释放，不需要 TTL 清理。生产环境可以把同样的语义映射到：

- Redis：`SET run:{id}:lease {owner} NX PX 30000`，续租失败立即停；
- Postgres：`SELECT ... FOR UPDATE` 或 `UPDATE ... WHERE fencing_token = ?`；
- 关键不是用哪种存储，而是**token 必须单调递增，写入必须校验**。

## 七、SSE：事件先落盘，再发布

前端要看到 Agent 的实时执行过程，SSE 是最自然的协议。但“实时”不等于“可以不持久化”。

AgentResume 的每个事件都有单调递增的 `seq`：

```json
{
  "seq": 4,
  "runId": "run-ebfce841e3",
  "type": "tool.intent",
  "stepId": "s2-refund",
  "message": "发起退款",
  "data": {
    "tool": "refund_order",
    "args": {"orderId": "ORDER-1001", "amountCents": 29900},
    "idempotencyKey": "idem_c763..."
  }
}
```

写入顺序是：**先 append 到 `events.jsonl`，再推给在线订阅者**。这样即使进程在推送前崩溃，重连也能从日志回放。

订阅时有一个容易写错的并发点：先读 backlog、再注册 listener，中间可能漏事件；先注册 listener、再读 backlog，可能重复。实现里用同一把锁把两件事包住：

```java
public Subscription subscribe(String runId, long afterSeq, Consumer<RunEvent> listener) {
    Channel channel = channels.computeIfAbsent(runId, ignored -> new Channel());
    Subscriber subscriber = new Subscriber(afterSeq, listener);

    synchronized (channel.monitor) {
        long last = afterSeq;
        for (RunEvent event : store.eventsAfter(runId, afterSeq)) {
            if (event.seq() > last) {
                listener.accept(event);
                last = event.seq();
            }
        }
        subscriber.lastDelivered = last;
        channel.subscribers.add(subscriber);
    }
    return () -> { synchronized (channel.monitor) {
        channel.subscribers.remove(subscriber);
    }};
}
```

服务端同时支持两种续传参数：

- 标准 `Last-Event-ID` 请求头（浏览器 `EventSource` 自动重连会带）；
- `?after=seq` 查询参数（前端手动重连时使用）。

真实演练里，客户端以 `Last-Event-ID: 3` 重连，服务端补发 `4..11` 共 8 帧：

```text
id:4  event:tool.intent     崩溃前留下的退款意图
id:5  event:run.resumed     重启后的恢复事件
id:6  event:tool.result     refund_order replayed=true
id:7  event:tool.intent     notify_user
id:8  event:tool.result     notification
id:9  event:tool.intent     final_answer
id:10 event:tool.result     summary
id:11 event:run.completed   完成
```

丢失 0 帧，重复 0 帧。

## 八、真实故障注入：三种模式，同一把刀

实验不是“模拟一下异常”，而是真的把进程干掉：

```java
if (plan.hard()) {
    // 模拟 SIGKILL：不走 finally、不释放租约、不写终止事件
    Runtime.getRuntime().halt(137);
}
```

`halt` 会跳过 shutdown hook 和 `finally`，比 `System.exit` 更接近 `kill -9`。

固定场景：订单 `ORDER-1001`，金额 29900 分，在 `refund_order` 的 `AFTER_TOOL` 崩溃，重启后恢复一次。三种模式各跑一遍：

| 模式 | 崩溃后退款记录 | 恢复后退款记录 | `s2-refund.replayed` | 最终状态 |
| --- | ---: | ---: | --- | --- |
| `NAIVE`（无日志） | 1 | 2 | false | COMPLETED |
| `JOURNAL_ONLY`（只记日志） | 1 | 2 | false | COMPLETED |
| `DURABLE`（日志 + 稳定 key） | 1 | 1 | true | COMPLETED |

这组数据最值得看的是中间一行：**只加日志，仍然退了两笔**。

因为 `JOURNAL_ONLY` 虽然能回到 `s2-refund`，但它重试时生成了一个新 key：

```text
第一次：INTENT(key=A) -> refund -> 下游新增 A
崩溃
恢复：  INTENT(key=A) 读到，但重试使用 key=B -> 下游新增 B
```

日志解决了“从哪继续”，没有解决“继续时会不会重复”。

`DURABLE` 模式里，恢复请求其实也发了第二次。下游的 `refundCalls` 是 2，但 `refunds` 只有 1 条，因为第二次带了同一个 key，被去重了。

再看崩溃点对照：

| 崩溃点 | 崩溃时退款 | 恢复后退款 | 说明 |
| --- | ---: | ---: | --- |
| `BEFORE_TOOL` | 0 | 1 | 意图已落盘，副作用未发生，重试一次 |
| `AFTER_TOOL` | 1 | 1 | 最危险窗口，下游按 key 去重 |
| `AFTER_RESULT` | 1 | 1 | 结果已落盘，恢复时直接跳过 |

一句话总结：

> **日志决定“从哪继续”，幂等决定“会不会重复”。**

## 九、前端：把危险窗口画出来

只给一个“成功/失败”的页面，是看不清 Agent 运行的。控制台把每一步的状态、幂等键、结果 JSON 和下游账本都摊开：

- `s2-refund` 处于 `IN_FLIGHT` 时，显示红色“危险窗口”提示；
- 恢复后该步骤出现“幂等重放”徽章，结果 JSON 里 `replayed=true`；
- 右侧下游账本始终只有 1 条退款；
- 事件流显示 `last #12`、`去重 0`、`重连 1`，断线重连后序号连续。

前端重连的核心不复杂，关键是记住最后收到的 seq：

```ts
const source = new EventSource(
  `${BASE}/api/runs/${runId}/events?after=${lastSeq}`
);
```

浏览器原生的 `EventSource` 会自动重连并带 `Last-Event-ID`；手动“断开/重连”时，用 `after` 参数显式指定。两种方式服务端都支持。

## 十、踩过的坑

### 1. 半行 JSON 会把下一条记录一起弄坏

崩溃可能留下没有换行符的残行。下一次追加会直接粘上去，两条记录都解析失败。修复：追加前检查文件最后一个字节，不是 `\n` 就先补一个。

### 2. 事件序号不能从 1 重新开始

重启后如果内存计数器归零，新事件会和旧事件撞 seq，客户端按 seq 去重时会把新事件当成重复。修复：初始化时从 `events.jsonl` 的最后一条恢复 `seq`。

### 3. SSE 的 backlog 和 live 流之间有竞态

先读历史再注册监听，会漏掉中间事件；先注册再读，会重复。修复：用同一把锁包住“读 backlog + 注册订阅”，并在订阅者里记录 `lastDelivered`，发布时跳过已发送的 seq。

### 4. 终态事件后不要让前端无限重连

`run.completed` / `run.interrupted` / `run.failed` 之后，服务端会主动结束 SSE。前端收到终态事件要关闭 `EventSource`，否则浏览器会自动重连，日志里出现无意义的连接。恢复运行时再手动建立新连接。

### 5. `FileLock` 在同一 JVM 里会抛 `OverlappingFileLockException`

同一个进程内用两个 channel 锁同一个文件，`tryLock` 会抛异常，而不是返回 null。必须捕获它并当成“已被占用”。

### 6. 网关要允许 SSE 长连接

Spring Cloud Gateway 默认的响应超时会把长连接掐掉。项目把 `response-timeout` 设为 3600s，并每 10s 发一次 SSE comment 心跳。另外，Spring Cloud 2025 里旧的 `spring-cloud-starter-gateway` 已标记废弃，应改用 `spring-cloud-starter-gateway-server-webflux`。

### 7. 测试里的内存下游会跨用例累积

`InMemoryDownstreamClient` 是单例 Bean，多个测试用例共用，退款记录会越积越多。加 `reset()` 在 `@BeforeEach` 清理，否则断言“只有 1 条退款”会随机失败。这类测试隔离问题，和业务 Bug 很像，但根因完全不同。

## 十一、上生产还要补什么

这个仓库把“崩溃可恢复”做成了最小闭环，但离生产还有距离：

1. **日志存储换成数据库**：`intent`、`result`、`event` 尽量在同一事务写入；用 `(run_id, seq)` 唯一约束保证幂等；写入带 `WHERE fencing_token = ?`。
2. **租约换成 Redis/数据库**：设置 TTL 和续租；续租失败立即停止执行，不要“再跑一步看看”。
3. **下游幂等键落唯一索引**：保留时间至少覆盖最大重试窗口；同 key 不同 payload 必须 409。
4. **工具边界**：每个工具都有超时、最大返回长度、错误分类；只对显式声明的可重试错误重试。
5. **事件保留策略**：`Last-Event-ID` 超出保留窗口时返回 410，前端改为重新拉快照，而不是无限重放。
6. **可观测性**：每个事件带 `traceId`、`runId`、`stepId`、`tool`、`attempt`、`latencyMs`；对“悬挂意图数、恢复次数、重放次数”建告警。
7. **权限与审批**：恢复接口、故障注入接口、幂等键重置接口都要鉴权；高风险工具继续走人工审批。
8. **模型可替换**：把 `ScriptedChatModel` 换成 Spring AI / OpenAI-compatible 实现，编排和恢复代码不需要改。

## 十二、跑起来

```bash
git clone https://github.com/zhoubiao188/agent-resume.git
cd agent-resume

mvn -q -DskipTests package
./scripts/run-all.sh
```

打开 `http://127.0.0.1:5173`：

1. 选择 `ORDER-1001`，模式保持 `DURABLE`；
2. 点“开始运行”，看 4 步走完；
3. 点“故障演练（退款后崩溃）”，观察 `s2-refund` 进入危险窗口；
4. 点“恢复运行”，该步骤显示“幂等重放”，下游账本仍然只有 1 条退款；
5. 断开 SSE 再重连，事件序号连续、无重复。

也可以直接跑进程级崩溃演练：

```bash
./scripts/crash-demo.sh
./scripts/durability-matrix.sh
```

测试：

```bash
mvn test
cd web-react && npm ci && npm run build
```

31 个后端测试覆盖：JSONL 落盘与损坏尾行修复、事件序号、文件租约与 fencing、幂等键 canonicalization、下游幂等与冲突、三个崩溃点、三种持久化模式、SSE backlog/live、API 恢复。

## 最后

Agent 的可靠性，不取决于模型多聪明，而取决于失败之后，系统还能不能守住业务不变量。

模型会超时，工具会报错，Pod 会被回收，SSE 会断线。这些都是常态，不是异常。真正要设计的是：**当这些事情发生时，退款不会多一笔，通知不会多一条，用户看到的时间线不会重影。**

步进日志让恢复有据可依，幂等键让重试没有副作用，fencing 租约让并发不会互相踩踏，持久化 SSE 让前端断线后还能接上。这四件事做好，Agent 才敢真正进入生产。

完整代码、31 个测试、故障注入脚本都在这里：

**GitHub：https://github.com/zhoubiao188/agent-resume**

如果这个项目对你有帮助，欢迎点个 Star；也欢迎在评论区聊聊你们是怎么做 Agent 崩溃恢复和工具幂等的。
