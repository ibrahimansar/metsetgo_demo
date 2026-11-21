import { useState } from "react";
import type { FormEvent } from "react";
import { Link, useNavigate } from "react-router-dom";
import { Card, Empty, ErrorBanner, Loading, useAsync } from "../components/ui";
import { adminApi } from "./api";
import { Field, timeAgo, useAction, useCatalog } from "./common";
import type { AuthType, PresetInfo } from "./types";

export default function Connections({ tenantId }: { tenantId: string }) {
  const { data, error, loading } = useAsync(() => adminApi.connections(tenantId), [tenantId]);
  const [adding, setAdding] = useState(false);

  return (
    <div className="content">
      {error && <ErrorBanner message={error} />}
      <div className="spread">
        <div>
          <h2>Connections</h2>
          <div className="faint">Each system this customer runs: where it is and how we authenticate. Secrets are encrypted and never shown again.</div>
        </div>
        {!adding && <button className="btn primary" onClick={() => setAdding(true)}>Add connection</button>}
      </div>

      {adding && <AddConnection tenantId={tenantId} onCancel={() => setAdding(false)} />}

      {loading ? (
        <Loading />
      ) : (data ?? []).length === 0 ? (
        !adding && <Card><Empty>No connections yet.</Empty></Card>
      ) : (
        <div className="grid cols-2">
          {(data ?? []).map((c) => (
            <Link key={c.id} to={c.id} className="card card-link">
              <div className="card-body">
                <div className="spread">
                  <div>
                    <h3>{c.name}</h3>
                    <div className="faint mono">{c.baseUrl}</div>
                  </div>
                  {!c.enabled ? (
                    <span className="pill">Disabled</span>
                  ) : c.lastTestOk === true ? (
                    <span className="pill ok">Tested OK</span>
                  ) : c.lastTestOk === false ? (
                    <span className="pill danger">Last test failed</span>
                  ) : (
                    <span className="pill">Not tested</span>
                  )}
                </div>
                <div className="row wrap" style={{ marginTop: 12 }}>
                  <span className="tag">{c.systemType.replace("_", " ")}</span>
                  <span className="tag">{c.authType.replace(/_/g, " ")}</span>
                  {c.csrfFetch && <span className="tag">CSRF</span>}
                  {c.authType.startsWith("OAUTH2") && (
                    <span className={`tag ${c.token.hasAccessToken ? "tag-in" : ""}`}>
                      {c.token.hasAccessToken ? `token ${timeAgo(c.token.expiresAt).replace("in ", "valid ")}` : "no token"}
                    </span>
                  )}
                  <span className="faint">{c.endpointCount} endpoint(s)</span>
                </div>
              </div>
            </Link>
          ))}
        </div>
      )}
    </div>
  );
}

