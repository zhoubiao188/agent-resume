import { AlertTriangle, CheckCircle2, Circle, Loader2, ShieldCheck } from "lucide-react";
import type { RunView, StepView } from "../lib/types";
import { clock, prettyJson, shortKey } from "../lib/format";

function StepIcon({ step }: { step: StepView }) {
  if (step.status === "DONE") return <CheckCircle2 size={18} />;
  if (step.status === "IN_FLIGHT") return <Loader2 size={18} className="spin" />;
  return <Circle size={18} />;
}

export function Timeline({ run }: { run: RunView | null }) {
  if (!run) {
    return (
      <section className="panel timeline">
        <div className="panel-head">
          <span className="eyebrow">EXECUTION</span>
          <h2>执行时间线</h2>
        </div>
        <div className="empty-state">
          <div className="empty-orbit" />
          <p>还没有运行记录。</p>
          <span>选择订单，点“开始运行”；或用“故障演练”观察崩溃恢复。</span>
        </div>
      </section>
    );
  }

  return (
    <section className="panel timeline">
      <div className="panel-head">
        <span className="eyebrow">EXECUTION</span>
        <h2>执行时间线</h2>
        <span className={`run-state state-${run.state.toLowerCase()}`}>{run.state}</span>
      </div>

      <div className="run-strip">
        <div>
          <span>订单</span>
          <code>{run.orderId}</code>
        </div>
        <div>
          <span>模式</span>
          <code>{run.durability}</code>
        </div>
        <div>
          <span>事件</span>
          <code>{run.eventCount}</code>
        </div>
        <div>
          <span>最后序号</span>
          <code>#{run.lastSeq}</code>
        </div>
      </div>

      <div className="timeline-list">
        {run.steps.map((step, index) => {
          const dangerous = step.stepId === "s2-refund" && step.status === "IN_FLIGHT";
          return (
            <article key={step.stepId} className={`step-card ${step.status.toLowerCase()} ${dangerous ? "danger" : ""}`}>
              <div className="step-rail">
                <div className="step-dot">
                  <StepIcon step={step} />
                </div>
                {index < run.steps.length - 1 && <div className="step-line" />}
              </div>

              <div className="step-body">
                <div className="step-head">
                  <div>
                    <span className="step-index">STEP {String(index + 1).padStart(2, "0")}</span>
                    <h3>{step.title}</h3>
                  </div>
                  <div className="step-badges">
                    {step.replayed && (
                      <span className="pill replay">
                        <ShieldCheck size={12} />
                        幂等重放
                      </span>
                    )}
                    <span className={`pill ${step.status === "DONE" ? "ok" : step.status === "IN_FLIGHT" ? "warn" : ""}`}>
                      {step.status}
                    </span>
                  </div>
                </div>

                <p className="step-desc">{step.description}</p>

                <div className="step-meta">
                  <span>tool <code>{step.tool}</code></span>
                  {step.idempotencyKey && <span>key <code>{shortKey(step.idempotencyKey)}</code></span>}
                  <span>{step.startedAt ? `start ${clock(step.startedAt)}` : "未开始"}</span>
                  {step.finishedAt && <span>end {clock(step.finishedAt)}</span>}
                </div>

                {dangerous && (
                  <div className="danger-note">
                    <AlertTriangle size={16} />
                    <div>
                      <strong>危险窗口</strong>
                      <p>下游退款可能已经发生，但 RESULT 还没写进日志。恢复时必须复用同一个幂等键。</p>
                    </div>
                  </div>
                )}

                {step.resultJson && (
                  <details className="result" open={step.stepId === "s2-refund" && step.replayed}>
                    <summary>结果 JSON</summary>
                    <pre>{prettyJson(step.resultJson)}</pre>
                  </details>
                )}
              </div>
            </article>
          );
        })}
      </div>
    </section>
  );
}
