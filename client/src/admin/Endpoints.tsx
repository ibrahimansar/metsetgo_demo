import { useState } from "react";
import type { FormEvent } from "react";
import { useNavigate, useSearchParams } from "react-router-dom";
import { Card, ErrorBanner, Loading, useAsync } from "../components/ui";
import { adminApi } from "./api";
import { DirectionTag, Field, RunStatus, timeAgo, useAction, useCatalog } from "./common";
import type { EntityName } from "./types";

export default function Endpoints({ tenantId }: { tenantId: string }) {
  const catalog = useCatalog();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const endpoints = useAsync(() => adminApi.endpoints(tenantId), [tenantId]);
  const connections = useAsync(() => adminApi.connections(tenantId), [tenantId]);
  const connectionFilter = params.get("connection");
  const adding = params.get("new");

  const list = (endpoints.data ?? []).filter((e) => !connectionFilter || e.connectionId === connectionFilter);

  return (
    <div className="content">
      {endpoints.error && <ErrorBanner message={endpoints.error} />}
      <div className="spread">
        <div>
          <h2>Data flows &amp; mapping</h2>
          <div className="faint">
            One endpoint per API call. Inbound endpoints are pulled into the mirror; outbound ones are posted to when a case is dispatched or invoiced.
          </div>
        </div>
        {!adding && (
          <button className="btn primary" onClick={() => setParams({ new: "MATERIAL" })} disabled={(connections.data ?? []).length === 0}
            title={(connections.data ?? []).length === 0 ? "Add a connection first" : ""}>
            Add endpoint
          </button>
        )}
      </div>

      {connectionFilter && (
        <div className="row">
          <span className="faint">Showing one connection only.</span>
          <button className="btn sm" onClick={() => setParams({})}>Show all</button>
        </div>
      )}

      {adding && connections.data && (
        <AddEndpoint
          tenantId={tenantId}
          entity={adding as EntityName}
          connections={connections.data.map((c) => ({ id: c.id, name: c.name }))}
          onCancel={() => setParams({})}
          onCreated={(id) => navigate(id)}
        />
      )}

      {endpoints.loading && !endpoints.data ? (
        <Loading />
      ) : (
        catalog.entities.map((entity) => {
          const rows = list.filter((e) => e.entity === entity.name);
          return (
            <Card
              key={entity.name}
              title={<span className="row">{entity.label} <DirectionTag direction={entity.direction} /></span>}
              subtitle={entity.description}
              actions={<button className="btn sm" onClick={() => setParams({ new: entity.name })} disabled={(connections.data ?? []).length === 0}>Add</button>}
              flush
            >
              {rows.length === 0 ? (
                <div className="empty compact-empty">No endpoint provides this yet.</div>
              ) : (
                <table>
                  <thead>
                    <tr>
                      <th>Endpoint</th>
                      <th>Call</th>
                      <th className="num">Mapped</th>
                      <th>Schedule</th>
                      <th>Last run</th>
                    </tr>
                  </thead>
                  <tbody>
                    {rows.map((e) => {
                      const required = entity.fields.filter((f) => f.required).map((f) => f.name);
                      const mappedRequired = required.filter((r) => e.mappings.some((m) => m.targetField === r)).length;
                      return (
                        <tr key={e.id} className="clickable" onClick={() => navigate(e.id)}>
                          <td>
                            <div style={{ fontWeight: 500 }}>{e.name}</div>
                            <div className="faint">{e.connectionName}{!e.enabled && " · disabled"}</div>
                          </td>
                          <td className="mono">
                            <span className="method">{e.method}</span> {e.path}
                            {e.fanOutEntity && <div className="faint">once per {e.fanOutEntity.toLowerCase().replace(/_/g, " ")}</div>}
                          </td>
                          <td className="num">
                            <span className={mappedRequired < required.length ? "warn-text" : ""}>{e.mappings.length}/{entity.fields.length}</span>
                          </td>
                          <td className="muted">{e.direction === "OUTBOUND" ? "on post" : e.scheduleMinutes > 0 ? `every ${e.scheduleMinutes} min` : "manual"}</td>
                          <td>
                            <span className="row"><RunStatus status={e.lastSyncStatus} /> <span className="faint">{timeAgo(e.lastSyncAt)}</span></span>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              )}
            </Card>
          );
        })
      )}
    </div>
  );
}

function AddEndpoint({
  tenantId,
  entity,
  connections,
  onCancel,
  onCreated,
}: {
  tenantId: string;
  entity: EntityName;
  connections: { id: string; name: string }[];
  onCancel: () => void;
  onCreated: (id: string) => void;
}) {
  const catalog = useCatalog();
  const [form, setForm] = useState({ entity, connectionId: connections[0]?.id ?? "", name: "", method: "", path: "" });
  const { busy, error, run } = useAction();
  const info = catalog.entities.find((e) => e.name === form.entity)!;

  async function submit(ev: FormEvent) {
    ev.preventDefault();
    const created = await run("create", () =>
      adminApi.createEndpoint(tenantId, {
        ...form,
        name: form.name || info.label,
        method: form.method || (info.direction === "OUTBOUND" ? "POST" : "GET"),
        fanOutEntity: null,
      }),
    );
    if (created) onCreated(created.id);
  }

  return (
    <Card title="Add endpoint" actions={<button className="btn sm" onClick={onCancel}>Cancel</button>}>
      <form className="form-grid" onSubmit={submit}>
        <Field label="Provides">
          <select value={form.entity} onChange={(e) => setForm({ ...form, entity: e.target.value as EntityName })}>
            {catalog.entities.map((e) => <option key={e.name} value={e.name}>{e.label} ({e.direction === "INBOUND" ? "pull" : "push"})</option>)}
          </select>
        </Field>
        <Field label="Connection">
          <select value={form.connectionId} onChange={(e) => setForm({ ...form, connectionId: e.target.value })}>
            {connections.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
          </select>
        </Field>
        <Field label="Name"><input value={form.name} placeholder={info.label} onChange={(e) => setForm({ ...form, name: e.target.value })} /></Field>
        <Field label="Method">
          <select value={form.method || (info.direction === "OUTBOUND" ? "POST" : "GET")} onChange={(e) => setForm({ ...form, method: e.target.value })}>
            {["GET", "POST", "PUT", "PATCH"].map((m) => <option key={m}>{m}</option>)}
          </select>
        </Field>
        <Field label="Path" wide hint="Relative to the connection's base URL.">
          <input value={form.path} required placeholder={info.direction === "OUTBOUND" ? "/goods-movements" : "/materials"} onChange={(e) => setForm({ ...form, path: e.target.value })} />
        </Field>
        <div className="span-2">{error && <ErrorBanner message={error} />}</div>
        <div className="btn-row span-2">
          <button className="btn primary" type="submit" disabled={busy !== null}>Create and configure</button>
        </div>
      </form>
    </Card>
  );
}
