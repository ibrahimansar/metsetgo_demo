import { useNavigate, useSearchParams } from "react-router-dom";
import { api } from "../api";
import { useAuth } from "../auth";
import CaseCard from "../components/CaseCard";
import { Card, Empty, ErrorBanner, ItemSummary, Loading, StagePill, formatDate, useAsync } from "../components/ui";
import type { CaseSummary } from "../types";

/** Customer service's seven stages, left to right the way a reservation travels. */
export const BOARD: { key: string; title: string; hint: string }[] = [
  { key: "BOOKED", title: "Booked", hint: "Waiting for material to be allocated" },
  { key: "RESERVED", title: "Reserved", hint: "Material allocated" },
  { key: "PREPARING_SHIPMENT", title: "Preparing shipment", hint: "Being picked and packed" },
  { key: "SHIPPED", title: "Shipped", hint: "On its way or at the hospital" },
  { key: "RETURNED", title: "Returned", hint: "Back at the warehouse" },
  { key: "INSPECTION_IN_PROGRESS", title: "Inspection in progress", hint: "Being counted, or discrepancies open" },
  { key: "COMPLETED", title: "Completed", hint: "Inspected and billed" },
];

export function isMine(c: CaseSummary, username?: string, partnerId?: string | null) {
  return (!!partnerId && c.repId === partnerId) || (!!username && c.bookedBy === username);
}

export default function Cases() {
  const { session } = useAuth();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const view = params.get("view") ?? "board";
  const stage = params.get("stage") ?? "ALL";
  const mine = params.get("mine") === "1";
  const q = params.get("q") ?? "";
  const { data, error, loading } = useAsync(() => api.cases(), []);

  const set = (k: string, v: string | null) => {
    const next = new URLSearchParams(params);
    if (v === null || v === "") next.delete(k);
    else next.set(k, v);
    setParams(next, { replace: true });
  };

  const me = session?.user;
  const needle = q.trim().toLowerCase();
  const filtered = (data ?? [])
    .filter((c) => !mine || isMine(c, me?.username, me?.partnerId))
    .filter((c) => !needle || [c.caseNumber, c.bookingNumber ?? "", c.patientName ?? "", c.hospitalName, c.surgeonName, c.repName, ...c.items.map((i) => i.itemName)]
      .some((s) => s?.toLowerCase().includes(needle)));
  const visible = filtered.filter((c) => view === "board" || (stage === "ALL" ? c.stage !== "CANCELLED" : c.stage === stage));
  const count = (k: string) => filtered.filter((c) => c.stage === k).length;

  return (
    <>
      <div className="topbar">
        <div>
          <h1>Reservations</h1>
          <div className="topbar-sub">One per booked item, each processed on its own from allocation to completion.</div>
        </div>
        <div className="row">
          <div className="segmented" role="group" aria-label="View">
            <button className={view === "board" ? "on" : ""} onClick={() => set("view", "board")}>Board</button>
            <button className={view === "table" ? "on" : ""} onClick={() => set("view", "table")}>Table</button>
          </div>
        </div>
      </div>

      <div className="content">
        <div className="spread wrap-row">
          <div className="filter-row">
            {view === "table" && (
              <>
                <button className={`chip ${stage === "ALL" ? "on" : ""}`} onClick={() => set("stage", null)}>All</button>
                {BOARD.map((g) => (
                  <button key={g.key} className={`chip ${stage === g.key ? "on" : ""}`} title={g.hint} onClick={() => set("stage", g.key)}>
                    {g.title} <span className="chip-count">{count(g.key)}</span>
                  </button>
                ))}
                <button className={`chip ${stage === "CANCELLED" ? "on" : ""}`} onClick={() => set("stage", "CANCELLED")}>Cancelled</button>
                <span style={{ width: 8 }} />
              </>
            )}
            <button className={`chip ${mine ? "on" : ""}`} onClick={() => set("mine", mine ? null : "1")}
              title="Reservations for bookings assigned to you as rep, or that you booked">
              Mine
            </button>
          </div>
          <input className="search" placeholder="Search reservation, booking, hospital, item…" value={q} onChange={(e) => set("q", e.target.value)} />
        </div>

        {error && <ErrorBanner message={error} />}

        {loading ? (
          <Loading />
        ) : view === "board" ? (
          <div className="board">
            {BOARD.map((col) => {
              const cards = visible.filter((c) => c.stage === col.key)
                .sort((a, b) => a.surgeryDate.localeCompare(b.surgeryDate));
              const shown = col.key === "COMPLETED" ? cards.slice(-8).reverse() : cards;
              return (
                <section key={col.key} className={`board-col col-${col.key.toLowerCase()}`}>
                  <header>
                    <span>{col.title}</span>
                    <span className="nav-count">{cards.length}</span>
                  </header>
                  <div className="faint board-hint">{col.hint}</div>
                  <div className="board-cards">
                    {shown.length === 0 ? <div className="board-empty">—</div> : shown.map((c) => (
                      <CaseCard key={c.id} c={c} mine={isMine(c, me?.username, me?.partnerId)} />
                    ))}
                  </div>
                </section>
              );
            })}
          </div>
        ) : (
          <Card flush>
            {visible.length === 0 ? (
              <Empty>No reservations match.</Empty>
            ) : (
              <table>
                <thead>
                  <tr><th>Reservation</th><th>Surgery · Delivery</th><th>Hospital</th><th>Item</th><th>Trays</th><th>Stage</th></tr>
                </thead>
                <tbody>
                  {visible.map((c) => (
                    <tr key={c.id} className="clickable" onClick={() => navigate(`/reservations/${c.id}`)}>
                      <td>
                        <div className="mono">{c.caseNumber}</div>
                        {c.bookingNumber && <div className="mono faint">{c.bookingNumber}</div>}
                      </td>
                      <td>
                        <div className="nowrap">{formatDate(c.surgeryDate)}</div>
                        {c.deliveryDate && <div className="faint nowrap">Deliver {formatDate(c.deliveryDate)}</div>}
                      </td>
                      <td>{c.hospitalName}</td>
                      <td><ItemSummary items={c.items} /></td>
                      <td className="muted">{c.trayCount ? `${c.reservedTrays}/${c.trayCount}` : "—"}</td>
                      <td className="nowrap"><StagePill stage={c.stage} label={c.stageLabel} /></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </Card>
        )}
      </div>
    </>
  );
}
