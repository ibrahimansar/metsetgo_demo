import { useEffect, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { Card, ErrorBanner, Loading, formatDateTime, useAsync } from "../components/ui";
import { adminApi } from "./api";
import { DirectionTag, Field, JsonInput, RunStatus, timeAgo, useAction, useCatalog } from "./common";
import type { AuthType, Connection, ConnectionRequest, TestResult } from "./types";

const EDITABLE: (keyof Connection)[] = [
  "name", "systemType", "description", "baseUrl", "enabled", "timeoutMs", "defaultHeadersJson", "defaultQueryJson",
  "csrfFetch", "csrfFetchPath", "authType", "username", "apiKeyName", "apiKeyLocation", "tokenUrl", "authorizeUrl",
  "clientId", "scope", "audience", "clientAuthMethod", "extraTokenParamsJson", "redirectUri",
];

type Secrets = { password?: string; apiKeyValue?: string; bearerToken?: string; clientSecret?: string };

export default function ConnectionEditor({ tenantId }: { tenantId: string }) {
  const { connectionId = "" } = useParams();
  const conn = useAsync(() => adminApi.connection(tenantId, connectionId), [tenantId, connectionId]);
  const endpoints = useAsync(() => adminApi.endpoints(tenantId), [tenantId, connectionId]);

  if (conn.error) return <div className="content"><ErrorBanner message={conn.error} /></div>;
  if (!conn.data) return <Loading />;
  return (
    <Editor
      key={conn.data.updatedAt}
      tenantId={tenantId}
      initial={conn.data}
      onSaved={conn.reload}
      endpoints={(endpoints.data ?? []).filter((e) => e.connectionId === connectionId)}
    />
  );
}

function Editor({
  tenantId,
  initial,
  onSaved,
  endpoints,
}: {
  tenantId: string;
  initial: Connection;
  onSaved: () => void;
  endpoints: { id: string; name: string; entity: string; direction: "INBOUND" | "OUTBOUND"; lastSyncStatus: string | null; enabled: boolean }[];
}) {
  const catalog = useCatalog();
  const navigate = useNavigate();
  const [c, setC] = useState<Connection>(initial);
  const [secrets, setSecrets] = useState<Secrets>({});
  const [test, setTest] = useState<TestResult | null>(null);
  const [testPath, setTestPath] = useState("");
  const [saved, setSaved] = useState(false);
  const { busy, error, run } = useAction();

  const set = <K extends keyof Connection>(k: K, v: Connection[K]) => {
    setC({ ...c, [k]: v });
    setSaved(false);
  };
  const auth = c.authType;
  // Only what the form edits: tests and token refreshes change the rest underneath us.
  const dirty = EDITABLE.some((k) => (c[k] ?? null) !== (initial[k] ?? null)) || Object.values(secrets).some((v) => v !== undefined);

  // The consent popup reports back through postMessage; refresh the token state when it does.
  useEffect(() => {
    function onMessage(e: MessageEvent) {
      if (e.data?.type === "medsetgo-oauth") onSaved();
    }
    window.addEventListener("message", onMessage);
    return () => window.removeEventListener("message", onMessage);
  }, [onSaved]);

  async function save() {
    const body: ConnectionRequest = {
      name: c.name, systemType: c.systemType, description: c.description ?? "", baseUrl: c.baseUrl, enabled: c.enabled,
      timeoutMs: c.timeoutMs, defaultHeadersJson: c.defaultHeadersJson ?? "", defaultQueryJson: c.defaultQueryJson ?? "",
      csrfFetch: c.csrfFetch, csrfFetchPath: c.csrfFetchPath ?? "", authType: c.authType, username: c.username ?? "",
      apiKeyName: c.apiKeyName ?? "", apiKeyLocation: c.apiKeyLocation ?? "HEADER", tokenUrl: c.tokenUrl ?? "",
      authorizeUrl: c.authorizeUrl ?? "", clientId: c.clientId ?? "", scope: c.scope ?? "", audience: c.audience ?? "",
      clientAuthMethod: c.clientAuthMethod ?? "BODY", extraTokenParamsJson: c.extraTokenParamsJson ?? "",
      redirectUri: c.redirectUri ?? "", ...secrets,
    };
    const result = await run("save", () => adminApi.updateConnection(tenantId, c.id, body));
    if (result) {
      setSecrets({});
      setSaved(true);
      onSaved();
    }
  }

  async function runTest() {
    const result = await run("test", () => adminApi.testConnection(tenantId, c.id, testPath));
    if (result) {
      setTest(result);
      onSaved();
    }
  }

  async function authorize() {
    const result = await run("authorize", () => adminApi.authorizeUrl(tenantId, c.id));
    if (result) window.open(result.url, "medsetgo-oauth", "width=520,height=640");
  }

  async function remove() {
    if (!window.confirm(`Delete "${c.name}"? Its ${endpoints.length} endpoint(s) and everything they mirrored are removed too.`)) return;
    const ok = await run("delete", () => adminApi.deleteConnection(tenantId, c.id));
    if (ok !== undefined) navigate("..", { relative: "path" });
  }

  const secretInput = (key: keyof Secrets, isSet: boolean, label: string) => (
    <Field label={label} hint={isSet && secrets[key] === undefined ? "Stored (encrypted). Type to replace." : undefined}>
      <div className="row">
        <input
          type="password"
          value={secrets[key] ?? ""}
          placeholder={isSet ? "••••••••" : ""}
          onChange={(e) => setSecrets({ ...secrets, [key]: e.target.value })}
          autoComplete="new-password"
        />
        {isSet && (
          <button type="button" className="btn sm" title="Remove the stored value" onClick={() => setSecrets({ ...secrets, [key]: "" })}>
            Clear
          </button>
        )}
      </div>
    </Field>
  );

  return (
    <div className="content">
      <div className="spread">
        <div>
          <div className="crumbs"><Link to="..">Connections</Link> /</div>
          <h2>{initial.name}</h2>
        </div>
        <div className="btn-row">
          {saved && <span className="pill ok">Saved</span>}
          <button className="btn danger" onClick={remove} disabled={busy !== null}>Delete</button>
          <button className="btn primary" onClick={save} disabled={busy !== null || !dirty}>{busy === "save" ? "Saving…" : "Save changes"}</button>
        </div>
      </div>
      {error && <ErrorBanner message={error} />}

      <div className="two-col">
        <div className="stack-lg">
          <Card title="System">
            <div className="form-grid">
              <Field label="Name"><input value={c.name} onChange={(e) => set("name", e.target.value)} /></Field>
              <Field label="System type">
                <select value={c.systemType} onChange={(e) => set("systemType", e.target.value)}>
                  {catalog.systemTypes.map((s) => <option key={s.value} value={s.value}>{s.label}</option>)}
                </select>
              </Field>
              <Field label="Base URL" wide hint="Endpoint paths are relative to this.">
                <input value={c.baseUrl} onChange={(e) => set("baseUrl", e.target.value)} />
              </Field>
              <Field label="Timeout (ms)"><input type="number" value={c.timeoutMs} onChange={(e) => set("timeoutMs", Number(e.target.value))} /></Field>
              <Field label="Status">
                <label className="check"><input type="checkbox" checked={c.enabled} onChange={(e) => set("enabled", e.target.checked)} /> Enabled</label>
              </Field>
              <Field label="Default headers" hint='Sent on every call, e.g. {"sap-client":"100"}' wide>
                <JsonInput value={c.defaultHeadersJson ?? ""} onChange={(v) => set("defaultHeadersJson", v)} placeholder='{"sap-client": "100"}' />
              </Field>
              <Field label="Default query parameters" hint='e.g. {"$format":"json"}' wide>
                <JsonInput value={c.defaultQueryJson ?? ""} onChange={(v) => set("defaultQueryJson", v)} placeholder='{"$format": "json"}' />
              </Field>
              <Field label="CSRF token handshake" hint="SAP Gateway: fetch x-csrf-token (and its session cookie) before POST/PUT." wide>
                <div className="row">
                  <label className="check"><input type="checkbox" checked={c.csrfFetch} onChange={(e) => set("csrfFetch", e.target.checked)} /> Fetch before writes</label>
                  {c.csrfFetch && (
                    <input value={c.csrfFetchPath ?? ""} placeholder="Fetch path, e.g. /sap/opu/odata/sap/API_X/" onChange={(e) => set("csrfFetchPath", e.target.value)} />
                  )}
                </div>
              </Field>
            </div>
          </Card>

          <Card title="Authentication">
            <div className="form-grid">
              <Field label="Method" wide>
                <select value={auth} onChange={(e) => set("authType", e.target.value as AuthType)}>
                  {catalog.authTypes.map((a) => <option key={a.value} value={a.value}>{a.label}</option>)}
                </select>
              </Field>

              {(auth === "BASIC" || auth === "OAUTH2_PASSWORD") && (
                <>
                  <Field label={auth === "BASIC" ? "Username" : "Resource owner username"}>
                    <input value={c.username ?? ""} onChange={(e) => set("username", e.target.value)} />
                  </Field>
                  {secretInput("password", initial.secrets.password, "Password")}
                </>
              )}

              {auth === "API_KEY" && (
                <>
                  <Field label="Key name"><input value={c.apiKeyName ?? ""} placeholder="X-API-Key" onChange={(e) => set("apiKeyName", e.target.value)} /></Field>
                  <Field label="Sent as">
                    <select value={c.apiKeyLocation ?? "HEADER"} onChange={(e) => set("apiKeyLocation", e.target.value)}>
                      <option value="HEADER">Header</option>
                      <option value="QUERY">Query parameter</option>
                    </select>
                  </Field>
                  {secretInput("apiKeyValue", initial.secrets.apiKey, "API key")}
                </>
              )}

              {auth === "BEARER_TOKEN" && secretInput("bearerToken", initial.secrets.bearerToken, "Bearer token")}

              {auth.startsWith("OAUTH2") && (
                <>
                  <div className="form-section span-2">OAuth 2.0</div>
                  <Field label="Token URL" wide><input value={c.tokenUrl ?? ""} onChange={(e) => set("tokenUrl", e.target.value)} placeholder="https://idp.example.com/oauth/token" /></Field>
                  {auth === "OAUTH2_AUTHORIZATION_CODE" && (
                    <Field label="Authorize URL" wide><input value={c.authorizeUrl ?? ""} onChange={(e) => set("authorizeUrl", e.target.value)} placeholder="https://idp.example.com/oauth/authorize" /></Field>
                  )}
                  <Field label="Client id"><input value={c.clientId ?? ""} onChange={(e) => set("clientId", e.target.value)} /></Field>
                  {secretInput("clientSecret", initial.secrets.clientSecret, "Client secret")}
                  <Field label="Scope"><input value={c.scope ?? ""} onChange={(e) => set("scope", e.target.value)} placeholder="space separated" /></Field>
                  <Field label="Audience / resource"><input value={c.audience ?? ""} onChange={(e) => set("audience", e.target.value)} /></Field>
                  <Field label="Client authentication">
                    <select value={c.clientAuthMethod ?? "BODY"} onChange={(e) => set("clientAuthMethod", e.target.value)}>
                      <option value="BODY">client_id / client_secret in the form body</option>
                      <option value="BASIC">HTTP Basic header (client_secret_basic)</option>
                    </select>
                  </Field>
                  <div />
                  <Field label="Extra token parameters" hint='Anything else the IdP wants, e.g. {"resource":"api://erp"}' wide>
                    <JsonInput value={c.extraTokenParamsJson ?? ""} onChange={(v) => set("extraTokenParamsJson", v)} />
                  </Field>
                  {auth === "OAUTH2_AUTHORIZATION_CODE" && (
                    <Field label="Redirect URI" wide hint={<>Register this with the provider. Leave empty to use <span className="mono">{window.location.origin}/api/oauth/callback</span></>}>
                      <input value={c.redirectUri ?? ""} onChange={(e) => set("redirectUri", e.target.value)} placeholder={`${window.location.origin}/api/oauth/callback`} />
                    </Field>
                  )}
                </>
              )}
            </div>
          </Card>
        </div>

        <div className="stack-lg">
          <Card title="Test connection" subtitle="Obtains a token if needed, then calls the system.">
            <div className="stack">
              <div className="row">
                <input value={testPath} onChange={(e) => setTestPath(e.target.value)} placeholder={c.csrfFetchPath || "path (optional, defaults to base URL)"} />
                <button className="btn primary" onClick={runTest} disabled={busy !== null || dirty} title={dirty ? "Save first" : ""}>
                  {busy === "test" ? "Testing…" : "Test"}
                </button>
              </div>
              {dirty && <div className="faint">Save your changes to test them.</div>}
              {test ? (
                <ul className="checklist">
                  {test.steps.map((s, i) => (
                    <li key={i} className={s.ok ? "ok" : "bad"}>
                      <strong>{s.name}</strong>
                      <span>{s.detail}</span>
                      {s.durationMs != null && <span className="faint">{s.durationMs} ms</span>}
                    </li>
                  ))}
                </ul>
              ) : (
                initial.lastTestAt && (
                  <div className="faint">
                    Last test {timeAgo(initial.lastTestAt)}: {initial.lastTestOk ? "passed" : "failed"} — {initial.lastTestMessage}
                  </div>
                )
              )}
            </div>
          </Card>

          {auth.startsWith("OAUTH2") && (
            <Card title="Token">
              <div className="stack">
                <div className="meta-grid">
                  <div className="meta-item"><div>Access token</div><div>{initial.token.hasAccessToken ? <span className="pill ok">Held</span> : <span className="pill">None</span>}</div></div>
                  <div className="meta-item"><div>Refresh token</div><div>{initial.token.hasRefreshToken ? <span className="pill ok">Held</span> : <span className="pill">None</span>}</div></div>
                  <div className="meta-item"><div>Expires</div><div>{initial.token.expiresAt ? timeAgo(initial.token.expiresAt) : "—"}</div></div>
                  <div className="meta-item"><div>Obtained</div><div>{initial.token.obtainedAt ? formatDateTime(initial.token.obtainedAt) : "—"}</div></div>
                </div>
                <div className="btn-row">
                  {auth === "OAUTH2_AUTHORIZATION_CODE" && (
                    <button className="btn primary" onClick={authorize} disabled={busy !== null || dirty}>
                      {initial.token.hasRefreshToken ? "Re-authorize" : "Authorize…"}
                    </button>
                  )}
                  <button className="btn" onClick={async () => { await run("clear", () => adminApi.clearToken(tenantId, c.id)); onSaved(); }} disabled={busy !== null}>
                    Forget tokens
                  </button>
                </div>
                <div className="faint">
                  {auth === "OAUTH2_AUTHORIZATION_CODE"
                    ? "Opens the provider's consent page in a popup; the token comes back to MedsetGo, never to the browser."
                    : "Tokens are requested on demand, cached until expiry and renewed automatically."}
                </div>
              </div>
            </Card>
          )}

          <Card title="Endpoints on this connection" flush
            actions={<Link className="btn sm" to={`../../endpoints?connection=${c.id}`} relative="path">Manage</Link>}>
            {endpoints.length === 0 ? (
              <div className="empty">None yet.</div>
            ) : (
              <table className="compact">
                <tbody>
                  {endpoints.map((e) => (
                    <tr key={e.id} className="clickable" onClick={() => navigate(`../../endpoints/${e.id}`, { relative: "path" })}>
                      <td><div className="row">{e.name} <DirectionTag direction={e.direction} /></div></td>
                      <td>{e.direction === "INBOUND" ? <RunStatus status={e.lastSyncStatus} /> : <span className="faint">on post</span>}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </Card>
        </div>
      </div>
    </div>
  );
}
