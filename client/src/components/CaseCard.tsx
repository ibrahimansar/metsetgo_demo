import { Link } from "react-router-dom";
import type { CaseSummary } from "../types";
import { KindTag, StagePill } from "./ui";

export function daysUntil(date: string): number {
  const d = new Date(`${date}T00:00:00`);
  const today = new Date();
  today.setHours(0, 0, 0, 0);
  return Math.round((d.getTime() - today.getTime()) / 86_400_000);
}

const DONE = ["INVOICED", "CLOSED", "CANCELLED", "INSPECTED"];

export function Countdown({ date, status }: { date: string; status: string }) {
  const days = daysUntil(date);
  if (DONE.includes(status) || ["RETURNED", "IN_INSPECTION", "PENDING_RESOLUTION"].includes(status)) {
    return <span className="countdown done">{new Date(`${date}T00:00:00`).toLocaleDateString(undefined, { day: "numeric", month: "short" })}</span>;
  }
  const label = days < 0 ? `${-days}d ago` : days === 0 ? "Today" : days === 1 ? "Tomorrow" : `in ${days}d`;
  const tone = days <= 1 ? "hot" : days <= 3 ? "warm" : "";
  return <span className={`countdown ${tone}`}>{label}</span>;
}

function initials(name: string) {
  return name.split(/\s+/).filter((w) => /^[A-Za-z]/.test(w) && !/^(dr|prof)\.?$/i.test(w)).slice(0, 2).map((w) => w[0]).join("").toUpperCase();
}

/**
 * A booking as a card: when, where, what was ordered, and how far its trays
 * have got. The thing a rep glances at, and the warehouse works down.
 */
export default function CaseCard({ c, mine, compact }: { c: CaseSummary; mine?: boolean; compact?: boolean }) {
  const trayDots = Array.from({ length: c.trayCount }, (_, i) => i < c.reservedTrays);
  return (
    <Link to={`/reservations/${c.id}`} className={`case-card ${mine ? "mine" : ""} ${compact ? "compact" : ""}`}>
      <div className="case-card-top">
        <span className="mono case-card-no">{c.caseNumber}</span>
        <Countdown date={c.surgeryDate} status={c.status} />
      </div>
      <div className="case-card-hospital">{c.hospitalName}</div>
      <div className="faint">
        {c.bookingNumber && <span className="mono">{c.bookingNumber}</span>}
        {c.patientName && <> · {c.patientName}</>}
        {!c.bookingNumber && c.surgeonName}
      </div>
      {!compact && (
        <div className="case-card-items">
          {c.items.slice(0, 3).map((i, k) => (
            <span key={k} className="item-line">
              <KindTag kind={i.itemKind ?? (i.itemType === "KIT" ? "KIT" : "MATERIAL")} />
              <span className="ellipsis" title={i.itemName}>{i.quantity > 1 && <strong>{i.quantity}× </strong>}{i.itemName}</span>
            </span>
          ))}
          {c.items.length > 3 && <span className="faint">+{c.items.length - 3} more</span>}
        </div>
      )}
      <div className="case-card-foot">
        <span className="row" title={c.trayCount ? `${c.reservedTrays} of ${c.trayCount} tray(s) reserved` : "No trays: loose materials only"}>
          {trayDots.map((on, i) => <span key={i} className={`tray-dot ${on ? "on" : ""}`} />)}
          {c.trayCount === 0 && <span className="faint">no trays</span>}
        </span>
        {c.openDemands > 0 && <span className="pill warn" title="Items the warehouse still has to make ready">{c.openDemands} short</span>}
        <span className="avatar sm" title={`Rep: ${c.repName}`}>{initials(c.repName)}</span>
      </div>
      {compact && <div style={{ marginTop: 6 }}><StagePill stage={c.stage} label={c.stageLabel} /></div>}
    </Link>
  );
}
