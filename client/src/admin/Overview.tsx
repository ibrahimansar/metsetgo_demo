import { Link } from "react-router-dom";
import { Card, ErrorBanner, Loading, humanise, useAsync } from "../components/ui";
import { adminApi } from "./api";
import { DirectionTag, RunStatus, timeAgo, useAction } from "./common";
import type { Run } from "./types";
import { useState } from "react";

/**
 * Everything MedsetGo needs from this customer, capability by capability:
 * which entities feed it, whether an endpoint provides them, how much is
 * mirrored, and which connector is live. Switching to the API is refused
 * until the data is actually there.
 */
export default function Overview({ tenantId, onChanged }: { tenantId: string; onChanged: () => void }) {
  const overview = useAsync(() => adminApi.overview(tenantId), [tenantId]);
  const connections = useAsync(() => adminApi.connections(tenantId), [tenantId]);
  const { busy, error, run } = useAction();
  const [lastSync, setLastSync] = useState<Run[] | null>(null);

  async function bind(capability: string, connectorId: string) {
    await run(capability, () => adminApi.bind(tenantId, capability, connectorId));
    overview.reload();
    onChanged();
  }

  async function syncAll() {
    const runs = await run("sync", () => adminApi.syncAll(tenantId));
    if (runs) setLastSync(runs);
    overview.reload();
    onChanged();
  }

  const live = (overview.data ?? []).filter((c) => c.activeConnector === "api").length;
  const noConnections = connections.data && connections.data.length === 0;

  return (
    <div className="content">
      {overview.error && <ErrorBanner message={overview.error} />}
      {error && <ErrorBanner message={error} />}

      {noConnections && (
        <div className="banner info">
          <div>
            <strong>Not integrated yet — this customer runs on demo fixtures.</strong>
            <ol className="steps">
              <li>
                <Link to="../connections">Add a connection</Link> to their system: base URL and authentication (OAuth 2.0, API key, basic…). Start from
                a preset for SAP BAPI, SAP OData or a generic REST API.
              </li>
              <li>
                For each data flow, <Link to="../endpoints">fetch the schema</Link> from their API, map their fields to ours and preview the result.
              </li>
              <li>Sync, then switch each capability below from demo data to the configured API.</li>
            </ol>
          </div>
        </div>
      )}

      <div className="spread">
        <div>
          <h2>What MedsetGo needs from this customer</h2>
          <div className="faint">
            {live} of 5 capabilities live on the configured API. Inbound data is pulled and mirrored; outbound commands are posted when the workflow runs.
          </div>
        </div>
        <button className="btn primary" onClick={syncAll} disabled={busy !== null}>
          {busy === "sync" ? "Syncing…" : "Sync all inbound now"}
        </button>
      </div>

      {lastSync && (
        <Card title="Sync results" actions={<button className="btn sm" onClick={() => setLastSync(null)}>Dismiss</button>} flush>
          {lastSync.length === 0 ? (
            <div className="empty">No enabled inbound endpoints to sync.</div>
          ) : (
            <table>
              <tbody>
                {lastSync.map((r) => (
                  <tr key={r.id}>
                    <td>{r.endpointName}</td>
                    <td><RunStatus status={r.status} /></td>
                    <td className="muted">{r.message}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </Card>
      )}

      {overview.loading && !overview.data ? (
        <Loading />
      ) : (
        <div className="grid cols-2">
          {(overview.data ?? []).map((cap) => (
            <Card
              key={cap.capability}
              title={humanise(cap.capability)}
              subtitle={cap.description}
              actions={
                <div className="segmented" role="group" aria-label={`Connector for ${cap.capability}`}>
                  <button
                    className={cap.activeConnector === "mock" ? "on" : ""}
                    disabled={busy !== null}
                    onClick={() => bind(cap.capability, "mock")}
                  >
                    Demo data
                  </button>
                  <button
                    className={cap.activeConnector === "api" ? "on live" : ""}
                    disabled={busy !== null}
                    title={cap.apiReady ? "Serve this from the configured API" : cap.apiIssues.join("\n")}
                    onClick={() => bind(cap.capability, "api")}
                  >
                    Configured API
                  </button>
                </div>
              }
              flush
            >
              <table className="compact">
                <thead>
                  <tr>
                    <th>Data</th>
                    <th className="num">Endpoints</th>
                    <th className="num">Mirrored</th>
                    <th>Last sync</th>
                  </tr>
                </thead>
                <tbody>
                  {cap.entities.map((e) => (
                    <tr key={e.entity}>
                      <td>
                        <div className="row">
                          {e.label} <DirectionTag direction={e.direction} />
                          {!e.required && <span className="tag">optional</span>}
                        </div>
                      </td>
                      <td className="num">
                        {e.enabledEndpoints === 0 ? (
                          <Link to={`../endpoints?new=${e.entity}`} className="link">add</Link>
                        ) : (
                          `${e.enabledEndpoints}${e.endpoints > e.enabledEndpoints ? ` / ${e.endpoints}` : ""}`
                        )}
                      </td>
                      <td className="num">{e.direction === "INBOUND" ? e.mirroredRecords : <span className="faint">on post</span>}</td>
                      <td>
                        {e.lastSyncAt ? (
                          <span className="row">
                            <RunStatus status={e.lastSyncStatus} /> <span className="faint">{timeAgo(e.lastSyncAt)}</span>
                          </span>
                        ) : (
                          <span className="faint">—</span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              {!cap.apiReady && (
                <div className="card-foot warn-text">
                  Before switching to the API: {cap.apiIssues.join("; ")}.
                </div>
              )}
            </Card>
          ))}
        </div>
      )}
    </div>
  );
}
