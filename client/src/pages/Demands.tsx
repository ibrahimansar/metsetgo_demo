import { useState } from "react";
import { Link } from "react-router-dom";
import { api } from "../api";
import { useCan } from "../auth";
import type { DemandRequest } from "../types";
import { Card, Empty, ErrorBanner, Loading, formatDate, formatDateTime, humanise, useAsync } from "../components/ui";

/** Soonest surgery first, so "how long have I got" is the first thing the column says. */
function daysUntil(date: string): number {
  const surgery = new Date(`${date}T00:00:00`);
  const today = new Date();
  today.setHours(0, 0, 0, 0);
  return Math.round((surgery.getTime() - today.getTime()) / 86_400_000);
}

function Due({ date }: { date: string }) {
  const days = daysUntil(date);
  const tone = days < 0 ? "danger" : days <= 3 ? "warn" : "";
  const label =
    days < 0 ? `${Math.abs(days)}d late` : days === 0 ? "today" : `in ${days}d`;

  return (
    <div className="stack">
      <span>{formatDate(date)}</span>
      <span className={`pill ${tone}`}>{label}</span>
    </div>
  );
}

function statusTone(status: DemandRequest["status"]): string {
  switch (status) {
    case "READY":
      return "ok";
    case "REJECTED":
      return "danger";
    case "ACKNOWLEDGED":
      return "warn";
    default:
      return "";
  }
}

export default function Demands() {
  const can = useCan();
  const [openOnly, setOpenOnly] = useState(true);
  const { data, error, loading, reload } = useAsync(() => api.demands(openOnly), [openOnly]);
  const [busy, setBusy] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [rejecting, setRejecting] = useState<DemandRequest | null>(null);

  async function run(id: string, work: () => Promise<unknown>) {
    setBusy(id);
    setActionError(null);
    try {
      await work();
      reload();
    } catch (e) {
      setActionError((e as Error).message);
    } finally {
      setBusy(null);
    }
  }

  return (
    <>
      <div className="topbar">
        <div>
          <h1>On-demand orders</h1>
          <div className="topbar-sub">
            Anything a booking was short of. The surgery date is fixed, so the warehouse makes it
            ready — and the case reserves itself once nothing on it is outstanding.
          </div>
        </div>
        <div className="filter-row">
          <button className={`chip ${openOnly ? "on" : ""}`} onClick={() => setOpenOnly(true)}>Open</button>
          <button className={`chip ${!openOnly ? "on" : ""}`} onClick={() => setOpenOnly(false)}>All</button>
        </div>
      </div>

      <div className="content">
        {error && <ErrorBanner message={error} />}
        {actionError && <ErrorBanner message={actionError} />}

        <Card flush>
          {loading ? (
            <Loading />
          ) : (data ?? []).length === 0 ? (
            <Empty>Nothing on order. Every booked item is covered.</Empty>
          ) : (
            <table>
              <thead>
                <tr>
                  <th>Needed by</th>
                  <th>Case</th>
                  <th>Hospital</th>
                  <th>Item</th>
                  <th>Type</th>
                  <th className="num">Make ready</th>
                  <th>Status</th>
                  <th>Raised</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {(data ?? []).map((d) => (
                  <tr key={d.id}>
                    <td><Due date={d.surgeryDate} /></td>
                    <td><Link to={`/cases/${d.caseId}`} className="mono">{d.caseNumber}</Link></td>
                    <td>{d.hospitalName}</td>
                    <td>
                      <div className="stack">
                        <span>{d.itemName}</span>
                        {d.fulfilmentReference && (
                          <span className="faint">{d.fulfilmentReference}</span>
                        )}
                        {d.note && <span className="faint">{d.note}</span>}
                      </div>
                    </td>
                    <td><span className="tag">{humanise(d.itemType)}</span></td>
                    <td className="num">
                      <div className="stack">
                        <strong>{d.shortQuantity}</strong>
                        <span className="faint">of {d.orderedQuantity} ordered</span>
                      </div>
                    </td>
                    <td>
                      {/* The description is the same sentence on every row of a
                          status, so it reads better as a tooltip than as a
                          column wide enough to hold it. */}
                      <span className={`pill ${statusTone(d.status)}`} title={d.statusDescription}>
                        {humanise(d.status)}
                      </span>
                    </td>
                    <td className="faint">{formatDateTime(d.raisedAt)}</td>
                    <td>
                      <div className="btn-row">
                        {can("DEMAND_FULFIL") && d.status === "REQUESTED" && (
                          <button
                            className="btn sm"
                            disabled={busy === d.id}
                            onClick={() => run(d.id, () => api.acknowledgeDemand(d.id))}
                          >
                            Take it on
                          </button>
                        )}
                        {can("DEMAND_FULFIL") && (d.status === "REQUESTED" || d.status === "ACKNOWLEDGED") && (
                          <>
                            <button
                              className="btn sm primary"
                              disabled={busy === d.id}
                              onClick={() =>
                                run(d.id, () => api.markDemandReady(d.id, "Made ready by the warehouse"))
                              }
                            >
                              Mark ready
                            </button>
                            <button
                              className="btn sm"
                              disabled={busy === d.id}
                              onClick={() => setRejecting(d)}
                            >
                              Cannot supply
                            </button>
                          </>
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </Card>
      </div>

      {rejecting && (
        <RejectModal
          demand={rejecting}
          onClose={() => setRejecting(null)}
          onDone={() => {
            setRejecting(null);
            reload();
          }}
        />
      )}
    </>
  );
}

function RejectModal({
  demand,
  onClose,
  onDone,
}: {
  demand: DemandRequest;
  onClose: () => void;
  onDone: () => void;
}) {
  const [reason, setReason] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function submit() {
    setSaving(true);
    setError(null);
    try {
      await api.rejectDemand(demand.id, reason);
      onDone();
    } catch (e) {
      setError((e as Error).message);
      setSaving(false);
    }
  }

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <div className="card-head">
          <div>
            <h2>Cannot supply this</h2>
            <div className="card-head-sub">
              {demand.shortQuantity} × {demand.itemName} · surgery {formatDate(demand.surgeryDate)} ·{" "}
              {demand.caseNumber}
            </div>
          </div>
        </div>
        <div className="card-body">
          {error && <ErrorBanner message={error} />}
          <p className="faint">
            The case keeps its date. Saying no here puts it on the record so somebody can
            move the surgery or source the item elsewhere.
          </p>
          <div className="field" style={{ marginTop: 14 }}>
            <label>Why not?</label>
            <textarea
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              placeholder="Manufacturer lead time is six weeks, nothing in the network…"
            />
          </div>
          <div className="btn-row" style={{ marginTop: 16, justifyContent: "flex-end" }}>
            <button className="btn" onClick={onClose} disabled={saving}>Cancel</button>
            <button className="btn danger" onClick={submit} disabled={saving || !reason.trim()}>
              {saving ? "Saving…" : "Record refusal"}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
