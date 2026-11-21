import { useState } from "react";
import { Card, ErrorBanner, Loading, useAsync } from "../components/ui";
import { adminApi } from "./api";
import { timeAgo, useCatalog } from "./common";
import type { EntityName } from "./types";

/** What is actually mirrored for this customer, after mapping — exactly what the app reads. */
export default function MirrorBrowser({ tenantId }: { tenantId: string }) {
  const catalog = useCatalog();
  const inbound = catalog.entities.filter((e) => e.direction === "INBOUND");
  const [entity, setEntity] = useState<EntityName>("MATERIAL");
  const [q, setQ] = useState("");
  const [query, setQuery] = useState("");
  const page = useAsync(() => adminApi.mirror(tenantId, entity, query), [tenantId, entity, query]);
  const info = catalog.entities.find((e) => e.name === entity)!;

  return (
    <div className="content">
      <div className="spread">
        <div>
          <h2>Mirrored data</h2>
          <div className="faint">Canonical records as the app sees them. Only what came through a configured endpoint is here; demo fixtures are not.</div>
        </div>
      </div>
      <div className="row wrap">
        <div className="filter-row">
          {inbound.map((e) => (
            <button key={e.name} className={`chip ${entity === e.name ? "on" : ""}`} onClick={() => setEntity(e.name)}>{e.label}</button>
          ))}
        </div>
        <form className="row" style={{ marginLeft: "auto" }} onSubmit={(e) => { e.preventDefault(); setQuery(q); }}>
          <input placeholder="Search…" value={q} onChange={(e) => setQ(e.target.value)} style={{ width: 220 }} />
          <button className="btn" type="submit">Search</button>
        </form>
      </div>
      {page.error && <ErrorBanner message={page.error} />}
      <Card
        title={`${info.label} · ${page.data?.total ?? 0} record(s)`}
        subtitle={page.data?.syncedAt ? `Last synced ${timeAgo(page.data.syncedAt)}` : "Never synced"}
        flush
      >
        {page.loading && !page.data ? (
          <Loading />
        ) : (page.data?.records.length ?? 0) === 0 ? (
          <div className="empty">Nothing mirrored.</div>
        ) : (
          <div className="table-scroll">
            <table>
              <thead>
                <tr>{info.fields.map((f) => <th key={f.name}>{f.name}</th>)}</tr>
              </thead>
              <tbody>
                {page.data!.records.map((r, i) => (
                  <tr key={i}>
                    {info.fields.map((f) => (
                      <td key={f.name} className={info.keyFields.includes(f.name) ? "mono" : ""}>{format(r[f.name])}</td>
                    ))}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>
    </div>
  );
}

function format(v: unknown) {
  if (v === null || v === undefined) return <span className="faint">—</span>;
  if (typeof v === "boolean") return v ? "yes" : "no";
  return String(v);
}
