import type { RunEvent } from "./types";

const BASE = import.meta.env.VITE_API_BASE ?? "";

const EVENT_TYPES = [
  "run.started",
  "run.resumed",
  "tool.intent",
  "tool.result",
  "tool.failed",
  "run.interrupted",
  "run.failed",
  "run.completed"
];

const TERMINAL = new Set(["run.completed", "run.failed", "run.interrupted"]);

export interface StreamCallbacks {
  onEvent: (event: RunEvent) => void;
  onOpen: () => void;
  onError: () => void;
  onTerminal: () => void;
}

export interface StreamHandle {
  close: () => void;
}

/**
 * Native EventSource keeps its own Last-Event-ID on automatic reconnect.
 * Manual reconnects pass the last sequence in the query string, which the
 * server accepts as a fallback.
 */
export function openStream(runId: string, after: number, callbacks: StreamCallbacks): StreamHandle {
  const source = new EventSource(
    `${BASE}/api/runs/${runId}/events?after=${encodeURIComponent(String(after))}`
  );
  let closed = false;

  const close = () => {
    if (closed) return;
    closed = true;
    source.close();
  };

  source.onopen = () => callbacks.onOpen();
  source.onerror = () => {
    if (!closed) callbacks.onError();
  };

  for (const type of EVENT_TYPES) {
    source.addEventListener(type, (raw) => {
      const event = JSON.parse((raw as MessageEvent).data) as RunEvent;
      callbacks.onEvent(event);
      if (TERMINAL.has(event.type)) {
        callbacks.onTerminal();
        close();
      }
    });
  }

  return { close };
}
