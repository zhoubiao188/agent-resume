import { useEffect, useRef } from "react";
import { Radio } from "lucide-react";
import type { RunEvent } from "../lib/types";
import { clock } from "../lib/format";

interface Props {
  events: RunEvent[];
  connected: boolean;
  lastSeq: number;
  duplicates: number;
  reconnects: number;
}

const LABELS: Record<string, string> = {
  "run.started": "开始",
  "run.resumed": "恢复",
  "tool.intent": "意图",
  "tool.result": "结果",
  "tool.failed": "失败",
  "run.interrupted": "中断",
  "run.failed": "失败",
  "run.completed": "完成"
};

export function EventLog({ events, connected, lastSeq, duplicates, reconnects }: Props) {
  const listRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const list = listRef.current;
    if (list) list.scrollTop = list.scrollHeight;
  }, [events.length]);

  return (
    <section className="panel events">
      <div className="panel-head compact">
        <div>
          <span className="eyebrow">SSE STREAM</span>
          <h2>事件流</h2>
        </div>
        <span className={`stream-badge ${connected ? "live" : ""}`}>
          <Radio size={12} />
          {connected ? "LIVE" : "OFFLINE"}
        </span>
      </div>

      <div className="stream-stats">
        <span>last #{lastSeq}</span>
        <span>去重 {duplicates}</span>
        <span>重连 {reconnects}</span>
      </div>

      <div className="event-list" ref={listRef}>
        {events.length === 0 && <p className="muted">等待事件…</p>}
        {events.map((event) => (
          <div key={event.seq} className={`event-row ${event.type.replace(".", "-")}`}>
            <span className="event-seq">{String(event.seq).padStart(3, "0")}</span>
            <div className="event-main">
              <div className="event-title">
                <span className="event-type">{LABELS[event.type] ?? event.type}</span>
                <code>{event.type}</code>
                <span className="event-time">{clock(event.at)}</span>
              </div>
              {event.message && <p>{event.message}</p>}
              <div className="event-tags">
                {event.stepId && <code>{event.stepId}</code>}
                {event.data?.replayed === true && <span className="pill replay">replayed</span>}
                {typeof event.data?.durability === "string" && (
                  <span className="pill">{event.data.durability as string}</span>
                )}
              </div>
            </div>
          </div>
        ))}
      </div>
    </section>
  );
}
