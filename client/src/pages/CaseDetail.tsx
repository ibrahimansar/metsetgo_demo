import { useEffect, useRef, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { api } from "../api";
import { useCan } from "../auth";
import Comments from "../components/Comments";
import type {
  BuildLine,
  CaseDetail as CaseDetailType,
  CaseKit,
  DemandRequest,
  InspectionLine,
} from "../types";
import {
  Card,
  Empty,
  ErrorBanner,
  Loading,
  ItemSummary,
  Meta,
  formatDate,
  formatDateTime,
  formatMoney,
  moneySettings,
  humanise,
  useAsync,
  StagePill,
} from "../components/ui";

export default function CaseDetail() {
  const can = useCan();
  const { id = "" } = useParams();
  const { data, error, loading, reload } = useAsync<CaseDetailType>(() => api.caseDetail(id), [id]);
  const config = useAsync(() => api.config(), []);
  const [actionError, setActionError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function act(fn: () => Promise<unknown>) {
    setBusy(true);
    setActionError(null);
    try {
      await fn();
      reload();
    } catch (e) {
      setActionError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  if (loading) return <Loading />;
  if (error) return <div className="content"><ErrorBanner message={error} /></div>;
  if (!data) return null;

  const c = data.summary;

  return (
    <>
      <div className="topbar">
        <div>
          <div className="crumbs">
            <Link to="/reservations">Reservations</Link> /
            {c.bookingId && <> booking <Link to={`/bookings/${c.bookingId}`} className="mono">{c.bookingNumber}</Link></>}
          </div>
          <div className="row">
            <h1 className="mono">{c.caseNumber}</h1>
            <StagePill stage={c.stage} label={c.stageLabel} />
            <span className="faint" title="Internal step">{humanise(c.status)}</span>
          </div>
          <div className="topbar-sub">{c.statusDescription}</div>
        </div>
        <Actions status={c.status} caseId={c.id} trayCount={c.trayCount} busy={busy} act={act} />
      </div>

      <div className="content">
        {actionError && <ErrorBanner message={actionError} />}

        <Card>
          <div className="meta-grid">
            <Meta label="Surgery date" value={formatDate(c.surgeryDate)} />
            <Meta label="Delivery date" value={formatDate(c.deliveryDate)} />
            <Meta label="Patient" value={c.patientName ?? "—"} />
            <Meta label="Hospital" value={c.hospitalName} />
            <Meta label="Surgeon" value={c.surgeonName} />
            <Meta label="Representative" value={c.repName} />
            <Meta label="Ordered" value={<ItemSummary items={c.items} />} />
            <Meta
              label={c.trayCount === 1 ? "Tray" : `Trays (${c.trayCount})`}
              value={
                data.trays.length === 0 ? (
                  <span className="faint">loose materials only</span>
                ) : (
                  <div className="stack">
                    {data.trays.map((t) => (
                      <span key={t.id}>
                        <span className="tag">{t.label}</span>{" "}
                        <span className="mono faint">{t.kitInstanceSerial ?? "not reserved"}</span>
                      </span>
                    ))}
                  </div>
                )
              }
            />
            <Meta label="Goods issue" value={<span className="mono">{data.goodsIssueDocument ?? "—"}</span>} />
            <Meta label="Billing document" value={<span className="mono">{data.billingDocument ?? "—"}</span>} />
          </div>
          {data.notes && <div className="banner info" style={{ marginTop: 16 }}><strong>Reference:</strong>&nbsp;{data.notes}</div>}
        </Card>

        <Demands demands={data.demands} />

        {data.buildLines.length > 0 && (
          <BuildLines
            caseId={c.id}
            lines={data.buildLines}
            trays={data.trays}
            editable={c.status === "IN_SET_BUILD" && can("SET_BUILD")}
            busy={busy}
            act={act}
            surgeryDate={c.surgeryDate}
            onError={setActionError}
          />
        )}

        {data.inspectionLines.length > 0 && (
          <InspectionLines
            caseId={c.id}
            lines={data.inspectionLines}
            trays={data.trays}
            editable={c.status === "IN_INSPECTION" && can("RETURN_INSPECT")}
            onError={setActionError}
          />
        )}

        {data.pendingReservations.length > 0 && (
          <Card
            title="Pending reservations"
            subtitle="Raised with the hospital; the case cannot be invoiced until these settle"
            actions={<Link to="/pending" className="btn sm">Open queue</Link>}
            flush
          >
            <table>
              <thead>
                <tr>
                  <th>Tray</th>
                  <th>Material</th>
                  <th className="num">Qty</th>
                  <th>Reason</th>
                  <th>Status</th>
                  <th>Hospital response</th>
                  <th>Raised</th>
                </tr>
              </thead>
              <tbody>
                {data.pendingReservations.map((p) => (
                  <tr key={p.id}>
                    <td><span className="tag">{p.caseKitLabel}</span></td>
                    <td>
                      <div className="stack">
                        <span>{p.materialName}</span>
                        <span className="faint mono">{p.materialId}</span>
                      </div>
                    </td>
                    <td className="num">{p.quantity}</td>
                    <td>
                      <span className={`pill ${p.reason === "MISSING" ? "danger" : "warn"}`}>
                        {humanise(p.reason)}
                      </span>
                    </td>
                    <td><span className="pill">{humanise(p.status)}</span></td>
                    <td className="muted">{p.hospitalResponse ? humanise(p.hospitalResponse) : "awaiting reply"}</td>
                    <td className="faint">{formatDateTime(p.raisedAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </Card>
        )}

        {data.billableUsage.length > 0 && (
          <Card
            title="Billable usage"
            subtitle="What MedsetGo will ask the finance system to charge"
            actions={<strong>{formatMoney(data.billableTotal, data.billableCurrency)}</strong>}
            flush
          >
            <table>
              <thead>
                <tr>
                  <th>Description</th>
                  <th>Kind</th>
                  <th className="num">Qty</th>
                  <th className="num">Unit</th>
                  <th className="num">Total</th>
                </tr>
              </thead>
              <tbody>
                {data.billableUsage.map((b) => (
                  <tr key={b.id}>
                    <td>
                      <div className="stack">
                        <span>{b.description}</span>
                        <span className="faint mono">{b.materialId}</span>
                      </div>
                    </td>
                    <td><span className="pill">{humanise(b.kind)}</span></td>
                    <td className="num">{b.quantity}</td>
                    <td className="num muted">
                      {formatMoney(b.unitPrice, b.currency)}
                      {moneySettings().showOriginal && b.sourceCurrency && b.currency && b.sourceCurrency !== b.currency && b.sourceUnitPrice != null && (
                        <div className="faint" title={`1 ${b.sourceCurrency} = ${b.exchangeRate} ${b.currency}`}>
                          from {formatMoney(b.sourceUnitPrice, b.sourceCurrency)} @ {b.exchangeRate}
                        </div>
                      )}
                    </td>
                    <td className="num">{formatMoney(b.lineTotal, b.currency)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </Card>
        )}

        {config.data?.demoControlsEnabled && can("DEMO_CONTROLS") && (
          <DemoControls
            caseId={c.id}
            status={c.status}
            statuses={config.data.statuses}
            busy={busy}
            act={act}
          />
        )}

        <Comments caseId={c.id} />

        <Card title="Timeline" subtitle="Append-only; this is the traceability record">
          {data.timeline.length === 0 ? (
            <Empty>No events yet.</Empty>
          ) : (
            <div className="timeline">
              {data.timeline.map((e, index) => (
                <div className="timeline-item" key={e.id}>
                  <div className="timeline-rail">
                    <div className={`timeline-dot ${e.fromStatus === e.toStatus ? "quiet" : ""}`} />
                    {index < data.timeline.length - 1 && <div className="timeline-line" />}
                  </div>
                  <div className="timeline-body">
                    <div className="timeline-title">{humanise(e.type)}</div>
                    <div className="timeline-meta">
                      {formatDateTime(e.occurredAt)} · {e.actor}
                      {e.fromStatus && e.toStatus && e.fromStatus !== e.toStatus && (
                        <> · {humanise(e.fromStatus)} → {humanise(e.toStatus)}</>
                      )}
                    </div>
                    {e.detail && <div className="timeline-detail">{e.detail}</div>}
                  </div>
                </div>
              ))}
            </div>
          )}
        </Card>
      </div>
    </>
  );
}

/**
 * What the booking could not cover and still does not. Shown on the case because
 * the rep who booked it is the one who gets asked whether the kit will be there
 * on the day.
 *
 * A fulfilled order drops off: the trays are assigned and the case is reserved,
 * so it has stopped being something to chase. The timeline keeps the record, and
 * the warehouse queue still lists it under All.
 */
function Demands({ demands }: { demands: DemandRequest[] }) {
  const open = demands.filter((d) => d.status === "REQUESTED" || d.status === "ACKNOWLEDGED");
  const refused = demands.filter((d) => d.status === "REJECTED");
  const outstanding = [...open, ...refused];

  if (outstanding.length === 0) {
    return null;
  }

  // Read as one sentence either way: "2 item(s) the warehouse is making ready,
  // 1 it cannot supply", or just "1 item(s) the warehouse cannot supply".
  const subtitle = [
    open.length > 0 ? `${open.length} item(s) the warehouse is making ready` : null,
    refused.length > 0
      ? open.length > 0
        ? `${refused.length} it cannot supply`
        : `${refused.length} item(s) the warehouse cannot supply`
      : null,
  ]
    .filter(Boolean)
    .join(", ");

  return (
    <Card
      title="On-demand orders"
      subtitle={subtitle}
      actions={<Link to="/demands" className="btn sm">Open queue</Link>}
      flush
    >
      <table>
        <thead>
          <tr>
            <th>Item</th>
            <th>Type</th>
            <th className="num">Short by</th>
            <th>Status</th>
            <th>Outcome</th>
            <th>Raised</th>
          </tr>
        </thead>
        <tbody>
          {outstanding.map((d) => (
            <tr key={d.id}>
              <td>{d.itemName}</td>
              <td><span className="tag">{humanise(d.itemType)}</span></td>
              <td className="num">
                {d.shortQuantity} <span className="faint">of {d.orderedQuantity}</span>
              </td>
              <td>
                <span className={`pill ${d.status === "REJECTED" ? "danger" : "warn"}`}>
                  {humanise(d.status)}
                </span>
              </td>
              <td className="faint">{d.fulfilmentReference ?? d.note ?? "—"}</td>
              <td className="faint">{formatDateTime(d.raisedAt)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </Card>
  );
}

function Actions({
  status,
  caseId,
  trayCount,
  busy,
  act,
}: {
  status: string;
  caseId: string;
  trayCount: number;
  busy: boolean;
  act: (fn: () => Promise<unknown>) => Promise<void>;
}) {
  const can = useCan();
  const buttons: { label: string; run: () => Promise<unknown>; primary?: boolean; needs: string }[] = [];

  switch (status) {
    case "BOOKED":
      buttons.push({
        label: trayCount > 1 ? `Reserve ${trayCount} trays` : "Reserve a kit",
        run: () => api.reserve(caseId),
        primary: true,
        needs: "CASE_RESERVE",
      });
      break;
    case "RESERVED":
      buttons.push({ label: "Start set build", run: () => api.startBuild(caseId), primary: true, needs: "SET_BUILD" });
      break;
    case "IN_SET_BUILD":
      buttons.push({ label: "Pick everything", run: () => api.autoPick(caseId), needs: "SET_BUILD" });
      buttons.push({ label: "Complete set build", run: () => api.completeBuild(caseId), primary: true, needs: "SET_BUILD" });
      break;
    case "READY_FOR_DISPATCH":
      buttons.push({ label: "Dispatch", run: () => api.dispatch(caseId), primary: true, needs: "DISPATCH" });
      break;
    case "DISPATCHED":
      buttons.push({ label: "Mark delivered", run: () => api.deliver(caseId), primary: true, needs: "DISPATCH" });
      break;
    case "AT_HOSPITAL":
      buttons.push({ label: "Receive return", run: () => api.receiveReturn(caseId), primary: true, needs: "RETURN_INSPECT" });
      break;
    case "RETURNED":
      buttons.push({ label: "Start inspection", run: () => api.startInspection(caseId), primary: true, needs: "RETURN_INSPECT" });
      break;
    case "IN_INSPECTION":
      buttons.push({ label: "Complete inspection", run: () => api.completeInspection(caseId), primary: true, needs: "RETURN_INSPECT" });
      break;
    case "INSPECTED":
      buttons.push({ label: "Create invoice", run: () => api.invoice(caseId), primary: true, needs: "INVOICE" });
      break;
    case "INVOICED":
      buttons.push({ label: "Close case", run: () => api.close(caseId), primary: true, needs: "INVOICE" });
      break;
    default:
      break;
  }

  const cancellable = ["BOOKED", "RESERVED", "IN_SET_BUILD", "READY_FOR_DISPATCH"].includes(status) && can("CASE_CANCEL");
  const allowed = buttons.filter((b) => can(b.needs));
  const hidden = buttons.length - allowed.length;

  return (
    <div className="btn-row">
      {cancellable && (
        <button
          className="btn danger"
          disabled={busy}
          onClick={() => act(() => api.cancel(caseId, "Surgery cancelled by the hospital"))}
        >
          Cancel reservation
        </button>
      )}
      {hidden > 0 && allowed.length === 0 && <span className="faint">Next step is for another role</span>}
      {allowed.map((b) => (
        <button
          key={b.label}
          className={`btn ${b.primary ? "primary" : ""}`}
          disabled={busy}
          onClick={() => act(b.run)}
        >
          {b.label}
        </button>
      ))}
    </div>
  );
}

/**
 * Line edits save on blur and patch local state with the server's answer.
 * Reloading the whole case on every field would scroll the warehouse user back
 * to the top and overwrite the cell they are part way through typing into.
 */
function useEditableLines<T extends { id: string }>(lines: T[]) {
  const [rows, setRows] = useState(lines);
  // Saves must read the latest row, not the one captured when the cell
  // rendered: editing two cells in a row would otherwise send a stale sibling
  // field and silently undo the previous save.
  const latest = useRef(lines);

  useEffect(() => {
    setRows(lines);
    latest.current = lines;
  }, [lines]);

  const replace = (updated: T) =>
    setRows((prev) => {
      const next = prev.map((row) => (row.id === updated.id ? updated : row));
      latest.current = next;
      return next;
    });

  const current = (id: string) => latest.current.find((row) => row.id === id);

  return { rows, replace, current };
}

/** Renders one section per tray; a single-tray case gets no section header. */
function ByTray<T extends { caseKitId: string }>({
  trays,
  rows,
  render,
}: {
  trays: CaseKit[];
  rows: T[];
  render: (rows: T[]) => JSX.Element;
}) {
  const loose = rows.filter((r) => r.caseKitId === null);
  if (trays.length <= 1 && loose.length === 0) return render(rows);

  return (
    <>
      {trays.map((tray) => {
        const forTray = rows.filter((r) => r.caseKitId === tray.id);
        if (forTray.length === 0) return null;
        return (
          <div key={tray.id}>
            <div className="subhead">
              <div className="row">
                <span className="tag">{tray.label}</span>
                <span className="muted">{tray.kitTemplateName}</span>
              </div>
              <span className="mono faint">{tray.kitInstanceSerial ?? "not reserved"}</span>
            </div>
            {render(forTray)}
          </div>
        );
      })}

      {loose.length > 0 && (
        <div>
          <div className="subhead">
            <div className="row">
              <span className="tag">Loose</span>
              <span className="muted">Materials ordered on their own</span>
            </div>
          </div>
          {render(loose)}
        </div>
      )}
    </>
  );
}

function BuildLines({
  caseId,
  lines,
  trays,
  editable,
  busy,
  act,
  surgeryDate,
  onError,
}: {
  caseId: string;
  lines: BuildLine[];
  trays: CaseKit[];
  editable: boolean;
  busy: boolean;
  act: (fn: () => Promise<unknown>) => Promise<void>;
  surgeryDate: string;
  onError: (message: string) => void;
}) {
  const { rows, replace, current } = useEditableLines(lines);
  const picked = rows.filter((l) => l.pickedQuantity >= l.expectedQuantity).length;

  async function save(id: string, pickedQuantity: number) {
    const line = current(id);
    if (!line || pickedQuantity === line.pickedQuantity) return;
    try {
      replace(
        await api.updateBuildLine(caseId, id, {
          pickedQuantity,
          lotNumber: line.lotNumber,
          expiryDate: line.expiryDate,
        }),
      );
    } catch (e) {
      onError((e as Error).message);
    }
  }

  const table = (subset: BuildLine[]) => (
    <table>
      <thead>
        <tr>
          <th>Material</th>
          <th>Type</th>
          <th className="num">Required</th>
          <th className="num">Picked</th>
          <th>Lot</th>
          <th>Expiry</th>
        </tr>
      </thead>
      <tbody>
        {subset.map((line) => {
          const short = line.pickedQuantity < line.expectedQuantity;
          const expiresTooSoon = line.expiryDate !== null && line.expiryDate <= surgeryDate;
          return (
            <tr key={line.id}>
              <td>
                <div className="stack">
                  <div className="row">
                    <span>{line.materialName}</span>
                    {line.critical && <span className="tag">critical</span>}
                  </div>
                  <span className="faint mono">{line.materialId}</span>
                </div>
              </td>
              <td>
                <span className={`pill ${line.materialType === "IMPLANT" ? "accent" : ""}`}>
                  {humanise(line.materialType)}
                </span>
              </td>
              <td className="num">{line.expectedQuantity}</td>
              <td className="num">
                {editable ? (
                  <QuantityInput value={line.pickedQuantity} onCommit={(v) => save(line.id, v)} />
                ) : (
                  <span className={short ? "pill danger" : ""}>{line.pickedQuantity}</span>
                )}
              </td>
              <td className="mono faint">{line.lotNumber ?? "—"}</td>
              <td>
                {line.expiryDate ? (
                  <span className={expiresTooSoon ? "pill danger" : "muted"}>
                    {formatDate(line.expiryDate)}
                  </span>
                ) : (
                  "—"
                )}
              </td>
            </tr>
          );
        })}
      </tbody>
    </table>
  );

  return (
    <Card
      title="Set build"
      subtitle={`${picked} of ${rows.length} lines fully picked across ${trays.length} tray(s)`}
      actions={
        editable && (
          <button className="btn sm" disabled={busy} onClick={() => act(() => api.autoPick(caseId))}>
            Pick everything
          </button>
        )
      }
      flush
    >
      <ByTray trays={trays} rows={rows} render={table} />
    </Card>
  );
}

function InspectionLines({
  caseId,
  lines,
  trays,
  editable,
  onError,
}: {
  caseId: string;
  lines: InspectionLine[];
  trays: CaseKit[];
  editable: boolean;
  onError: (message: string) => void;
}) {
  const { rows, replace, current } = useEditableLines(lines);
  const unreconciled = rows.filter((l) => !l.reconciled).length;

  async function save(id: string, patch: Partial<InspectionLine>) {
    const line = current(id);
    if (!line) return;
    const body = {
      returnedQuantity: patch.returnedQuantity ?? line.returnedQuantity,
      consumedQuantity: patch.consumedQuantity ?? line.consumedQuantity,
      damagedQuantity: patch.damagedQuantity ?? line.damagedQuantity,
    };
    try {
      replace(await api.updateInspectionLine(caseId, id, body));
    } catch (e) {
      onError((e as Error).message);
    }
  }

  const table = (subset: InspectionLine[]) => (
    <table>
      <thead>
        <tr>
          <th>Material</th>
          <th>Type</th>
          <th className="num">Dispatched</th>
          <th className="num">Returned</th>
          <th className="num">Consumed</th>
          <th className="num">Damaged</th>
          <th className="num">Missing</th>
        </tr>
      </thead>
      <tbody>
        {subset.map((line) => (
          <tr key={line.id}>
            <td>
              <div className="stack">
                <span>{line.materialName}</span>
                <span className="faint mono">{line.materialId}</span>
              </div>
            </td>
            <td>
              <span className={`pill ${line.materialType === "IMPLANT" ? "accent" : ""}`}>
                {humanise(line.materialType)}
              </span>
            </td>
            <td className="num">{line.dispatchedQuantity}</td>
            <td className="num">
              {editable ? (
                <QuantityInput
                  value={line.returnedQuantity}
                  onCommit={(v) => save(line.id, { returnedQuantity: v })}
                />
              ) : (
                line.returnedQuantity
              )}
            </td>
            <td className="num">
              {line.materialType === "IMPLANT" ? (
                // Not counted: an implant that did not come back was fitted.
                <span title="Implants not returned were fitted in theatre: dispatched − returned − damaged">
                  {line.consumedQuantity}
                  {editable && <span className="faint"> auto</span>}
                </span>
              ) : editable ? (
                <QuantityInput
                  value={line.consumedQuantity}
                  onCommit={(v) => save(line.id, { consumedQuantity: v })}
                />
              ) : (
                line.consumedQuantity
              )}
            </td>
            <td className="num">
              {editable ? (
                <QuantityInput
                  value={line.damagedQuantity}
                  onCommit={(v) => save(line.id, { damagedQuantity: v })}
                />
              ) : (
                line.damagedQuantity
              )}
            </td>
            <td className="num">
              {line.materialType === "IMPLANT" ? (
                <span className="faint" title="Implants cannot go missing: unreturned ones are consumed">—</span>
              ) : line.missingQuantity > 0 ? (
                <span className="pill danger">{line.missingQuantity}</span>
              ) : (
                <span className="faint">0</span>
              )}
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  );

  return (
    <Card
      title="Inspection"
      subtitle={
        (unreconciled === 0 ? "Every line reconciles" : `${unreconciled} line(s) do not reconcile yet`) +
        " · Implants not returned count as consumed and are billed; only instruments can go missing."
      }
      flush
    >
      <ByTray trays={trays} rows={rows} render={table} />
    </Card>
  );
}

/**
 * Test-only. Advancing replays the real transitions, so the case ends up with
 * trays, picked lines and a genuine timeline; forcing just sets the label and
 * is there for jumping backwards or into a state the replay cannot reach.
 */
function DemoControls({
  caseId,
  status,
  statuses,
  busy,
  act,
}: {
  caseId: string;
  status: string;
  statuses: { value: string; description: string }[];
  busy: boolean;
  act: (fn: () => Promise<unknown>) => Promise<void>;
}) {
  const [target, setTarget] = useState(status);

  useEffect(() => setTarget(status), [status]);

  const chosen = statuses.find((s) => s.value === target);
  const unchanged = target === status;

  return (
    <section className="card demo-card">
      <header className="card-head">
        <div>
          <h2>Test controls</h2>
          <div className="card-head-sub">
            Not part of the product. Disabled by <span className="mono">medsetgo.demo.allow-status-override</span>.
          </div>
        </div>
        <span className="pill warn">Demo</span>
      </header>
      <div className="card-body">
        <div className="demo-row">
          <select value={target} onChange={(e) => setTarget(e.target.value)}>
            {statuses.map((s) => (
              <option key={s.value} value={s.value}>{humanise(s.value)}</option>
            ))}
          </select>
          <button
            className="btn primary"
            disabled={busy || unchanged}
            onClick={() => act(() => api.advanceTo(caseId, target))}
          >
            Advance to
          </button>
          <button
            className="btn"
            disabled={busy || unchanged}
            onClick={() => act(() => api.forceStatus(caseId, target))}
            title="Sets the status without running the lifecycle"
          >
            Force
          </button>
        </div>
        {chosen && <div className="faint" style={{ marginTop: 8 }}>{chosen.description}</div>}
      </div>
    </section>
  );
}

/** Controlled while focused, re-synced from the server answer once it commits. */
function QuantityInput({ value, onCommit }: { value: number; onCommit: (value: number) => void }) {
  const [draft, setDraft] = useState(String(value));
  useEffect(() => setDraft(String(value)), [value]);

  return (
    <input
      className="inline"
      type="number"
      min={0}
      value={draft}
      onChange={(e) => setDraft(e.target.value)}
      onBlur={() => {
        const parsed = Number(draft);
        if (Number.isNaN(parsed) || parsed === value) {
          setDraft(String(value));
          return;
        }
        onCommit(parsed);
      }}
    />
  );
}
