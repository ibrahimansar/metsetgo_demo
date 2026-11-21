import { useState } from "react";
import type { FormEvent } from "react";
import { useNavigate } from "react-router-dom";
import { Card, ErrorBanner, Loading, formatDate, useAsync } from "../components/ui";
import { adminApi } from "./api";
import { Field, RunStatus, timeAgo, useAction } from "./common";

export default function Customers({ onChanged }: { onChanged: () => void }) {
  const { data, error, loading, reload } = useAsync(() => adminApi.tenants(), []);
  const navigate = useNavigate();
  const [creating, setCreating] = useState(false);

  return (
    <>
      <div className="topbar">
        <div>
          <h1>Customers</h1>
          <div className="topbar-sub">Each customer is configured independently: its own systems, credentials, mappings and users.</div>
        </div>
        <button className="btn primary" onClick={() => setCreating(true)}>New customer</button>
      </div>
      <div className="content">
        {error && <ErrorBanner message={error} />}
        {creating && (
          <NewCustomer
            onCancel={() => setCreating(false)}
            onCreated={(id) => {
              setCreating(false);
              reload();
              onChanged();
              navigate(`/admin/customers/${id}`);
            }}
          />
        )}
        <Card flush>
          {loading ? (
            <Loading />
          ) : (
            <table>
              <thead>
                <tr>
                  <th>Customer</th>
                  <th>Status</th>
                  <th className="num">Users</th>
                  <th className="num">Connections</th>
                  <th className="num">Endpoints</th>
                  <th>Live on API</th>
                  <th>Last integration run</th>
                  <th>Since</th>
                </tr>
              </thead>
              <tbody>
                {(data ?? []).map((t) => (
                  <tr key={t.id} className="clickable" onClick={() => navigate(`/admin/customers/${t.id}`)}>
                    <td>
                      <div style={{ fontWeight: 500 }}>{t.name}</div>
                      <div className="faint">
                        <span className="mono">{t.id}</span> · {t.industry ?? "—"}
                      </div>
                    </td>
                    <td>{t.active ? <span className="pill ok">Active</span> : <span className="pill danger">Disabled</span>}</td>
                    <td className="num">{t.users}</td>
                    <td className="num">{t.connections}</td>
                    <td className="num">{t.endpoints}</td>
                    <td>
                      <div className="meter" title={`${t.capabilitiesOnApi} of 5 capabilities served by the configured API`}>
                        {[0, 1, 2, 3, 4].map((i) => (
                          <span key={i} className={i < t.capabilitiesOnApi ? "on" : ""} />
                        ))}
                      </div>
                    </td>
                    <td>
                      {t.lastRunAt ? (
                        <span className="row">
                          <RunStatus status={t.lastRunStatus} /> <span className="faint">{timeAgo(t.lastRunAt)}</span>
                        </span>
                      ) : (
                        <span className="faint">not integrated</span>
                      )}
                    </td>
                    <td className="muted">{formatDate(t.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </Card>
      </div>
    </>
  );
}

function NewCustomer({ onCancel, onCreated }: { onCancel: () => void; onCreated: (id: string) => void }) {
  const [form, setForm] = useState({ id: "", name: "", industry: "", contactEmail: "", username: "", displayName: "", password: "" });
  const { busy, error, run } = useAction();
  const set = (k: keyof typeof form) => (e: { target: { value: string } }) => setForm({ ...form, [k]: e.target.value });

  async function submit(e: FormEvent) {
    e.preventDefault();
    const created = await run("create", () => adminApi.createTenant(form));
    if (created) onCreated(created.id);
  }

  return (
    <Card title="New customer" subtitle="Starts on demo fixtures until you connect and switch over its systems.">
      <form onSubmit={submit} className="form-grid">
        <Field label="Customer id" hint="Lowercase, used in URLs and as the data partition key. Cannot change later.">
          <input value={form.id} onChange={set("id")} placeholder="e.g. northwind" required />
        </Field>
        <Field label="Name">
          <input value={form.name} onChange={set("name")} placeholder="Northwind Medical Ltd" required />
        </Field>
        <Field label="Industry / notes">
          <input value={form.industry} onChange={set("industry")} placeholder="Trauma implants · UK (Oracle Fusion)" />
        </Field>
        <Field label="Contact email">
          <input type="email" value={form.contactEmail} onChange={set("contactEmail")} />
        </Field>
        <div className="form-section span-2">First user</div>
        <Field label="Username">
          <input value={form.username} onChange={set("username")} placeholder="northwind.user" />
        </Field>
        <Field label="Display name">
          <input value={form.displayName} onChange={set("displayName")} />
        </Field>
        <Field label="Password" hint="At least 6 characters.">
          <input type="text" value={form.password} onChange={set("password")} />
        </Field>
        <div className="span-2">{error && <ErrorBanner message={error} />}</div>
        <div className="btn-row span-2">
          <button className="btn primary" type="submit" disabled={busy !== null}>Create customer</button>
          <button className="btn" type="button" onClick={onCancel}>Cancel</button>
        </div>
      </form>
    </Card>
  );
}
