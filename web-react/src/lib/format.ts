export function money(cents: number): string {
  return `¥${(cents / 100).toFixed(2)}`;
}

export function clock(iso: string | null | undefined): string {
  if (!iso) return "—";
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return "—";
  return date.toLocaleTimeString("zh-CN", { hour12: false });
}

export function shortKey(key: string | null | undefined): string {
  if (!key) return "—";
  return key.length > 18 ? `${key.slice(0, 10)}…${key.slice(-6)}` : key;
}

export function prettyJson(raw: string | null | undefined): string {
  if (!raw) return "";
  try {
    return JSON.stringify(JSON.parse(raw), null, 2);
  } catch {
    return raw;
  }
}

export function stateLabel(state: string | undefined): string {
  switch (state) {
    case "COMPLETED":
      return "已完成";
    case "INTERRUPTED":
      return "已中断";
    case "FAILED":
      return "失败";
    case "RUNNING":
      return "运行中";
    default:
      return "未开始";
  }
}
