import { useCallback, useEffect, useRef, useState } from "react";
import { Header } from "./components/Header";
import { KpiRow } from "./components/KpiRow";
import { RunControls } from "./components/RunControls";
import { Timeline } from "./components/Timeline";
import { EventLog } from "./components/EventLog";
import { Ledger } from "./components/Ledger";
import { api } from "./lib/api";
import { openStream, type StreamHandle } from "./lib/sse";
import type {
  Notification,
  Order,
  PlanResponse,
  Refund,
  RunEvent,
  RunView
} from "./lib/types";

export default function App() {
  const [plan, setPlan] = useState<PlanResponse | null>(null);
  const [orderId, setOrderId] = useState("ORDER-1001");
  const [order, setOrder] = useState<Order | null>(null);
  const [durability, setDurability] = useState("DURABLE");
  const [runId, setRunId] = useState<string | null>(null);
  const [run, setRun] = useState<RunView | null>(null);
  const [events, setEvents] = useState<RunEvent[]>([]);
  const [refunds, setRefunds] = useState<Refund[]>([]);
  const [notifications, setNotifications] = useState<Notification[]>([]);
  const [connected, setConnected] = useState(false);
  const [lastSeq, setLastSeq] = useState(0);
  const [duplicates, setDuplicates] = useState(0);
  const [reconnects, setReconnects] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const streamRef = useRef<StreamHandle | null>(null);
  const lastSeqRef = useRef(0);

  const refresh = useCallback(async (id: string) => {
    try {
      const [nextRun, nextRefunds, nextNotifications] = await Promise.all([
        api.run(id),
        api.refunds(),
        api.notifications()
      ]);
      setRun(nextRun);
      setRefunds(nextRefunds);
      setNotifications(nextNotifications);
    } catch {
      // The polling loop keeps the last known state during a restart.
    }
  }, []);

  const handleEvent = useCallback((event: RunEvent) => {
    if (event.seq <= lastSeqRef.current) {
      setDuplicates((value) => value + 1);
      return;
    }
    lastSeqRef.current = event.seq;
    setLastSeq(event.seq);
    setEvents((current) => [...current.slice(-199), event]);
  }, []);

  const connect = useCallback(
    (id: string, after: number) => {
      streamRef.current?.close();
      streamRef.current = openStream(id, after, {
        onEvent: handleEvent,
        onOpen: () => setConnected(true),
        onError: () => setConnected(false),
        onTerminal: () => {
          setConnected(false);
          void refresh(id);
        }
      });
    },
    [handleEvent, refresh]
  );

  useEffect(() => {
    api.plan().then(setPlan).catch((cause: unknown) => setError(messageOf(cause)));
  }, []);

  useEffect(() => {
    api.order(orderId).then(setOrder).catch((cause: unknown) => setError(messageOf(cause)));
  }, [orderId]);

  useEffect(() => {
    if (!runId) return;
    const timer = window.setInterval(() => {
      void refresh(runId);
    }, 1200);
    return () => window.clearInterval(timer);
  }, [runId, refresh]);

  useEffect(() => () => streamRef.current?.close(), []);

  const start = async (crash: boolean) => {
    if (!order) return;
    setBusy(true);
    setError(null);
    streamRef.current?.close();
    try {
      const response = await api.start({
        orderId: order.orderId,
        user: order.user,
        amountCents: order.amountCents,
        reason: "用户申请退款",
        durability,
        crashStep: crash ? "s2-refund" : "",
        crashMode: "AFTER_TOOL",
        hardCrash: false
      });
      lastSeqRef.current = 0;
      setLastSeq(0);
      setDuplicates(0);
      setReconnects(0);
      setEvents([]);
      setRun(null);
      setRunId(response.runId);
      connect(response.runId, 0);
      void refresh(response.runId);
    } catch (cause) {
      setError(messageOf(cause));
    } finally {
      setBusy(false);
    }
  };

  const resume = async () => {
    if (!runId) return;
    setBusy(true);
    setError(null);
    try {
      await api.resume(runId);
      connect(runId, lastSeqRef.current);
      void refresh(runId);
    } catch (cause) {
      setError(messageOf(cause));
    } finally {
      setBusy(false);
    }
  };

  const disconnect = () => {
    streamRef.current?.close();
    streamRef.current = null;
    setConnected(false);
  };

  const reconnect = () => {
    if (!runId) return;
    setReconnects((value) => value + 1);
    connect(runId, lastSeqRef.current);
  };

  return (
    <div className="app">
      <Header connected={connected} />

      <main>
        <KpiRow run={run} lastSeq={lastSeq} refunds={refunds} notifications={notifications} />

        {error && (
          <div className="error-banner">
            <strong>请求失败</strong>
            <span>{error}</span>
            <button onClick={() => setError(null)}>关闭</button>
          </div>
        )}

        <div className="layout">
          <RunControls
            plan={plan}
            orderId={orderId}
            order={order}
            durability={durability}
            busy={busy}
            run={run}
            connected={connected}
            onOrderChange={(value) => {
              setOrderId(value);
              setError(null);
            }}
            onDurabilityChange={setDurability}
            onStart={() => void start(false)}
            onCrash={() => void start(true)}
            onResume={() => void resume()}
            onDisconnect={disconnect}
            onReconnect={reconnect}
          />

          <Timeline run={run} />

          <div className="right-column">
            <EventLog
              events={events}
              connected={connected}
              lastSeq={lastSeq}
              duplicates={duplicates}
              reconnects={reconnects}
            />
            <Ledger refunds={refunds} notifications={notifications} />
          </div>
        </div>

        <footer>
          <span>Spring Boot 3.5 · Spring Cloud Gateway · React 19</span>
          <span>步进日志 · fencing lease · 幂等工具 · SSE Last-Event-ID</span>
        </footer>
      </main>
    </div>
  );
}

function messageOf(cause: unknown): string {
  return cause instanceof Error ? cause.message : String(cause);
}
