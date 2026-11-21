import { useMemo, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { Card, ErrorBanner, Loading, useAsync } from "../components/ui";
import { adminApi } from "./api";
import { CodeBlock, DirectionTag, Field, JsonInput, RunStatus, Tabs, emptyToNull, timeAgo, useAction, useCatalog } from "./common";
import { RunsTable } from "./Runs";
import type {
  Discovery,
  Endpoint,
  EndpointRequest,
  EntityInfo,
  FieldMapping,
  OutboundResult,
  Preview,
  Run,
  SourceField,
  TransformType,
} from "./types";

type Tab = "request" | "schema" | "mapping" | "run";

export default function EndpointEditor({ tenantId }: { tenantId: string }) {
  const { endpointId = "" } = useParams();
  const endpoint = useAsync(() => adminApi.endpoint(tenantId, endpointId), [tenantId, endpointId]);
  const connections = useAsync(() => adminApi.connections(tenantId), [tenantId]);

  if (endpoint.error) return <div className="content"><ErrorBanner message={endpoint.error} /></div>;
  if (!endpoint.data || !connections.data) return <Loading />;
  return (
    <Editor
      tenantId={tenantId}
      endpoint={endpoint.data}
      reload={endpoint.reload}
      connections={connections.data.map((c) => ({ id: c.id, name: c.name, baseUrl: c.baseUrl }))}
    />
  );
}

function Editor({
  tenantId,
  endpoint,
  reload,
  connections,
}: {
  tenantId: string;
  endpoint: Endpoint;
  reload: () => void;
  connections: { id: string; name: string; baseUrl: string }[];
}) {
  const catalog = useCatalog();
  const navigate = useNavigate();
  const entity = catalog.entities.find((x) => x.name === endpoint.entity)!;
  const outbound = endpoint.direction === "OUTBOUND";
  const [tab, setTab] = useState<Tab>(endpoint.mappings.length === 0 && !outbound ? "schema" : "mapping");
  const [discovery, setDiscovery] = useState<Discovery | null>(null);
  const [mappings, setMappings] = useState<FieldMapping[]>(() => normalise(entity, endpoint.mappings));
  const [mappingsDirty, setMappingsDirty] = useState(false);
  const sourceFields: SourceField[] = discovery?.fields ?? endpoint.sourceFields;

  async function remove() {
    if (!window.confirm(`Delete "${endpoint.name}" and every record it mirrored?`)) return;
    await adminApi.deleteEndpoint(tenantId, endpoint.id);
    navigate("..", { relative: "path" });
  }

  const required = entity.fields.filter((f) => f.required);
  const mappedRequired = required.filter((f) => mappings.some((m) => m.targetField === f.name && isMapped(m))).length;

  return (
    <div className="content">
      <div className="spread">
        <div>
          <div className="crumbs"><Link to="..">Data flows</Link> /</div>
          <h2 className="row">
            {endpoint.name} <DirectionTag direction={endpoint.direction} />
            {!endpoint.enabled && <span className="pill">disabled</span>}
          </h2>
          <div className="faint">
            Provides <strong>{entity.label}</strong> · <span className="mono">{endpoint.method} {endpoint.path}</span> on {endpoint.connectionName}
          </div>
        </div>
        <div className="btn-row">
          {!outbound && (
            <span className="row"><RunStatus status={endpoint.lastSyncStatus} /> <span className="faint">{timeAgo(endpoint.lastSyncAt)}</span></span>
          )}
          <button className="btn danger" onClick={remove}>Delete</button>
        </div>
      </div>

      <Tabs<Tab>
        active={tab}
        onChange={setTab}
        tabs={[
          { id: "request", label: "1 · Request" },
          { id: "schema", label: <>2 · Schema {sourceFields.length > 0 && <span className="tab-count">{sourceFields.length}</span>}</> },
          { id: "mapping", label: <>3 · Mapping <span className={`tab-count ${mappedRequired < required.length ? "warn" : "ok"}`}>{mappedRequired}/{required.length} required</span></> },
          { id: "run", label: outbound ? "4 · Test" : "4 · Sync" },
        ]}
      />

      {tab === "request" && <RequestTab key={endpoint.updatedAt} tenantId={tenantId} endpoint={endpoint} entity={entity} connections={connections} onSaved={reload} />}
      {tab === "schema" && (
        <SchemaTab
          tenantId={tenantId}
          endpoint={endpoint}
          discovery={discovery}
          onDiscovered={(d) => {
            setDiscovery(d);
            reload();
          }}
          onUseSuggestions={(s) => {
            setMappings(normalise(entity, s));
            setMappingsDirty(true);
            setTab("mapping");
          }}
        />
      )}
      {tab === "mapping" && (
        <MappingTab
          tenantId={tenantId}
          endpoint={endpoint}
          entity={entity}
          sourceFields={sourceFields}
          context={discovery?.context ?? null}
          mappings={mappings}
          dirty={mappingsDirty}
          onChange={(m) => {
            setMappings(m);
            setMappingsDirty(true);
          }}
          onSaved={() => {
            setMappingsDirty(false);
            reload();
          }}
        />
      )}
      {tab === "run" && (outbound
        ? <OutboundTab tenantId={tenantId} endpoint={endpoint} onResponse={reload} />
        : <SyncTab tenantId={tenantId} endpoint={endpoint} onRun={reload} />)}
    </div>
  );
}

const isMapped = (m: FieldMapping) => !!m.sourcePath || m.transform === "CONSTANT" || m.transform === "TEMPLATE";

/** One row per target field, in the canonical order, keeping any existing mapping. */
function normalise(entity: EntityInfo, mappings: FieldMapping[]): FieldMapping[] {
  return entity.fields.map(
    (f) =>
      mappings.find((m) => m.targetField === f.name) ?? {
        targetField: f.name,
        sourcePath: null,
        transform: "NONE",
        transformArg: null,
        defaultValue: null,
      },
  );
}

// ======================================================================= request

function RequestTab({
  tenantId,
  endpoint,
  entity,
  connections,
  onSaved,
}: {
  tenantId: string;
  endpoint: Endpoint;
  entity: EntityInfo;
  connections: { id: string; name: string; baseUrl: string }[];
  onSaved: () => void;
}) {
  const catalog = useCatalog();
  const [e, setE] = useState<Endpoint>(endpoint);
  const { busy, error, run } = useAction();
  const [saved, setSaved] = useState(false);
  const set = <K extends keyof Endpoint>(k: K, v: Endpoint[K]) => {
    setE({ ...e, [k]: v });
    setSaved(false);
  };
  const outbound = e.direction === "OUTBOUND";
  const dirty = JSON.stringify(e) !== JSON.stringify(endpoint);
  const base = connections.find((c) => c.id === e.connectionId)?.baseUrl ?? "";

  async function save() {
    const body: EndpointRequest = {
      connectionId: e.connectionId, name: e.name, method: e.method, path: e.path,
      queryParamsJson: e.queryParamsJson ?? "", headersJson: e.headersJson ?? "", requestBodyTemplate: e.requestBodyTemplate ?? "",
      recordsPath: e.recordsPath ?? "", paginationType: e.paginationType, pageParam: e.pageParam ?? "",
      pageSizeParam: e.pageSizeParam ?? "", pageSize: e.pageSize, pageStart: e.pageStart, nextLinkPath: e.nextLinkPath ?? "",
      maxPages: e.maxPages, fanOutEntity: e.fanOutEntity, filterPath: e.filterPath ?? "", filterValue: e.filterValue ?? "",
      syncMode: e.syncMode, scheduleMinutes: e.scheduleMinutes, enabled: e.enabled,
      responseErrorPath: e.responseErrorPath ?? "", responseErrorField: e.responseErrorField ?? "",
      responseErrorValues: e.responseErrorValues ?? "", responseErrorMessageField: e.responseErrorMessageField ?? "",
    };
    const ok = await run("save", () => adminApi.updateEndpoint(tenantId, e.id, body));
    if (ok) {
      setSaved(true);
      onSaved();
    }
  }

  const fanOutOptions = catalog.entities.filter((x) => x.direction === "INBOUND" && x.name !== e.entity);
  const fanOutFields = e.fanOutEntity ? catalog.entities.find((x) => x.name === e.fanOutEntity)!.fields.map((f) => f.name) : [];

  return (
    <div className="stack-lg">
      {error && <ErrorBanner message={error} />}
      <div className="two-col">
        <Card title="Request">
          <div className="form-grid">
            <Field label="Name"><input value={e.name} onChange={(x) => set("name", x.target.value)} /></Field>
            <Field label="Connection">
              <select value={e.connectionId} onChange={(x) => set("connectionId", x.target.value)}>
                {connections.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
              </select>
            </Field>
            <Field label="Method">
              <select value={e.method} onChange={(x) => set("method", x.target.value)}>
                {["GET", "POST", "PUT", "PATCH"].map((m) => <option key={m}>{m}</option>)}
              </select>
            </Field>
            <Field label="Status">
              <label className="check"><input type="checkbox" checked={e.enabled} onChange={(x) => set("enabled", x.target.checked)} /> Enabled</label>
            </Field>
            <Field label="Path" wide hint={<span className="mono">{base}{e.path}</span>}>
              <input value={e.path} onChange={(x) => set("path", x.target.value)} />
            </Field>
            <Field label="Query parameters" wide hint={outbound ? "Values may use {{placeholders}} from the request." : "Values may use {{placeholders}} from the fan-out parent and {{$page.offset}}."}>
              <JsonInput value={e.queryParamsJson ?? ""} onChange={(v) => set("queryParamsJson", v)} placeholder='{"$expand": "to_Description"}' />
            </Field>
            <Field label="Headers" wide>
              <JsonInput value={e.headersJson ?? ""} onChange={(v) => set("headersJson", v)} placeholder='{"Accept-Language": "en"}' />
            </Field>
            {!outbound && (
              <Field label="Call once per" wide hint="Fan-out: e.g. read a BOM for each kit template. Use {{id}} in the path or query and map $context.id.">
                <select value={e.fanOutEntity ?? ""} onChange={(x) => set("fanOutEntity", (x.target.value || null) as Endpoint["fanOutEntity"])}>
                  <option value="">— a single call (plus paging) —</option>
                  {fanOutOptions.map((x) => <option key={x.name} value={x.name}>{x.label} record</option>)}
                </select>
                {e.fanOutEntity && <div className="faint">Available: {fanOutFields.map((f) => <span key={f} className="mono">{`{{${f}}} `}</span>)}</div>}
              </Field>
            )}
          </div>
        </Card>

        <Card title={outbound ? "Request body" : "Response"}>
          {outbound ? (
            <div className="stack">
              <JsonInput value={e.requestBodyTemplate ?? ""} onChange={(v) => set("requestBodyTemplate", v)} rows={18} objectOnly={false} />
              <div className="faint">
                Placeholders from our request: <span className="mono">{entity.requestFields.map((f) => `{{${f.replace("[]", "")}}}`).join(" ")}</span>.
                Arrays: <span className="mono">{`{"$each": "lines", "$template": {...}}`}</span>, parent values via <span className="mono">{"{{$root.x}}"}</span>.
                Filters: <span className="mono">pad:18 strip0 map:A=B,C=D default:x upper lower number int fixed:2</span>; dates <span className="mono">{"{{$now.sap}}"}</span>.
              </div>
            </div>
          ) : (
            <div className="form-grid">
              <Field label="Records path" wide hint="Where the array of records is, e.g. d.results, MATNRLIST, data. Fetch schema finds it for you.">
                <input value={e.recordsPath ?? ""} onChange={(x) => set("recordsPath", x.target.value)} placeholder="(response root)" />
              </Field>
              <Field label="Pagination" wide>
                <select value={e.paginationType} onChange={(x) => set("paginationType", x.target.value as Endpoint["paginationType"])}>
                  {catalog.paginationTypes.map((p) => <option key={p.value} value={p.value}>{p.label}</option>)}
                </select>
              </Field>
              {(e.paginationType === "OFFSET" || e.paginationType === "PAGE") && (
                <>
                  <Field label={e.paginationType === "OFFSET" ? "Offset parameter" : "Page parameter"}>
                    <input value={e.pageParam ?? ""} placeholder={e.paginationType === "OFFSET" ? "$skip" : "page"} onChange={(x) => set("pageParam", x.target.value)} />
                  </Field>
                  <Field label="Size parameter">
                    <input value={e.pageSizeParam ?? ""} placeholder="$top" onChange={(x) => set("pageSizeParam", x.target.value)} />
                  </Field>
                  <Field label="Page size"><input type="number" value={e.pageSize} onChange={(x) => set("pageSize", Number(x.target.value))} /></Field>
                  <Field label="First offset / page"><input type="number" value={e.pageStart} onChange={(x) => set("pageStart", Number(x.target.value))} /></Field>
                </>
              )}
              {e.paginationType === "NEXT_LINK" && (
                <Field label="Next link path" wide hint="Relative links are resolved against the request URL.">
                  <input value={e.nextLinkPath ?? ""} placeholder="d.__next  or  @odata.nextLink  or  links.next" onChange={(x) => set("nextLinkPath", x.target.value)} />
                </Field>
              )}
              {e.paginationType !== "NONE" && (
                <Field label="Max pages"><input type="number" value={e.maxPages} onChange={(x) => set("maxPages", Number(x.target.value))} /></Field>
              )}
              <div className="form-section span-2">Keep only records where</div>
              <Field label="Path"><input value={e.filterPath ?? ""} placeholder="e.g. KTOKD" onChange={(x) => set("filterPath", x.target.value)} /></Field>
              <Field label="Equals one of"><input value={e.filterValue ?? ""} placeholder="ZHOS,ZSUR" onChange={(x) => set("filterValue", x.target.value)} /></Field>
            </div>
          )}
        </Card>
      </div>

      <div className="two-col">
        <Card title="Error detection" subtitle="For systems that report failure inside an HTTP 200, like a BAPI RETURN table.">
          <div className="form-grid">
            <Field label="Error path"><input value={e.responseErrorPath ?? ""} placeholder="RETURN" onChange={(x) => set("responseErrorPath", x.target.value)} /></Field>
            <Field label="Flag field"><input value={e.responseErrorField ?? ""} placeholder="TYPE" onChange={(x) => set("responseErrorField", x.target.value)} /></Field>
            <Field label="Failing values"><input value={e.responseErrorValues ?? ""} placeholder="E,A" onChange={(x) => set("responseErrorValues", x.target.value)} /></Field>
            <Field label="Message field"><input value={e.responseErrorMessageField ?? ""} placeholder="MESSAGE" onChange={(x) => set("responseErrorMessageField", x.target.value)} /></Field>
          </div>
        </Card>
        {!outbound && (
          <Card title="Sync">
            <div className="form-grid">
              <Field label="Mode" wide>
                <select value={e.syncMode} onChange={(x) => set("syncMode", x.target.value as Endpoint["syncMode"])}>
                  {catalog.syncModes.map((m) => <option key={m.value} value={m.value}>{m.label}</option>)}
                </select>
              </Field>
              <Field label="Every (minutes)" hint="0 = manual only. Runs per customer on the server.">
                <input type="number" min={0} value={e.scheduleMinutes} onChange={(x) => set("scheduleMinutes", Number(x.target.value))} />
              </Field>
            </div>
          </Card>
        )}
      </div>

      <div className="btn-row sticky-actions">
        <button className="btn primary" onClick={save} disabled={!dirty || busy !== null}>{busy ? "Saving…" : "Save request settings"}</button>
        {saved && <span className="pill ok">Saved</span>}
        {dirty && <span className="faint">Unsaved changes</span>}
      </div>
    </div>
  );
}

// ======================================================================== schema

function SchemaTab({
  tenantId,
  endpoint,
  discovery,
  onDiscovered,
  onUseSuggestions,
}: {
  tenantId: string;
  endpoint: Endpoint;
  discovery: Discovery | null;
  onDiscovered: (d: Discovery) => void;
  onUseSuggestions: (s: FieldMapping[]) => void;
}) {
  const [pasting, setPasting] = useState(false);
  const [sample, setSample] = useState("");
  const { busy, error, run } = useAction();
  const outbound = endpoint.direction === "OUTBOUND";

  async function discover(body: { sampleJson?: string; recordsPath?: string }) {
    const d = await run("discover", () => adminApi.discover(tenantId, endpoint.id, body));
    if (d) onDiscovered(d);
  }

  const fields = discovery?.fields ?? endpoint.sourceFields;

  return (
    <div className="stack-lg">
      <Card
        title="Source schema"
        subtitle={outbound
          ? "Read the fields of the system's response. Send a test from tab 4, or paste a sample response."
          : "Call the API (first pages only) or paste a sample payload. We find the records and infer every field."}
        actions={
          <div className="btn-row">
            {!outbound && (
              <button className="btn primary" onClick={() => discover({})} disabled={busy !== null}>
                {busy === "discover" && !pasting ? "Calling API…" : "Fetch schema from API"}
              </button>
            )}
            <button className="btn" onClick={() => setPasting(!pasting)}>{pasting ? "Close" : "Paste sample"}</button>
          </div>
        }
      >
        {pasting && (
          <div className="stack" style={{ marginBottom: 16 }}>
            <JsonInput value={sample} onChange={setSample} rows={10} objectOnly={false} placeholder='{"d": {"results": [ {...} ]}}' />
            <div className="btn-row">
              <button className="btn primary" disabled={!sample.trim() || busy !== null} onClick={() => discover({ sampleJson: sample })}>Analyse sample</button>
            </div>
          </div>
        )}
        {error && <ErrorBanner message={error} />}
        {discovery ? (
          <div className="stack-lg">
            <div className="row wrap">
              <span className="pill accent">{discovery.source === "live" ? "Live response" : "Pasted sample"}</span>
              {discovery.url && <span className="mono faint">{discovery.url}</span>}
              {discovery.httpStatus && <span className="faint">HTTP {discovery.httpStatus} · {discovery.durationMs} ms</span>}
              <span className="faint">
                {discovery.recordCount} record(s) at <span className="mono">{discovery.recordsPath || "(root)"}</span>
                {discovery.pages > 1 && <> across the first {discovery.pages} pages</>}
              </span>
            </div>
            {discovery.warnings.map((w) => <div key={w} className="banner warn">{w}</div>)}
            {discovery.recordArrays.length > 1 && !outbound && (
              <div>
                <div className="form-section">Record arrays found — click to use another</div>
                <div className="row wrap">
                  {discovery.recordArrays.map((a) => (
                    <button key={a.path} className={`chip ${a.path === discovery.recordsPath ? "on" : ""}`}
                      onClick={() => discover({ recordsPath: a.path, sampleJson: discovery.source === "pasted" ? sample : undefined })}>
                      <span className="mono">{a.path || "(root)"}</span> · {a.count}
                    </button>
                  ))}
                </div>
              </div>
            )}
            {discovery.context && (
              <div className="faint">Fan-out sample used parent <span className="mono">{JSON.stringify(discovery.context).slice(0, 160)}</span></div>
            )}
            {discovery.suggestions.length > 0 && (
              <div className="banner info">
                <div className="spread" style={{ width: "100%" }}>
                  <span>Auto-map proposes {discovery.suggestions.length} field mapping(s) from names and sample values.</span>
                  <button className="btn sm primary" onClick={() => onUseSuggestions(discovery.suggestions)}>Review in mapping</button>
                </div>
              </div>
            )}
          </div>
        ) : endpoint.discoveredAt ? (
          <div className="faint">Schema last read {timeAgo(endpoint.discoveredAt)}. Fetch again to refresh it.</div>
        ) : (
          <div className="faint">No schema yet.</div>
        )}
      </Card>

      {fields.length > 0 && (
        <Card title={`Source fields · ${fields.length}`} subtitle="Per record. Paths are what you type into the mapping." flush>
          <table className="compact">
            <thead><tr><th>Path</th><th>Type</th><th>Sample</th><th className="num">Present in</th></tr></thead>
            <tbody>
              {fields.map((f) => (
                <tr key={f.path}>
                  <td className="mono">{f.path}</td>
                  <td><span className="tag">{f.type}</span></td>
                  <td className="mono muted wrap-cell">{f.sample === null || f.sample === "" ? <span className="faint">empty</span> : f.sample}</td>
                  <td className="num">{f.coverage}%</td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}

      {discovery && (
        <details className="card raw">
          <summary>Raw response</summary>
          <CodeBlock maxHeight={480}>{discovery.rawSample}</CodeBlock>
        </details>
      )}
    </div>
  );
}

// ======================================================================= mapping

const NEEDS_ARG: TransformType[] = ["VALUE_MAP", "CONSTANT", "TEMPLATE"];

function MappingTab({
  tenantId,
  endpoint,
  entity,
  sourceFields,
  context,
  mappings,
  dirty,
  onChange,
  onSaved,
}: {
  tenantId: string;
  endpoint: Endpoint;
  entity: EntityInfo;
  sourceFields: SourceField[];
  context: Record<string, unknown> | null;
  mappings: FieldMapping[];
  dirty: boolean;
  onChange: (m: FieldMapping[]) => void;
  onSaved: () => void;
}) {
  const catalog = useCatalog();
  const { busy, error, run } = useAction();
  const [preview, setPreview] = useState<Preview | null>(null);
  const [onlyInvalid, setOnlyInvalid] = useState(false);
  const outbound = endpoint.direction === "OUTBOUND";
  const sampleByPath = useMemo(() => new Map(sourceFields.map((f) => [f.path, f])), [sourceFields]);
  const contextPaths = endpoint.fanOutEntity
    ? catalog.entities.find((x) => x.name === endpoint.fanOutEntity)!.fields.map((f) => `$context.${f.name}`)
    : [];

  const update = (i: number, patch: Partial<FieldMapping>) => {
    onChange(mappings.map((m, j) => (j === i ? { ...m, ...patch } : m)));
    setPreview(null);
  };

  const payload = () =>
    mappings
      .filter(isMapped)
      .map((m) => ({ ...m, sourcePath: emptyToNull(m.sourcePath), transformArg: emptyToNull(m.transformArg), defaultValue: emptyToNull(m.defaultValue) }));

  async function autoMap() {
    const s = await run("auto", () => adminApi.autoMap(tenantId, endpoint.id));
    if (s) {
      // Auto-map fills gaps; it never overwrites what the admin already mapped.
      onChange(mappings.map((m) => (isMapped(m) ? m : s.find((x) => x.targetField === m.targetField) ?? m)));
      setPreview(null);
    }
  }

  async function doPreview() {
    const p = await run("preview", () => adminApi.preview(tenantId, endpoint.id, payload()));
    if (p) setPreview(p);
  }

  async function save() {
    const ok = await run("save", () => adminApi.saveMappings(tenantId, endpoint.id, payload()));
    if (ok) {
      onSaved();
      doPreview();
    }
  }

  return (
    <div className="stack-lg">
      {error && <ErrorBanner message={error} />}
      <Card
        title={outbound ? "Map the response" : `Map their fields to ${entity.label.toLowerCase()}`}
        subtitle={outbound
          ? "Where to find the document number (and anything else) in the system's reply."
          : `Every row is one of our fields. Records are keyed by ${entity.keyFields.join(" + ")}.`}
        actions={
          <div className="btn-row">
            <button className="btn" onClick={autoMap} disabled={busy !== null || (!endpoint.hasSample && sourceFields.length === 0)}
              title={!endpoint.hasSample ? "Fetch the schema first" : "Fill unmapped fields from names and samples"}>
              Auto-map
            </button>
            <button className="btn" onClick={doPreview} disabled={busy !== null}>{busy === "preview" ? "Previewing…" : "Preview"}</button>
            <button className="btn primary" onClick={save} disabled={busy !== null || !dirty}>{busy === "save" ? "Saving…" : "Save mapping"}</button>
          </div>
        }
        flush
      >
        <datalist id="source-paths">
          {contextPaths.map((p) => <option key={p} value={p} />)}
          {sourceFields.map((f) => <option key={f.path} value={f.path}>{f.sample ?? ""}</option>)}
        </datalist>
        <table className="mapping-table">
          <thead>
            <tr>
              <th style={{ width: "22%" }}>Our field</th>
              <th style={{ width: "24%" }}>Their field (source path)</th>
              <th style={{ width: "17%" }}>Transform</th>
              <th>Argument</th>
              <th style={{ width: "10%" }}>Default</th>
              <th style={{ width: "13%" }}>{preview ? "Result (first record)" : "Sample"}</th>
            </tr>
          </thead>
          <tbody>
            {mappings.map((m, i) => {
              const field = entity.fields.find((f) => f.name === m.targetField)!;
              const missing = field.required && !isMapped(m) && !field.defaultValue;
              const sample = m.sourcePath ? sampleByPath.get(m.sourcePath)?.sample : undefined;
              const unknownPath = m.sourcePath && !m.sourcePath.startsWith("$context") && sourceFields.length > 0 && !sampleByPath.has(m.sourcePath);
              const result = preview?.rows[0]?.output?.[field.name];
              return (
                <tr key={field.name} className={missing ? "row-missing" : ""}>
                  <td>
                    <div className="row">
                      <span className="mono">{field.name}</span>
                      {field.required && <span className="req" title="Required">*</span>}
                    </div>
                    <div className="faint">
                      {field.label} · {field.type.toLowerCase()}
                      {field.allowedValues.length > 0 && <> · {field.allowedValues.join("/")}</>}
                      {field.defaultValue && <> · default {field.defaultValue}</>}
                    </div>
                  </td>
                  <td>
                    <input
                      list="source-paths"
                      className={`mono-input ${unknownPath ? "warn-input" : ""}`}
                      value={m.sourcePath ?? ""}
                      disabled={m.transform === "CONSTANT" || m.transform === "TEMPLATE"}
                      placeholder={m.transform === "CONSTANT" || m.transform === "TEMPLATE" ? "(not used)" : field.synonyms[0]}
                      onChange={(e) => update(i, { sourcePath: e.target.value })}
                    />
                    {unknownPath && <div className="field-hint warn-text">Not in the discovered schema</div>}
                  </td>
                  <td>
                    <select value={m.transform} onChange={(e) => update(i, { transform: e.target.value as TransformType })}>
                      {catalog.transforms.map((t) => <option key={t.value} value={t.value} title={t.label}>{t.value.replace(/_/g, " ").toLowerCase()}</option>)}
                    </select>
                  </td>
                  <td>
                    {NEEDS_ARG.includes(m.transform) ? (
                      <input
                        className="mono-input"
                        value={m.transformArg ?? ""}
                        placeholder={m.transform === "VALUE_MAP" ? "ZIMP=IMPLANT;ZINS=INSTRUMENT;*=INSTRUMENT" : m.transform === "TEMPLATE" ? "{{WERKS}}-{{LGORT}}" : "value"}
                        onChange={(e) => update(i, { transformArg: e.target.value })}
                      />
                    ) : (
                      <span className="faint">—</span>
                    )}
                  </td>
                  <td>
                    <input className="mono-input" value={m.defaultValue ?? ""} placeholder={field.defaultValue ?? ""} onChange={(e) => update(i, { defaultValue: e.target.value })} />
                  </td>
                  <td className="mono wrap-cell">
                    {preview ? (
                      result === null || result === undefined ? <span className="faint">null</span> : <span className="ok-text">{String(result)}</span>
                    ) : sample ? (
                      <span className="muted">{sample}</span>
                    ) : (
                      <span className="faint">—</span>
                    )}
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
        {context && <div className="card-foot faint">Fan-out parent for previews: <span className="mono">{JSON.stringify(context).slice(0, 200)}</span></div>}
      </Card>

      {preview && (
        <Card
          title="Preview"
          subtitle={`${preview.total} record(s) in the sample · ${preview.valid} would be saved · ${preview.invalid} rejected`}
          actions={preview.invalid > 0 ? (
            <label className="check"><input type="checkbox" checked={onlyInvalid} onChange={(e) => setOnlyInvalid(e.target.checked)} /> Only rejected</label>
          ) : undefined}
          flush
        >
          {preview.unmappedRequired.length > 0 && (
            <div className="banner error" style={{ margin: 14 }}>Required and not mapped: {preview.unmappedRequired.join(", ")}</div>
          )}
          <div className="table-scroll">
            <table className="compact">
              <thead>
                <tr>
                  <th>#</th>
                  {entity.fields.map((f) => <th key={f.name}>{f.name}</th>)}
                  <th>Problems</th>
                </tr>
              </thead>
              <tbody>
                {preview.rows.filter((r) => !onlyInvalid || r.errors.length > 0).map((r) => (
                  <tr key={r.index} className={r.errors.length ? "row-missing" : ""}>
                    <td className="faint">{r.index + 1}</td>
                    {entity.fields.map((f) => {
                      const v = r.output[f.name];
                      return <td key={f.name} className="mono">{v === null || v === undefined ? <span className="faint">—</span> : String(v)}</td>;
                    })}
                    <td className="danger-text">{r.errors.join("; ")}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Card>
      )}
    </div>
  );
}

// ========================================================================== sync

function SyncTab({ tenantId, endpoint, onRun }: { tenantId: string; endpoint: Endpoint; onRun: () => void }) {
  const runs = useAsync(() => adminApi.runs(tenantId, endpoint.id, 25), [tenantId, endpoint.id]);
  const { busy, error, run } = useAction();
  const [latest, setLatest] = useState<Run | null>(null);

  async function sync() {
    const r = await run("sync", () => adminApi.sync(tenantId, endpoint.id));
    if (r) {
      setLatest(r);
      runs.reload();
      onRun();
    }
  }

  return (
    <div className="stack-lg">
      {error && <ErrorBanner message={error} />}
      <Card
        title="Sync now"
        subtitle={endpoint.scheduleMinutes > 0 ? `Also runs automatically every ${endpoint.scheduleMinutes} minutes.` : "Manual only — set a schedule under Request."}
        actions={<button className="btn primary" onClick={sync} disabled={busy !== null}>{busy ? "Syncing…" : "Run sync"}</button>}
      >
        {latest ? (
          <div className="row wrap"><RunStatus status={latest.status} /> <span>{latest.message}</span></div>
        ) : (
          <div className="faint">Pulls every page{endpoint.fanOutEntity ? " for every parent record" : ""}, maps each record and saves the valid ones to the mirror.</div>
        )}
      </Card>
      <Card title="History" flush>
        {runs.loading && !runs.data ? <Loading /> : <RunsTable runs={runs.data ?? []} />}
      </Card>
    </div>
  );
}

function OutboundTab({ tenantId, endpoint, onResponse }: { tenantId: string; endpoint: Endpoint; onResponse: () => void }) {
  const sample = useAsync(() => adminApi.sampleRequest(tenantId, endpoint.id), [tenantId, endpoint.id]);
  const runs = useAsync(() => adminApi.runs(tenantId, endpoint.id, 25), [tenantId, endpoint.id]);
  const [request, setRequest] = useState<string | null>(null);
  const [result, setResult] = useState<OutboundResult | null>(null);
  const { busy, error, setError, run } = useAction();
  const text = request ?? (sample.data ? JSON.stringify(sample.data, null, 2) : "");

  async function send(really: boolean) {
    let parsed: unknown;
    try {
      parsed = JSON.parse(text);
    } catch (e) {
      setError(`Request is not valid JSON: ${(e as Error).message}`);
      return;
    }
    if (really && !window.confirm("This posts a real document into the customer's system. Continue?")) return;
    const r = await run(really ? "send" : "render", () => adminApi.outboundTest(tenantId, endpoint.id, { request: parsed, send: really }));
    if (r) {
      setResult(r);
      if (really) {
        runs.reload();
        onResponse();
      }
    }
  }

  return (
    <div className="stack-lg">
      {error && <ErrorBanner message={error} />}
      <div className="two-col">
        <Card title="Our request" subtitle="What the workflow would send. Built from this customer's own materials and hospitals.">
          <div className="stack">
            <JsonInput value={text} onChange={setRequest} rows={16} objectOnly={false} />
            <div className="btn-row">
              <button className="btn" onClick={() => send(false)} disabled={busy !== null || !text}>Render only</button>
              <button className="btn primary" onClick={() => send(true)} disabled={busy !== null || !text}>{busy === "send" ? "Sending…" : "Send test"}</button>
            </div>
            <div className="faint">A sent test's response becomes the schema sample, so you can map the document number from it.</div>
          </div>
        </Card>
        <Card title="Their side">
          {result ? (
            <div className="stack-lg">
              <div className="row wrap">
                {result.dryRun ? <span className="pill info">Rendered, not sent</span> : result.success ? <span className="pill ok">Accepted</span> : <span className="pill danger">Rejected</span>}
                {result.httpStatus && <span className="faint">HTTP {result.httpStatus}</span>}
                {result.documentNumber && <span>Document <strong className="mono">{result.documentNumber}</strong></span>}
                {result.totalAmount != null && <span className="faint">{result.currency} {result.totalAmount}</span>}
              </div>
              {result.message && !result.dryRun && <div className={result.success ? "muted" : "danger-text"}>{result.message}</div>}
              <div><div className="faint mono" style={{ marginBottom: 6 }}>{result.method} {result.url}</div><CodeBlock>{result.requestBody}</CodeBlock></div>
              {result.responseBody && <div><div className="form-section">Response</div><CodeBlock>{pretty(result.responseBody)}</CodeBlock></div>}
            </div>
          ) : (
            <div className="faint">Render to see the body the template produces, or send it for real.</div>
          )}
        </Card>
      </div>
      <Card title="Posts from the workflow and tests" flush>
        {runs.loading && !runs.data ? <Loading /> : <RunsTable runs={runs.data ?? []} />}
      </Card>
    </div>
  );
}

function pretty(s: string) {
  try {
    return JSON.stringify(JSON.parse(s), null, 2);
  } catch {
    return s;
  }
}
