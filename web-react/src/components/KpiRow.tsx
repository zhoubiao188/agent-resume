import { Radio, ReceiptText, ShieldCheck, Waves } from "lucide-react";
import type { Notification, Refund, RunView } from "../lib/types";
import { money, stateLabel } from "../lib/format";

export function KpiRow({
  run,
  lastSeq,
  refunds,
  notifications
}: {
  run: RunView | null;
  lastSeq: number;
  refunds: Refund[];
  notifications: Notification[];
}) {
  const replayed = run?.steps.filter((step) => step.replayed).length ?? 0;
  const inFlight = run?.steps.filter((step) => step.status === "IN_FLIGHT").length ?? 0;
  const refundTotal = refunds.reduce((sum, refund) => sum + refund.amountCents, 0);

  return (
    <section className="kpis">
      <article className="kpi">
        <div className="kpi-icon cyan">
          <Waves size={18} />
        </div>
        <div>
          <span className="kpi-label">运行状态</span>
          <strong className={`kpi-value state-${(run?.state ?? "IDLE").toLowerCase()}`}>
            {stateLabel(run?.state)}
          </strong>
          <span className="kpi-sub">{run?.durability ?? "DURABLE"} · {run?.leaseHeld ? "持有租约" : "无租约"}</span>
        </div>
      </article>

      <article className="kpi">
        <div className="kpi-icon violet">
          <Radio size={18} />
        </div>
        <div>
          <span className="kpi-label">SSE 事件序号</span>
          <strong className="kpi-value">{lastSeq.toString().padStart(3, "0")}</strong>
          <span className="kpi-sub">已收 {run?.eventCount ?? 0} 帧 · 断线不丢</span>
        </div>
      </article>

      <article className="kpi">
        <div className="kpi-icon green">
          <ShieldCheck size={18} />
        </div>
        <div>
          <span className="kpi-label">幂等重放</span>
          <strong className="kpi-value">{replayed}</strong>
          <span className="kpi-sub">{inFlight > 0 ? `${inFlight} 步等待恢复` : "无悬挂步骤"}</span>
        </div>
      </article>

      <article className="kpi">
        <div className="kpi-icon amber">
          <ReceiptText size={18} />
        </div>
        <div>
          <span className="kpi-label">下游退款记录</span>
          <strong className="kpi-value">{refunds.length}</strong>
          <span className="kpi-sub">{money(refundTotal)} · 通知 {notifications.length}</span>
        </div>
      </article>
    </section>
  );
}
