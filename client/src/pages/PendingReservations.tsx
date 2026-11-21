import { useState } from "react";
import { Link } from "react-router-dom";
import { api } from "../api";
import { useCan } from "../auth";
import type { HospitalResponse, PendingReservation } from "../types";
import { Card, Empty, ErrorBanner, Loading, formatDateTime, humanise, useAsync } from "../components/ui";

const RESPONSES: { value: HospitalResponse; label: string; hint: string }[] = [
  { value: "WILL_RETURN", label: "Hospital still has it", hint: "Stays open until the item comes back" },
  { value: "FOUND_AND_RETURNED", label: "Found and returned", hint: "Closes with no charge" },
  { value: "USED_IN_SURGERY", label: "Used in surgery", hint: "Billed as consumption" },
  { value: "LOST", label: "Lost", hint: "Billed as a missing charge" },
  { value: "DAMAGED_IN_THEATRE", label: "Damaged in theatre", hint: "Billed as a damage charge" },
];

export default function PendingReservations() {
  const can = useCan();
  const [openOnly, setOpenOnly] = useState(true);
  const { data, error, loading, reload } = useAsync(() => api.pendingReservations(openOnly), [openOnly]);
  const [active, setActive] = useState<PendingReservation | null>(null);

  return (
    <>
      <div className="topbar">
        <div>
          <h1>Pending reservations</h1>
          <div className="topbar-sub">
            The hanging step. Discrepancies found at inspection, chased with the hospital.
          </div>
        </div>
        <div className="filter-row">
          <button className={`chip ${openOnly ? "on" : ""}`} onClick={() => setOpenOnly(true)}>Open</button>
          <button className={`chip ${!openOnly ? "on" : ""}`} onClick={() => setOpenOnly(false)}>All</button>
        </div>
      </div>

      <div className="content">
        {error && <ErrorBanner message={error} />}

        <Card flush>
          {loading ? (
            <Loading />
          ) : (data ?? []).length === 0 ? (
            <Empty>Nothing outstanding. Every returned kit reconciled.</Empty>
          ) : (
            <table>
              <thead>
                <tr>
                  <th>Case</th>
                  <th>Hospital</th>
                  <th>Tray</th>
                  <th>Material</th>
                  <th className="num">Qty</th>
                  <th>Reason</th>
                  <th>Status</th>
                  <th>Raised</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {(data ?? []).map((p) => (
                  <tr key={p.id}>
                    <td><Link to={`/cases/${p.caseId}`} className="mono">{p.caseNumber}</Link></td>
                    <td>{p.hospitalName}</td>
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
                    <td>
                      <div className="stack">
                        <span className={`pill ${p.status === "RESOLVED" ? "ok" : ""}`}>{humanise(p.status)}</span>
                        {p.hospitalResponse && (
                          <span className="faint">{humanise(p.hospitalResponse)}</span>
                        )}
                      </div>
                    </td>
                    <td className="faint">{formatDateTime(p.raisedAt)}</td>
                    <td>
                      {p.status !== "RESOLVED" && can("PENDING_RESOLVE") && (
                        <button className="btn sm" onClick={() => setActive(p)}>Record reply</button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </Card>
      </div>

      {active && (
        <RespondModal
          pending={active}
          onClose={() => setActive(null)}
          onDone={() => {
            setActive(null);
            reload();
          }}
        />
      )}
    </>
  );
}

function RespondModal({
  pending,
  onClose,
  onDone,
}: {
  pending: PendingReservation;
  onClose: () => void;
  onDone: () => void;
}) {
  const [response, setResponse] = useState<HospitalResponse>("WILL_RETURN");
  const [note, setNote] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function submit() {
    setSaving(true);
    setError(null);
    try {
      await api.respondToPending(pending.id, response, note);
      onDone();
    } catch (e) {
      setError((e as Error).message);
      setSaving(false);
    }
  }

  const chosen = RESPONSES.find((r) => r.value === response);

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <div className="card-head">
          <div>
            <h2>Record the hospital's reply</h2>
            <div className="card-head-sub">
              {pending.materialName} × {pending.quantity} · {pending.caseKitLabel} · {pending.caseNumber}
            </div>
          </div>
        </div>
        <div className="card-body">
          {error && <ErrorBanner message={error} />}
          <div className="field">
            <label>What did they say?</label>
            <select value={response} onChange={(e) => setResponse(e.target.value as HospitalResponse)}>
              {RESPONSES.map((r) => (
                <option key={r.value} value={r.value}>{r.label}</option>
              ))}
            </select>
          </div>
          {chosen && <div className="faint" style={{ marginTop: 6 }}>{chosen.hint}</div>}

          <div className="field" style={{ marginTop: 14 }}>
            <label>Note</label>
            <textarea
              value={note}
              onChange={(e) => setNote(e.target.value)}
              placeholder="Who you spoke to, what they committed to…"
            />
          </div>

          <div className="btn-row" style={{ marginTop: 16, justifyContent: "flex-end" }}>
            <button className="btn" onClick={onClose} disabled={saving}>Cancel</button>
            <button className="btn primary" onClick={submit} disabled={saving}>
              {saving ? "Saving…" : "Save reply"}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
