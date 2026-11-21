import { useEffect, useMemo, useState } from "react";
import { useNavigate } from "react-router-dom";
import { api } from "../api";
import type { ItemKind } from "../types";
import { ItemPicker } from "../components/ItemPicker";
import type { PickableItem } from "../components/ItemPicker";
import { Card, ErrorBanner, KIND_LABEL, Loading, useAsync } from "../components/ui";

type Kind = Exclude<ItemKind, "MATERIAL">;

interface Line {
  key: number;
  kind: Kind;
  item: PickableItem | null;
  quantity: number;
  /** null until checked; the answer is deliberately just yes or no. */
  available: boolean | null;
  checking: boolean;
}

const iso = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
const inDays = (days: number, from = new Date()) => {
  const d = new Date(from);
  d.setDate(d.getDate() + days);
  return iso(d);
};
const minusDays = (date: string, days: number) => inDays(-days, new Date(`${date}T00:00:00`));

let nextKey = 1;
const blankLine = (kind: Kind = "KIT"): Line => ({ key: nextKey++, kind, item: null, quantity: 1, available: null, checking: false });

export default function NewBooking() {
  const navigate = useNavigate();
  const partners = useAsync(() => api.partners(), []);
  const templates = useAsync(() => api.kitTemplates(), []);
  const materials = useAsync(() => api.materials(), []);
  const config = useAsync(() => api.config(), []);
  const lead = config.data?.deliveryLeadDays ?? 2;

  const [hospitalId, setHospitalId] = useState("");
  const [surgeonId, setSurgeonId] = useState("");
  const [repId, setRepId] = useState("");
  const [patientName, setPatientName] = useState("");
  const [patientId, setPatientId] = useState("");
  const [reference, setReference] = useState("");
  const [surgeryDate, setSurgeryDate] = useState(inDays(14));
  const [deliveryDate, setDeliveryDate] = useState("");
  /** Once the rep picks a delivery date by hand, a new surgery date no longer moves it. */
  const [deliveryTouched, setDeliveryTouched] = useState(false);
  const [lines, setLines] = useState<Line[]>([blankLine()]);
  const [summary, setSummary] = useState<{ available: string[]; unavailable: string[] } | null>(null);

  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  // Delivery is proposed a configured number of days before surgery.
  useEffect(() => {
    if (!deliveryTouched && surgeryDate) setDeliveryDate(minusDays(surgeryDate, lead));
  }, [surgeryDate, lead, deliveryTouched]);

  const hospitals = useMemo(() => (partners.data ?? []).filter((p) => p.type === "HOSPITAL"), [partners.data]);
  const surgeons = useMemo(
    () => (partners.data ?? []).filter((p) => p.type === "SURGEON" && (!hospitalId || p.parentId === hospitalId)),
    [partners.data, hospitalId],
  );
  const reps = useMemo(() => (partners.data ?? []).filter((p) => p.type === "SALES_REP"), [partners.data]);

  /** The catalogue by kind: kits, implants, instruments. The ids never reach the page. */
  const catalogue = useMemo<Record<Kind, PickableItem[]>>(() => {
    const kits = (templates.data ?? []).map((t) => ({
      itemType: "KIT" as const, kind: "KIT" as const, itemId: t.id, name: t.name, keywords: `${t.id} ${t.specialty} kit set tray`,
    }));
    const mats = (materials.data ?? []).map((m) => ({
      itemType: "MATERIAL" as const, kind: m.type as Kind, itemId: m.id, name: m.name, keywords: `${m.id} ${m.manufacturer} ${m.type}`,
    }));
    return { KIT: kits, IMPLANT: mats.filter((m) => m.kind === "IMPLANT"), INSTRUMENT: mats.filter((m) => m.kind === "INSTRUMENT") };
  }, [templates.data, materials.data]);

  // Testing convenience only: a prefilled hospital on a real booking is a good
  // way to book a surgery for the wrong one, so it follows the demo flag.
  const prefill = config.data?.demoControlsEnabled ?? false;
  useEffect(() => {
    if (!prefill || !partners.data) return;
    const firstHospital = hospitals[0];
    if (!firstHospital) return;
    setHospitalId((c) => c || firstHospital.id);
    setSurgeonId((c) => c || (partners.data ?? []).find((p) => p.type === "SURGEON" && p.parentId === firstHospital.id)?.id || "");
    setRepId((c) => c || reps[0]?.id || "");
  }, [prefill, partners.data, hospitals, reps]);

  const filled = lines.filter((l) => l.item !== null);
  const deliveryValid = !deliveryDate || !surgeryDate || deliveryDate <= surgeryDate;
  const ready = hospitalId && surgeonId && repId && surgeryDate && deliveryDate && deliveryValid && filled.length > 0;
  const unavailable = filled.filter((l) => l.available === false).length;

  function updateLine(key: number, patch: Partial<Line>) {
    setLines((prev) => prev.map((l) => (l.key === key ? { ...l, ...patch } : l)));
    setSummary(null);
  }

  /** Availability is answered for a date, so changing it makes every answer stale. */
  function staleAvailability() {
    setLines((prev) => prev.map((l) => ({ ...l, available: null })));
    setSummary(null);
  }

  async function check(targets: Line[]) {
    if (targets.length === 0) return;
    const keys = new Set(targets.map((l) => l.key));
    setLines((prev) => prev.map((l) => (keys.has(l.key) ? { ...l, checking: true } : l)));
    try {
      const results = await api.checkAvailability(surgeryDate,
        targets.map((l) => ({ itemType: l.item!.itemType, itemId: l.item!.itemId, quantity: l.quantity })));
      setLines((prev) => prev.map((l) => {
        const i = targets.findIndex((t) => t.key === l.key);
        return i < 0 ? l : { ...l, checking: false, available: results[i]?.available ?? null };
      }));
      return results;
    } catch (e) {
      setError((e as Error).message);
      setLines((prev) => prev.map((l) => (keys.has(l.key) ? { ...l, checking: false } : l)));
      return undefined;
    }
  }

  async function checkAll() {
    const results = await check(filled);
    if (!results) return;
    const label = (l: Line) => `${l.quantity > 1 ? `${l.quantity} × ` : ""}${l.item!.name}`;
    setSummary({
      available: filled.filter((_, i) => results[i]?.available).map(label),
      unavailable: filled.filter((_, i) => !results[i]?.available).map(label),
    });
  }

  async function submit() {
    setSaving(true);
    setError(null);
    try {
      const created = await api.createBooking({
        hospitalId, surgeonId, repId, patientName, patientId, reference, surgeryDate, deliveryDate,
        items: filled.map((l) => ({ itemType: l.item!.itemType, itemId: l.item!.itemId, quantity: l.quantity })),
      });
      navigate(`/bookings/${created.id}`);
    } catch (e) {
      setError((e as Error).message);
      setSaving(false);
    }
  }

  if (partners.loading || templates.loading || materials.loading || config.loading) return <Loading />;

  return (
    <>
      <div className="topbar">
        <div>
          <h1>New booking</h1>
          <div className="topbar-sub">What the representative fills in at the surgeon's desk. Each item is reserved on its own.</div>
        </div>
      </div>

      <div className="content">
        {error && <ErrorBanner message={error} />}

        <Card>
          <div className="form-2">
            <div className="field">
              <label>Hospital</label>
              <select value={hospitalId} onChange={(e) => { setHospitalId(e.target.value); setSurgeonId(""); }}>
                <option value="">Select a hospital…</option>
                {hospitals.map((h) => <option key={h.id} value={h.id}>{h.name} — {h.city}</option>)}
              </select>
            </div>
            <div className="field">
              <label>Surgeon</label>
              <select value={surgeonId} onChange={(e) => setSurgeonId(e.target.value)} disabled={!hospitalId}>
                <option value="">{hospitalId ? "Select a surgeon…" : "Choose the hospital first"}</option>
                {surgeons.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
              </select>
            </div>
            <div className="field">
              <label>Representative</label>
              <select value={repId} onChange={(e) => setRepId(e.target.value)}>
                <option value="">Select a representative…</option>
                {reps.map((r) => <option key={r.id} value={r.id}>{r.name}</option>)}
              </select>
            </div>
            <div className="field">
              <label>Patient</label>
              <div className="pair">
                <input value={patientName} onChange={(e) => setPatientName(e.target.value)} placeholder="Patient name" />
                <input value={patientId} onChange={(e) => setPatientId(e.target.value)} placeholder="Hospital ID / MRN (optional)" />
              </div>
            </div>
            <div className="field">
              <label>Surgery date</label>
              <input type="date" value={surgeryDate} onChange={(e) => { setSurgeryDate(e.target.value); staleAvailability(); }} />
            </div>
            <div className="field">
              <label>Delivery date</label>
              <input type="date" value={deliveryDate} max={surgeryDate || undefined}
                className={deliveryValid ? "" : "invalid-input"}
                onChange={(e) => { setDeliveryDate(e.target.value); setDeliveryTouched(true); }} />
              <div className={`field-hint ${deliveryValid ? "" : "danger-text"}`}>
                {!deliveryValid
                  ? "Delivery must be on or before the surgery date"
                  : deliveryTouched
                    ? <>Chosen by hand · <button type="button" className="link-btn dark inline-link" onClick={() => setDeliveryTouched(false)}>use {lead} day(s) before surgery</button></>
                    : `${lead} day(s) before surgery, as set by your administrator. You can pick another date.`}
              </div>
            </div>
            <div className="field span-2">
              <label>Reference</label>
              <input value={reference} onChange={(e) => setReference(e.target.value)}
                placeholder="PO number, laterality, surgeon preferences, extra sizes…" />
            </div>
          </div>
        </Card>

        <Card
          title="Items"
          subtitle="Kits and items"
          actions={
            <div className="btn-row">
              <button className="btn sm" disabled={filled.length === 0 || filled.some((l) => l.checking)} onClick={checkAll}
                title="Check every line for the surgery date">
                Check availability
              </button>
              <button className="btn sm primary" onClick={() => setLines((prev) => [...prev, blankLine(prev[prev.length - 1]?.kind)])}>
                Add item
              </button>
            </div>
          }
          flush
          scroll={false}
        >
          {summary && (
            <div className={`availability-summary ${summary.unavailable.length ? "some-short" : "all-ok"}`}>
              <div>
                <strong>{summary.available.length} available</strong>
                {summary.available.length > 0 && <ul>{summary.available.map((x) => <li key={x}>{x}</li>)}</ul>}
              </div>
              <div>
                <strong>{summary.unavailable.length} not available</strong>
                {summary.unavailable.length > 0
                  ? <ul>{summary.unavailable.map((x) => <li key={x}>{x}</li>)}</ul>
                  : <div className="faint">Everything can be reserved for this date.</div>}
              </div>
              <button className="link-btn dark summary-close" onClick={() => setSummary(null)} aria-label="Dismiss">✕</button>
            </div>
          )}
          <table className="items-table">
            <thead>
              <tr>
                <th style={{ width: 150 }}>Type</th>
                <th>Item</th>
                <th className="num" style={{ width: 100 }}>Quantity</th>
                <th style={{ width: 210 }}>Availability</th>
                <th style={{ width: 90 }} />
              </tr>
            </thead>
            <tbody>
              {lines.map((line) => (
                <tr key={line.key}>
                  <td>
                    <select value={line.kind} onChange={(e) => updateLine(line.key, { kind: e.target.value as Kind, item: null, available: null })}>
                      {(["KIT", "IMPLANT", "INSTRUMENT"] as Kind[]).map((k) => <option key={k} value={k}>{KIND_LABEL[k]}</option>)}
                    </select>
                  </td>
                  <td>
                    <ItemPicker
                      items={catalogue[line.kind]}
                      value={line.item}
                      placeholder={`Search ${KIND_LABEL[line.kind].toLowerCase()}s…`}
                      onChange={(item) => updateLine(line.key, { item, available: null })}
                    />
                  </td>
                  <td className="num">
                    <input className="inline" type="number" min={1} value={line.quantity}
                      onChange={(e) => updateLine(line.key, { quantity: Math.max(1, Number(e.target.value)), available: null })} />
                  </td>
                  <td>
                    <div className="row">
                      <button className="btn sm" disabled={!line.item || line.checking} onClick={() => check([line])}>
                        {line.checking ? "Checking…" : "Check"}
                      </button>
                      {line.available === true && <span className="pill ok">Available</span>}
                      {line.available === false && <span className="pill danger">Not available</span>}
                    </div>
                  </td>
                  <td>
                    <button className="btn sm" disabled={lines.length === 1}
                      onClick={() => { setLines((prev) => prev.filter((l) => l.key !== line.key)); setSummary(null); }}>
                      Remove
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>

        <Card>
          <div className="spread">
            <div className="faint">
              {unavailable > 0
                ? `${unavailable} item(s) are short — the booking still goes ahead and the warehouse is asked to make them ready.`
                : `${filled.length} item(s) · each becomes its own reservation for customer service`}
            </div>
            <button className="btn primary" disabled={!ready || saving} onClick={submit}>
              {saving ? "Booking…" : "Create booking"}
            </button>
          </div>
        </Card>
      </div>
    </>
  );
}
