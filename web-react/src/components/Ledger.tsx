import { ReceiptText, ShieldCheck } from "lucide-react";
import type { Notification, Refund } from "../lib/types";
import { clock, money, shortKey } from "../lib/format";

export function Ledger({ refunds, notifications }: { refunds: Refund[]; notifications: Notification[] }) {
  return (
    <section className="panel ledger">
      <div className="panel-head compact">
        <div>
          <span className="eyebrow">DOWNSTREAM LEDGER</span>
          <h2>下游账本</h2>
        </div>
        <span className="ledger-count">
          <ReceiptText size={14} />
          {refunds.length}
        </span>
      </div>

      {refunds.length === 0 ? (
        <p className="muted">还没有退款记录。跑一次正常流程或故障演练。</p>
      ) : (
        <div className="ledger-list">
          {refunds.map((refund) => (
            <div key={refund.refundId} className="ledger-row">
              <div className="ledger-top">
                <code>{refund.refundId}</code>
                <strong>{money(refund.amountCents)}</strong>
              </div>
              <div className="ledger-meta">
                <span>{refund.orderId}</span>
                <span>{clock(refund.createdAt)}</span>
                {refund.replayed && (
                  <span className="pill replay">
                    <ShieldCheck size={11} />
                    重放
                  </span>
                )}
              </div>
              <code className="ledger-key">{shortKey(refund.idempotencyKey)}</code>
            </div>
          ))}
        </div>
      )}

      <div className="notification-line">
        <span>通知记录</span>
        <strong>{notifications.length}</strong>
      </div>
    </section>
  );
}
