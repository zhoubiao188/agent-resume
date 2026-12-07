export type RunState = "RUNNING" | "INTERRUPTED" | "COMPLETED" | "FAILED";

export type StepStatus = "PENDING" | "IN_FLIGHT" | "DONE";

export interface PlanStep {
  id: string;
  title: string;
  tool: string;
  description: string;
}

export interface PlanResponse {
  steps: PlanStep[];
  modes: string[];
  defaultDurability: string;
}

export interface Order {
  orderId: string;
  user: string;
  amountCents: number;
  status: string;
  item: string;
}

export interface StepView {
  stepId: string;
  title: string;
  tool: string;
  description: string;
  status: StepStatus;
  ok: boolean;
  replayed: boolean;
  resultJson: string | null;
  idempotencyKey: string | null;
  startedAt: string | null;
  finishedAt: string | null;
}

export interface RunView {
  runId: string;
  orderId: string;
  user: string;
  amountCents: number;
  reason: string;
  durability: string;
  state: RunState;
  lastEventType: string;
  steps: StepView[];
  lastSeq: number;
  leaseOwner: string | null;
  leaseHeld: boolean;
  eventCount: number;
  summary: string | null;
}

export interface RunEvent {
  seq: number;
  runId: string;
  type: string;
  stepId: string | null;
  message: string;
  data: Record<string, unknown>;
  at: string;
}

export interface Refund {
  refundId: string;
  orderId: string;
  amountCents: number;
  reason: string;
  idempotencyKey: string;
  replayed: boolean;
  createdAt: string;
}

export interface Notification {
  notificationId: string;
  user: string;
  message: string;
  idempotencyKey: string;
  replayed: boolean;
  createdAt: string;
}

export interface StartRunRequest {
  orderId: string;
  user: string;
  amountCents: number;
  reason: string;
  durability: string;
  crashStep: string;
  crashMode: string;
  hardCrash: boolean;
}

export interface StartRunResponse {
  runId: string;
}
