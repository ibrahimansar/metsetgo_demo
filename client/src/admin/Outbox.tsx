import { Fragment, useState } from "react";
import { Card, ErrorBanner, Loading, formatDateTime, useAsync } from "../components/ui";
import { notifyApi } from "../notify/api";

/** Every email the platform queued, across customers. There is no real mail server in the demo: this is where they land. */
export default function Outbox() {
  const mail = useAsync(() => notifyApi.outbox(), []);
  const [open, setOpen] = useState<string | null>(null);
  return (
    <>
      <div className="topbar">
        <div>
          <h1>Email outbox</h1>
          <div className="topbar-sub">Emails queued by notifications, then sent by the dispatcher (simulated: logged, not delivered).</div>
        </div>
        <button className="btn" onClick={mail.reload}>Refresh</button>
      </div>
      <div className="content">
        {mail.error && <ErrorBanner message={mail.error} />}
        <Card flush>
          {mail.loading && !mail.data ? <Loading /> : (mail.data ?? []).length === 0 ? <div className="empty">No email yet.</div> : (
            <table>
              <thead><tr><th>Queued</th><th>Customer</th><th>To</th><th>Subject</th><th>Status</th></tr></thead>
              <tbody>
                {mail.data!.map((m) => (
                  <Fragment key={m.id}>
                    <tr className="clickable" onClick={() => setOpen(open === m.id ? null : m.id)}>
                      <td className="muted">{formatDateTime(m.createdAt)}</td>
                      <td className="mono">{m.tenantId ?? "platform"}</td>
                      <td><div>{m.recipient}</div><div className="faint">{m.toAddress}</div></td>
                      <td>{m.subject}</td>
                      <td><span className={`pill ${m.status === "SENT" ? "ok" : m.status === "FAILED" ? "danger" : "info"}`}>{m.status.toLowerCase()}</span></td>
                    </tr>
                    {open === m.id && <tr className="detail-row"><td colSpan={5}><pre className="code-block">{m.body}</pre></td></tr>}
                  </Fragment>
                ))}
              </tbody>
            </table>
          )}
        </Card>
      </div>
    </>
  );
}
