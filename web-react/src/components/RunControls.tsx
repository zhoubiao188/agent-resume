import { AlertTriangle, Play, PlugZap, RotateCcw, Unplug } from "lucide-react";
import type { Order, PlanResponse, RunView } from "../lib/types";
import { money, stateLabel } from "../lib/format";

interface Props {
  plan: PlanResponse | null;
  orderId: string;
  order: Order | null;
  durability: string;
  busy: boolean;
  run: RunView | null;
  connected: boolean;
  onOrderChange: (orderId: string) => void;
  onDurabilityChange: (mode: string) => void;
  onStart: () => void;
  onCrash: () => void;
  onResume: () => void;
  onDisconnect: () => void;
  onReconnect: () => void;
}

const ORDERS = ["ORDER-1001", "ORDER-1002", "ORDER-1003"];

const MODE_HINTS: Record<string, string> = {
  DURABLE: "日志 + 确定性幂等键：崩溃恢复后不重复退款",
  JOURNAL_ONLY: "只记日志：能回到正确步骤，但重试会换新键",
  NAIVE: "无日志：恢复时从头再跑一遍"
};

export function RunControls({
  plan,
  orderId,
  order,
  durability,
  busy,
  run,
  connected,
  onOrderChange,
  onDurabilityChange,
  onStart,
  onCrash,
  onResume,
  onDisconnect,
  onReconnect
}: Props) {
  const canResume = run?.state === "INTERRUPTED" || run?.state === "FAILED" ||
    (run?.state === "RUNNING" && !run.leaseHeld);

  return (
    <aside className="panel controls">
      <div className="panel-head">
        <span className="eyebrow">RUN CONTROL</span>
        <h2>运行控制</h2>
      </div>

      <label className="field">
        <span>演示订单</span>
        <select value={orderId} onChange={(event) => onOrderChange(event.target.value)}>
          {ORDERS.map((id) => (
            <option key={id} value={id}>{id}</option>
          ))}
        </select>
      </label>

      {order && (
        <div className="order-card">
          <div className="order-main">
            <strong>{order.item}</strong>
            <span className={`pill ${order.status === "PAID" ? "ok" : ""}`}>{order.status}</span>
          </div>
          <div className="order-meta">
            <span>{money(order.amountCents)}</span>
            <span>用户 {order.user}</span>
          </div>
        </div>
      )}

      <label className="field">
        <span>持久化模式</span>
        <select value={durability} onChange={(event) => onDurabilityChange(event.target.value)}>
          {(plan?.modes ?? ["DURABLE"]).map((mode) => (
            <option key={mode} value={mode}>{mode}</option>
          ))}
        </select>
      </label>
      <p className="hint">{MODE_HINTS[durability] ?? "选择持久化模式"}</p>

      <div className="button-stack">
        <button className="btn primary" onClick={onStart} disabled={busy || !order}>
          <Play size={16} />
          开始运行
        </button>
        <button className="btn danger" onClick={onCrash} disabled={busy || !order}>
          <AlertTriangle size={16} />
          故障演练（退款后崩溃）
        </button>
        <button className="btn" onClick={onResume} disabled={busy || !canResume}>
          <RotateCcw size={16} />
          恢复运行
        </button>
      </div>

      <div className="stream-controls">
        <div>
          <span className={`status-dot ${connected ? "live" : ""}`} />
          <span>{connected ? "事件流在线" : "事件流已断开"}</span>
        </div>
        <div className="stream-buttons">
          <button className="icon-btn" onClick={onDisconnect} disabled={!connected} title="断开 SSE">
            <Unplug size={15} />
          </button>
          <button className="icon-btn" onClick={onReconnect} disabled={connected || !run} title="按 Last-Event-ID 重连">
            <PlugZap size={15} />
          </button>
        </div>
      </div>

      <div className="run-meta">
        <div>
          <span>Run ID</span>
          <code>{run?.runId ?? "未创建"}</code>
        </div>
        <div>
          <span>状态</span>
          <strong className={`state-${(run?.state ?? "IDLE").toLowerCase()}`}>{stateLabel(run?.state)}</strong>
        </div>
        <div>
          <span>最后事件</span>
          <code>{run?.lastEventType ?? "—"}</code>
        </div>
        {run?.leaseOwner && (
          <div>
            <span>租约持有者</span>
            <code>{run.leaseOwner}</code>
          </div>
        )}
      </div>

      {run?.summary && (
        <div className="summary-box">
          <span className="eyebrow">RESULT</span>
          <p>{run.summary}</p>
        </div>
      )}

      <div className="step-list">
        <span className="eyebrow">PLAN</span>
        {(plan?.steps ?? []).map((step, index) => (
          <div key={step.id} className="step-mini">
            <span>{String(index + 1).padStart(2, "0")}</span>
            <div>
              <strong>{step.title}</strong>
              <code>{step.tool}</code>
            </div>
          </div>
        ))}
      </div>
    </aside>
  );
}
