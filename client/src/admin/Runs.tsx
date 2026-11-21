import { Fragment, useState } from "react";
import { Card, ErrorBanner, Loading, formatDateTime, useAsync } from "../components/ui";
import { adminApi } from "./api";
import { CodeBlock, DirectionTag, RunStatus } from "./common";
import type { Run } from "./types";

export default function Runs({ tenantId }: { tenantId: string }) {
  const runs = useAsync(() => adminApi.runs(tenantId, undefined, 200), [tenantId]);
  return (
    <div className="content">
      {runs.error && <ErrorBanner message={runs.error} />}
      <div className="spread">
        <div>
          <h2>Sync history</h2>
          <div className="faint">Every pull and every post, with what was sent, what came back and which records were rejected.</div>
        </div>
        <button className="btn" onClick={runs.reload}>Refresh</button>
      </div>
      <Card flush>{runs.loading && !runs.data ? <Loading /> : <RunsTable runs={runs.data ?? []} showEndpoint />}</Card>
    </div>
  );
}

export function RunsTable({ runs, showEndpoint }: { runs: Run[]; showEndpoint?: boolean }) {
  const [open, setOpen] = useState<string | null>(null);
  if (runs.length === 0) return <div className="empty">Nothing has run yet.</div>;
  return (
    <table>
      <thead>
        <tr>
          <th>When</th>
          {showEndpoint && <th>Endpoint</th>}
          <th>Trigger</th>
          <th>Status</th>
          <th className="num">Calls</th>
          <th className="num">Fetched</th>
          <th className="num">Saved</th>
          <th className="num">Removed</th>
          <th className="num">Rejected</th>
          <th className="num">Time</th>
        </tr>
      </thead>
      <tbody>
        {runs.map((r) => (
          <Fragment key={r.id}>
            <tr className="clickable" onClick={() => setOpen(open === r.id ? null : r.id)}>
              <td className="muted">{formatDateTime(r.startedAt)}</td>
              {showEndpoint && (
                <td>
                  <div className="row">{r.endpointName} <DirectionTag direction={r.direction} /></div>
                </td>
              )}
              <td><span className="tag">{r.trigger.toLowerCase()}</span></td>
              <td><RunStatus status={r.status} /></td>
              <td className="num">{r.requests}</td>
              <td className="num">{r.direction === "INBOUND" ? r.fetched : "—"}</td>
              <td className="num">{r.upserted}</td>
              <td className="num">{r.direction === "INBOUND" ? r.removed : "—"}</td>
              <td className={`num ${r.failed > 0 ? "warn-text" : ""}`}>{r.failed}</td>
              <td className="num muted">{r.durationMs} ms</td>
            </tr>
            {open === r.id && (
              <tr className="detail-row">
                <td colSpan={showEndpoint ? 10 : 9}>
                  <div className="stack-lg">
                    <div>{r.message}</div>
                    {r.errorsJson && (
                      <div>
                        <div className="form-section">Rejected records</div>
                        <ul className="error-list">
                          {(JSON.parse(r.errorsJson) as { index: number; externalId: string; errors: string[] }[]).map((e) => (
                            <li key={e.index}>
                              <span className="mono">#{e.index} {e.externalId || "(no key)"}</span> — {e.errors.join("; ")}
                            </li>
                          ))}
                        </ul>
                      </div>
                    )}
                    <div className="grid cols-2">
                      {r.requestSnippet && <div><div className="form-section">Request</div><CodeBlock>{r.requestSnippet}</CodeBlock></div>}
                      {r.responseSnippet && <div><div className="form-section">Response (first page)</div><CodeBlock>{r.responseSnippet}</CodeBlock></div>}
                    </div>
                  </div>
                </td>
              </tr>
            )}
          </Fragment>
        ))}
      </tbody>
    </table>
  );
}
