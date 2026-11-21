import { useState } from "react";
import { api } from "../api";
import { useAuth } from "../auth";
import BookingCard from "../components/BookingCard";
import { daysUntil } from "../components/CaseCard";
import { ErrorBanner, Loading, useAsync } from "../components/ui";
import { isMyBooking } from "./Bookings";

/** Surgeries by day: what has to be on site, and when. */
export default function Schedule() {
  const { session } = useAuth();
  const { data, error, loading } = useAsync(() => api.bookings(), []);
  const [range, setRange] = useState(14);
  const [mine, setMine] = useState(false);
  const me = session?.user;

  const upcoming = (data ?? [])
    .filter((b) => b.status !== "CANCELLED")
    .filter((b) => {
      const d = daysUntil(b.surgeryDate);
      return d >= 0 && d < range;
    })
    .filter((b) => !mine || isMyBooking(b, me?.username, me?.partnerId))
    .sort((a, b) => a.surgeryDate.localeCompare(b.surgeryDate));

  const days = Array.from({ length: range }, (_, i) => {
    const d = new Date();
    d.setHours(0, 0, 0, 0);
    d.setDate(d.getDate() + i);
    const iso = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
    return { iso, date: d, bookings: upcoming.filter((b) => b.surgeryDate === iso) };
  });
  const atRisk = upcoming.filter((b) => daysUntil(b.surgeryDate) <= 2 && b.status !== "PROVISIONED");

  return (
    <>
      <div className="topbar">
        <div>
          <h1>Schedule</h1>
          <div className="topbar-sub">Surgeries over the next {range} days and whether their material is there.</div>
        </div>
        <div className="filter-row">
          <button className={`chip ${mine ? "on" : ""}`} onClick={() => setMine(!mine)}>Mine</button>
          {[7, 14, 28].map((r) => <button key={r} className={`chip ${range === r ? "on" : ""}`} onClick={() => setRange(r)}>{r} days</button>)}
        </div>
      </div>
      <div className="content">
        {error && <ErrorBanner message={error} />}
        {atRisk.length > 0 && (
          <div className="banner warn">
            <div><strong>{atRisk.length} surgery(ies) within two days</strong> whose material is not delivered yet.</div>
          </div>
        )}
        {loading ? <Loading /> : (
          <div className="agenda">
            {days.map((d) => (
              <div key={d.iso} className={`agenda-day ${d.bookings.length ? "" : "empty-day"} ${d.date.getDay() % 6 === 0 ? "weekend" : ""}`}>
                <div className="agenda-date">
                  <div className="agenda-dow">{d.date.toLocaleDateString(undefined, { weekday: "short" })}</div>
                  <div className="agenda-dom">{d.date.getDate()}</div>
                  <div className="faint">{d.date.toLocaleDateString(undefined, { month: "short" })}</div>
                </div>
                <div className="agenda-cards">
                  {d.bookings.length === 0 ? <span className="faint">No surgeries</span> : d.bookings.map((b) => (
                    <BookingCard key={b.id} b={b} compact />
                  ))}
                </div>
              </div>
            ))}
          </div>
        )}
      </div>
    </>
  );
}
