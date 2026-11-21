import { Link } from "react-router-dom";
import { useAuth, useCan } from "../auth";
import type { CaseSummary, Dashboard } from "../types";
import CaseCard, { daysUntil } from "./CaseCard";
import { isMine } from "../pages/Cases";

type Task = { key: string; label: string; hint: string; count: number; urgent: number; to: string };

/**
 * What this person should do next, from their role: a warehouse operator sees
 * bookings to reserve and sets to build; finance sees what to invoice; a rep
 * sees their own surgeries coming up.
 */
export default function Attention({ cases, dashboard }: { cases: CaseSummary[]; dashboard: Dashboard }) {
  const can = useCan();
  const { session } = useAuth();
  const me = session?.user;
  const by = (...s: string[]) => cases.filter((c) => s.includes(c.status));
  const urgent = (list: CaseSummary[]) => list.filter((c) => daysUntil(c.surgeryDate) <= 2).length;

  const tasks: Task[] = [];
  const add = (perm: string, key: string, label: string, hint: string, list: CaseSummary[], to = "/reservations") => {
    if (can(perm) && list.length) tasks.push({ key, label, hint, count: list.length, urgent: urgent(list), to });
  };
  add("CASE_RESERVE", "reserve", "Reservations to allocate", "Booked, material not yet allocated", by("BOOKED"), "/reservations?view=table&stage=BOOKED");
  add("SET_BUILD", "build", "Shipments to prepare", "Reserved or being picked", by("RESERVED", "IN_SET_BUILD"), "/reservations?view=table&stage=RESERVED");
  add("DISPATCH", "dispatch", "Ready to ship", "Packed and waiting for the carrier", by("READY_FOR_DISPATCH"), "/reservations?view=table&stage=PREPARING_SHIPMENT");
  add("DISPATCH", "deliver", "Delivery to confirm", "Shipped, not yet at the hospital", by("DISPATCHED"), "/reservations?view=table&stage=SHIPPED");
  add("RETURN_INSPECT", "inspect", "Returns to inspect", "Back at the warehouse", by("RETURNED", "IN_INSPECTION"), "/reservations?view=table&stage=RETURNED");
  add("INVOICE", "invoice", "To complete", "Inspected, consumed implants to bill", by("INSPECTED"), "/reservations?view=table&stage=INSPECTION_IN_PROGRESS");
  if (can("DEMAND_FULFIL") && dashboard.openDemands) {
    tasks.push({ key: "demand", label: "On-demand orders", hint: "Items bookings were short of", count: dashboard.openDemands, urgent: 0, to: "/demands" });
  }
  if (can("PENDING_RESOLVE") && dashboard.openPendingReservations) {
    tasks.push({ key: "pending", label: "Discrepancies to settle", hint: "Missing or damaged on return", count: dashboard.openPendingReservations, urgent: 0, to: "/pending" });
  }

  const mine = cases
    .filter((c) => isMine(c, me?.username, me?.partnerId))
    .filter((c) => !["CANCELLED", "CLOSED", "INVOICED"].includes(c.status))
    .filter((c) => daysUntil(c.surgeryDate) >= 0)
    .sort((a, b) => a.surgeryDate.localeCompare(b.surgeryDate))
    .slice(0, 6);

  if (!tasks.length && !mine.length) return null;
  return (
    <div className="stack-lg">
      {tasks.length > 0 && (
        <div>
          <h2 className="section-title">Needs your attention</h2>
          <div className="task-grid">
            {tasks.map((t) => (
              <Link key={t.key} to={t.to} className={`task ${t.urgent ? "urgent" : ""}`}>
                <span className="task-count">{t.count}</span>
                <span className="task-text">
                  <strong>{t.label}</strong>
                  <span className="faint">{t.hint}</span>
                  {t.urgent > 0 && <span className="task-urgent">{t.urgent} with surgery within 2 days</span>}
                </span>
              </Link>
            ))}
          </div>
        </div>
      )}
      {mine.length > 0 && (
        <div>
          <div className="spread">
            <h2 className="section-title">Your upcoming surgeries</h2>
            <Link to="/reservations?mine=1" className="link">All my reservations</Link>
          </div>
          <div className="card-row">{mine.map((c) => <CaseCard key={c.id} c={c} mine />)}</div>
        </div>
      )}
    </div>
  );
}
