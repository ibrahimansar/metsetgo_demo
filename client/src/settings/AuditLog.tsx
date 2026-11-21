import { Fragment, useState } from "react";
import { currentToken } from "../session";
import { Card, ErrorBanner, Loading, formatDateTime, useAsync } from "../components/ui";
import type { AuditApi, AuditFilters } from "./api";

const CATEGORY_TONE: Record<string, string> = {
  Access: "info", Users: "accent", Customer: "", Integration: "warn", Settings: "ok", Security: "danger",
};

/** The append-only record of administrative changes: who, what, when, from where, and exactly what changed. */
export default function AuditLog({ api, showTenant, tenants }: { api: AuditApi; showTenant?: boolean; tenants?: { id: string; name: string }[] }) {
  const catalog = useAsync(() => api.catalog(), []);
  const [filters, setFilters] = useState<AuditFilters>({});
  const [applied, setApplied] = useState<AuditFilters>({});
  const entries = useAsync(() => api.list(applied), [JSON.stringify(applied)]);
  const [open, setOpen] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  async function download() {
    try {
      const response = await fetch(`/api${api.exportPath(applied)}`, { headers: { Authorization: `Bearer ${currentToken()}` } });
      if (!response.ok) throw new Error(`Export failed (${response.status})`);
      const blob = await response.blob();
      const name = /filename="([^"]+)"/.exec(response.headers.get("Content-Disposition") ?? "")?.[1] ?? "audit.csv";
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = name;
      a.click();
      URL.revokeObjectURL(url);
    } catch (e) {
      setError((e as Error).message);
    }
  }

  const set = (k: keyof AuditFilters, v: string) => setFilters({ ...filters, [k]: v || undefined });

  return (
    <div className="stack-lg">
      {(entries.error || error) && <ErrorBanner message={(entries.error || error)!} />}
      <Card>
        <form className="audit-filters" onSubmit={(e) => { e.preventDefault(); setApplied(filters); }}>
          {showTenant && tenants && (
            <select value={filters.tenantId ?? ""} onChange={(e) => set("tenantId", e.target.value)}>
              <option value="">All customers</option>
              {tenants.map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}
            </select>
          )}
          <select value={filters.category ?? ""} onChange={(e) => set("category", e.target.value)}>
            <option value="">All categories</option>
            {(catalog.data?.categories ?? []).map((c) => <option key={c} value={c}>{c}</option>)}
          </select>
          <input placeholder="Actor (username)" value={filters.actor ?? ""} onChange={(e) => set("actor", e.target.value)} />
          <input placeholder="Search text…" value={filters.q ?? ""} onChange={(e) => set("q", e.target.value)} />
          <input type="date" value={filters.from ?? ""} onChange={(e) => set("from", e.target.value)} title="From" />
          <input type="date" value={filters.to ?? ""} onChange={(e) => set("to", e.target.value)} title="To" />
          <button className="btn primary" type="submit">Apply</button>
          <button className="btn" type="button" onClick={() => { setFilters({}); setApplied({}); }}>Reset</button>
          <button className="btn" type="button" onClick={download} title="Up to 2000 entries with the current filters">Export CSV</button>
        </form>
      </Card>
      <Card flush title={`${entries.data?.length ?? 0} entr${entries.data?.length === 1 ? "y" : "ies"}`}
        subtitle="Append-only. Secrets are recorded as changed, never their value.">
        {entries.loading && !entries.data ? <Loading /> : (entries.data ?? []).length === 0 ? <div className="empty">Nothing recorded for these filters.</div> : (
          <table>
            <thead>
              <tr><th>When</th>{showTenant && <th>Customer</th>}<th>Who</th><th>What</th><th>On</th><th className="num">Changes</th></tr>
            </thead>
            <tbody>
              {entries.data!.map((e) => (
                <Fragment key={e.id}>
                  <tr className="clickable" onClick={() => setOpen(open === e.id ? null : e.id)}>
                    <td className="muted nowrap">{formatDateTime(e.occurredAt)}</td>
                    {showTenant && <td className="mono">{e.tenantId ?? "platform"}</td>}
                    <td>
                      <div>{e.actor}</div>
                      <div className="faint">{e.actorType === "ADMIN" ? "MedsetGo admin" : e.actorType === "SYSTEM" ? "system" : e.actorType.toLowerCase()}</div>
                    </td>
                    <td>
                      <span className={`pill ${CATEGORY_TONE[e.category] ?? ""}`}>{e.category}</span>{" "}
                      <span>{e.summary}</span>
                    </td>
                    <td className="muted">{e.targetLabel ?? "—"}</td>
                    <td className="num">{e.changes.length || "—"}</td>
                  </tr>
                  {open === e.id && (
                    <tr className="detail-row">
                      <td colSpan={showTenant ? 6 : 5}>
                        <div className="stack">
                          <div className="faint">
                            {e.actionLabel} · {e.targetType ?? ""} <span className="mono">{e.targetId ?? ""}</span>
                            {e.ipAddress && <> · from {e.ipAddress}</>} · {new Date(e.occurredAt).toISOString()}
                          </div>
                          {e.changes.length > 0 && (
                            <table className="compact diff">
                              <thead><tr><th>Field</th><th>Before</th><th>After</th></tr></thead>
                              <tbody>
                                {e.changes.map((c, i) => (
                                  <tr key={i}>
                                    <td className="mono">{c.field}</td>
                                    <td className="diff-old">{c.from ?? <span className="faint">∅</span>}</td>
                                    <td className="diff-new">{c.to ?? <span className="faint">∅</span>}</td>
                                  </tr>
                                ))}
                              </tbody>
                            </table>
                          )}
                        </div>
                      </td>
                    </tr>
                  )}
                </Fragment>
              ))}
            </tbody>
          </table>
        )}
      </Card>
    </div>
  );
}