function AddConnection({ tenantId, onCancel }: { tenantId: string; onCancel: () => void }) {
  const catalog = useCatalog();
  const navigate = useNavigate();
  const [preset, setPreset] = useState<PresetInfo | null>(null);
  const { busy, error, run } = useAction();
  const sim = catalog.simulator;
  const [form, setForm] = useState<Record<string, string>>({});
  const set = (k: string) => (e: { target: { value: string } }) => setForm({ ...form, [k]: e.target.value });

  function choose(p: PresetInfo) {
    setPreset(p);
    setForm({ name: "", baseUrl: "", authType: p.defaultAuthType });
  }

  /** Fills the form for the built-in simulator, so the whole flow can be tried with no real ERP. */
  function useSimulator() {
    if (!preset) return;
    if (preset.id === "sap-bapi") {
      setForm({ name: "SAP ECC (simulated)", baseUrl: `${sim.baseUrl}/sap`, authType: "OAUTH2_CLIENT_CREDENTIALS",
        tokenUrl: `${sim.baseUrl}/oauth/token`, clientId: sim.sapOAuthClientId, clientSecret: sim.sapOAuthClientSecret, scope: "API_BAPI" });
    } else if (preset.id === "sap-odata") {
      setForm({ name: "S/4HANA OData (simulated)", baseUrl: `${sim.baseUrl}/sap`, authType: "BASIC", username: sim.sapUser, password: sim.sapPassword });
    } else {
      setForm({ name: "REST API (simulated)", baseUrl: `${sim.baseUrl}/rest/v1`, authType: "API_KEY", apiKeyName: "X-API-Key", apiKeyValue: sim.restApiKey });
    }
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!preset) return;
    const created = await run("create", () => adminApi.fromPreset(tenantId, { presetId: preset.id, ...form }));
    if (created) navigate(created.id);
  }

  const auth = (form.authType ?? "NONE") as AuthType;

  return (
    <Card title="Add connection" subtitle="Start from a preset: it creates the connection and its usual endpoints with paths, paging and mappings, all editable."
      actions={<button className="btn sm" onClick={onCancel}>Cancel</button>}>
      <div className="preset-grid">
        {catalog.presets.map((p) => (
          <button key={p.id} type="button" className={`preset ${preset?.id === p.id ? "on" : ""}`} onClick={() => choose(p)}>
            <strong>{p.name}</strong>
            <span className="faint">{p.description}</span>
            {p.endpoints.length > 0 && <span className="faint">Creates: {p.endpoints.join(" · ")}</span>}
          </button>
        ))}
      </div>

      {preset && (
        <form onSubmit={submit} className="form-grid" style={{ marginTop: 18 }}>
          {sim.enabled && preset.id !== "blank" && (
            <div className="banner info span-2">
              <div className="spread" style={{ width: "100%" }}>
                <span>No real system to hand? The server includes a simulated one for this preset.</span>
                <button type="button" className="btn sm" onClick={useSimulator}>Fill with simulator</button>
              </div>
            </div>
          )}
          <Field label="Name"><input value={form.name ?? ""} onChange={set("name")} placeholder={preset.name} /></Field>
          <Field label="Base URL" hint={`e.g. ${preset.baseUrlHint}`}>
            <input value={form.baseUrl ?? ""} onChange={set("baseUrl")} required placeholder={preset.baseUrlHint} />
          </Field>
          <Field label="Authentication">
            <select value={auth} onChange={set("authType")}>
              {catalog.authTypes.map((a) => <option key={a.value} value={a.value}>{a.label}</option>)}
            </select>
          </Field>
          <div />
          {(auth === "BASIC" || auth === "OAUTH2_PASSWORD") && (
            <>
              <Field label="Username"><input value={form.username ?? ""} onChange={set("username")} /></Field>
              <Field label="Password"><input type="password" value={form.password ?? ""} onChange={set("password")} /></Field>
            </>
          )}
          {auth === "API_KEY" && (
            <>
              <Field label="Header name"><input value={form.apiKeyName ?? ""} onChange={set("apiKeyName")} placeholder="X-API-Key" /></Field>
              <Field label="API key"><input type="password" value={form.apiKeyValue ?? ""} onChange={set("apiKeyValue")} /></Field>
            </>
          )}
          {auth.startsWith("OAUTH2") && (
            <>
              <Field label="Token URL"><input value={form.tokenUrl ?? ""} onChange={set("tokenUrl")} /></Field>
              {auth === "OAUTH2_AUTHORIZATION_CODE" ? (
                <Field label="Authorize URL"><input value={form.authorizeUrl ?? ""} onChange={set("authorizeUrl")} /></Field>
              ) : <div />}
              <Field label="Client id"><input value={form.clientId ?? ""} onChange={set("clientId")} /></Field>
              <Field label="Client secret"><input type="password" value={form.clientSecret ?? ""} onChange={set("clientSecret")} /></Field>
              <Field label="Scope"><input value={form.scope ?? ""} onChange={set("scope")} /></Field>
            </>
          )}
          <div className="span-2">{error && <ErrorBanner message={error} />}</div>
          <div className="btn-row span-2">
            <button className="btn primary" type="submit" disabled={busy !== null}>Create connection</button>
            <span className="faint">You can set headers, CSRF handling, timeouts and every OAuth detail on the next screen.</span>
          </div>
        </form>
      )}
    </Card>
  );
}
