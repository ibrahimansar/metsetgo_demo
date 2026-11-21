import { Link } from "react-router-dom";
import type { Booking } from "../types";
import { Countdown } from "./CaseCard";
import { BookingStatusPill } from "./ui";

/** A booking as the rep sees it: when, where, for whom, and how far along. */
export default function BookingCard({ b, compact }: { b: Booking; compact?: boolean }) {
  const live = b.reservations.filter((r) => r.status !== "CANCELLED");
  return (
    <Link to={`/bookings/${b.id}`} className={`case-card ${compact ? "compact" : ""}`}>
      <div className="case-card-top">
        <span className="mono case-card-no">{b.bookingNumber}</span>
        <Countdown date={b.surgeryDate} status={b.status === "CANCELLED" ? "CANCELLED" : "BOOKED"} />
      </div>
      <div className="case-card-hospital">{b.hospitalName}</div>
      <div className="faint ellipsis">{b.patientName ?? b.surgeonName}{b.patientName && ` · ${b.surgeonName}`}</div>
      {!compact && (
        <div className="case-card-items">
          {live.slice(0, 3).map((r) => (
            <span key={r.id} className="ellipsis">
              {r.quantity > 1 && <strong>{r.quantity}× </strong>}{r.itemName}
            </span>
          ))}
          {live.length > 3 && <span className="faint">+{live.length - 3} more</span>}
        </div>
      )}
      <div className="case-card-foot">
        <BookingStatusPill status={b.status} label={b.statusLabel} title={b.statusDescription} />
        <span className="faint">{live.length} item{live.length === 1 ? "" : "s"}</span>
      </div>
    </Link>
  );
}
