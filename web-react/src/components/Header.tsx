import { Activity, Github } from "lucide-react";

export function Header({ connected }: { connected: boolean }) {
  return (
    <header className="topbar">
      <div className="brand">
        <div className="brand-mark">
          <Activity size={20} />
        </div>
        <div>
          <h1>Agent Resume</h1>
          <p>可恢复 Agent 运行时 · 步进日志 / fencing lease / 幂等工具 / SSE 续传</p>
        </div>
      </div>
      <div className="topbar-right">
        <span className={`status-dot ${connected ? "live" : ""}`} />
        <span className="status-text">{connected ? "SSE 已连接" : "SSE 未连接"}</span>
        <a className="ghost-link" href="https://github.com/zhoubiao188/agent-resume" target="_blank" rel="noreferrer">
          <Github size={16} />
          GitHub
        </a>
      </div>
    </header>
  );
}
