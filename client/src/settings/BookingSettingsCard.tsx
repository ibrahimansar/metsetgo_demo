import { useState } from "react";
import { Card, ErrorBanner, Loading, formatDateTime, useAsync } from "../components/ui";
import type { BookingSettingsApi } from "./api";

/** How far ahead of surgery a new booking proposes delivery. The rep can still pick another date. */
export default function BookingSettingsCard({ api, editable }: { api: BookingSettingsApi; editable: boolean }) {
  const current = useAsync(() => api.get(), []);
  const [days, setDays] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);

  if (current.error) return <ErrorBanner message={current.error} />;
  if (!current.data) return <Loading />;
  const value = days ?? String(current.data.deliveryLeadDays);
  const dirty = days !== null && Number(days) !== current.data.deliveryLeadDays;

  async function save() {
    setError(null);
    try {
      await api.save(Number(value));
      setDays(null);
      setSaved(true);
      current.reload();
    } catch (e) {
      setError((e as Error).message);
    }
  }

  return (
    <Card title="Bookings" subtitle="Defaults for new bookings.">
      {error && <ErrorBanner message={error} />}
      <div className="lead-days">
        <span>Propose delivery</span>
        <input type="number" min={0} max={60} value={value} disabled={!editable}
          onChange={(e) => { setDays(e.target.value); setSaved(false); }} />
        <span>day(s) before the surgery date.</span>
        {editable && <button className="btn primary" disabled={!dirty} onClick={save}>Save</button>}
        {saved && <span className="pill ok">Saved</span>}
      </div>
      <div className="faint" style={{ marginTop: 8 }}>
        Reps see this date filled in on every new booking and can still choose another one.
        {current.data.updatedAt && <> Last changed {formatDateTime(current.data.updatedAt)}{current.data.updatedBy && ` by ${current.data.updatedBy}`}.</>}
      </div>
    </Card>
  );
}
