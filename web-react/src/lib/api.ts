import type {
  Notification,
  Order,
  PlanResponse,
  Refund,
  RunView,
  StartRunRequest,
  StartRunResponse
} from "./types";

const BASE = import.meta.env.VITE_API_BASE ?? "";

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(`${BASE}${path}`, {
    ...init,
    headers: {
      "Content-Type": "application/json",
      ...(init?.headers ?? {})
    }
  });
  if (!response.ok) {
    let message = `${response.status} ${response.statusText}`;
    try {
      const body = await response.json();
      message = body.message ?? body.error ?? message;
    } catch {
      // keep the status line
    }
    throw new Error(message);
  }
  const text = await response.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

export const api = {
  plan: () => request<PlanResponse>("/api/plan"),
  order: (orderId: string) => request<Order>(`/api/orders/${orderId}`),
  start: (body: StartRunRequest) =>
    request<StartRunResponse>("/api/runs", {
      method: "POST",
      body: JSON.stringify(body)
    }),
  resume: (runId: string) =>
    request<void>(`/api/runs/${runId}/resume`, { method: "POST" }),
  run: (runId: string) => request<RunView>(`/api/runs/${runId}`),
  refunds: () => request<Refund[]>("/api/refunds"),
  notifications: () => request<Notification[]>("/api/notifications")
};
