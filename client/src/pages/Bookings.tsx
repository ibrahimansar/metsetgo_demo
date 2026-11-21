import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { api } from "../api";
import { useAuth, useCan } from "../auth";
import { Countdown } from "../components/CaseCard";
import { BookingStatusPill, Card, Empty, ErrorBanner, KindTag, Loading, StagePill, formatDate, useAsync } from "../components/ui";
import type { Booking } from "../types";

/** The rep's three statuses, in order. */
export const BOOKING_CATEGORIES: { key: string; label: string; hint: string }[] = [
  { key: "BOOKING_REQUESTED", label: "Booking requested", hint: "Booking created" },
  { key: "RESERVED", label: "Reserved", hint: "Material allocated" },
  { key: "PROVISIONED", label: "Provisioned", hint: "Material delivered" },
];

export function isMyBooking(b: Booking, username?: string, partnerId?: string | null) {
  return (!!partnerId && b.repId === partnerId) || (!!username && b.bookedBy === username);
}

export default function Bookings() {
  const can = useCan();
  const { session } = useAuth();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const category = params.get("status") ?? "ALL";
  const mine = params.get("mine") === "1";
  const q = params.get("q") ?? "";
  const { data, error, loading } = useAsync(() => api.bookings(), []);
  const me = session?.user;
  const staff = can("CASE_VIEW");

  const set = (k: string, v: string | null) => {
    const next = new URLSearchParams(params);
    if (!v) next.delete(k);
    else next.set(k, v);
    setParams(next, { replace: true });
  };

  const needle = q.trim().toLowerCase();
  const scoped = (data ?? [])
    .filter((b) => !mine || isMyBooking(b, me?.username, me?.partnerId))
    .filter((b) => !needle || [b.bookingNumber, b.hospitalName, b.surgeonName, b.patientName ?? "", b.reference ?? "",
      ...b.reservations.map((r) => r.itemName)].some((s) => s.toLowerCase().includes(needle)));
  const count = (k: string) => scoped.filter((b) => b.status === k).length;
  const visible = scoped.filter((b) => (category === "ALL" ? b.status !== "CANCELLED" : b.status === category));

  return (
    <>
      <div className="topbar">
        <div>
          <h1>Bookings</h1>
          <div className="topbar-sub">Each booking is one surgery. Every item on it is reserved and delivered on its own.</div>
        </div>
        {can("CASE_BOOK") && <Link to="/bookings/new" className="btn primary">New booking</Link>}
      </div>
      <div className="content">
        <div className="spread wrap-row">
          <div className="filter-row">
            <button className={`chip ${category === "ALL" ? "on" : ""}`} onClick={() => set("status", null)}>All</button>
            {BOOKING_CATEGORIES.map((c) => (
              <button key={c.key} className={`chip ${category === c.key ? "on" : ""}`} title={c.hint} onClick={() => set("status", c.key)}>
                {c.label} <span className="chip-count">{count(c.key)}</span>
              </button>
            ))}
            <button className={`chip ${category === "CANCELLED" ? "on" : ""}`} onClick={() => set("status", "CANCELLED")}>Cancelled</button>
            <span style={{ width: 8 }} />
            <button className={`chip ${mine ? "on" : ""}`} onClick={() => set("mine", mine ? null : "1")}>Mine</button>
          </div>
          <input className="search" placeholder="Search booking, patient, hospital, item…" value={q} onChange={(e) => set("q", e.target.value)} />
        </div>
        {error && <ErrorBanner message={error} />}
        <Card flush>
          {loading ? <Loading /> : visible.length === 0 ? <Empty>No bookings here.</Empty> : (
              <table className="bookings-table">
                <thead>
                  <tr>
                    <th>Booking</th>
                    <th>Surgery · Delivery</th>
                    <th>Hospital · Surgeon</th>
                    <th>Patient</th>
                    <th>Items</th>
                    <th>Status</th>
                  </tr>
                </thead>
                <tbody>
                  {visible.map((b) => (
                    <tr key={b.id} className="clickable" onClick={() => navigate(`/bookings/${b.id}`)}>
                      <td>
                        <div className="mono">{b.bookingNumber}</div>
                        {b.reference && <div className="faint ellipsis" title={b.reference}>{b.reference}</div>}
                      </td>
                      <td>
                        <div className="nowrap">{formatDate(b.surgeryDate)}</div>
                        <div className="faint nowrap">Deliver {formatDate(b.deliveryDate)}</div>
                        {b.status !== "CANCELLED" && <Countdown date={b.surgeryDate} status={b.status === "PROVISIONED" ? "SHIPPED" : "BOOKED"} />}
                      </td>
                      <td>
                        <div>{b.hospitalName}</div>
                        <div className="faint">{b.surgeonName}</div>
                      </td>
                      <td className="muted">{b.patientName ?? "—"}</td>
                      <td>
                        <div className="stack">
                          {b.reservations.map((r) => (
                            <span key={r.id} className="item-line">
                              <KindTag kind={r.itemKind} />
                              <span className="ellipsis" title={r.itemName}>{r.quantity > 1 ? `${r.quantity} × ` : ""}{r.itemName}</span>
                              {staff
                                ? <StagePill stage={r.stage} label={r.stageLabel} />
                                : <span className={`dot-status s-${r.repStatus.toLowerCase()}`} title={r.repStatusLabel} />}
                            </span>
                          ))}
                        </div>
                      </td>
                      <td><BookingStatusPill status={b.status} label={b.statusLabel} title={b.statusDescription} /></td>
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
