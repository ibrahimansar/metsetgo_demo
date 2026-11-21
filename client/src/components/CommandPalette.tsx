import { useEffect, useMemo, useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import { api } from "../api";
import { useCan } from "../auth";
import type { Booking, CaseSummary } from "../types";
import { BookingStatusPill, StagePill } from "./ui";

type Entry = { key: string; label: string; hint?: string; to: string; pill?: JSX.Element };

const PAGES: { label: string; to: string; needs: string[] }[] = [
  { label: "Overview", to: "/dashboard", needs: [] },
  { label: "Bookings", to: "/bookings", needs: ["BOOKING_VIEW"] },
  { label: "Reservations", to: "/reservations", needs: ["CASE_VIEW"] },
  { label: "Schedule", to: "/schedule", needs: ["BOOKING_VIEW"] },
  { label: "Bookings & currency settings", to: "/settings", needs: ["SETTINGS_MANAGE"] },
  { label: "New booking", to: "/bookings/new", needs: ["CASE_BOOK"] },
  { label: "On-demand orders", to: "/demands", needs: ["DEMAND_VIEW"] },
  { label: "Pending reservations", to: "/pending", needs: ["PENDING_VIEW"] },
  { label: "Kit instances", to: "/kits", needs: ["KITS_VIEW"] },
  { label: "Notifications", to: "/notifications", needs: [] },
  { label: "Team & roles", to: "/team", needs: ["USERS_MANAGE", "ROLES_MANAGE"] },
  { label: "Your profile", to: "/profile", needs: [] },
];

/** Ctrl/⌘ K: jump to any case or page by typing. */
export default function CommandPalette() {
  const [open, setOpen] = useState(false);
  const [q, setQ] = useState("");
  const [cases, setCases] = useState<CaseSummary[]>([]);
  const [bookings, setBookings] = useState<Booking[]>([]);
  const [index, setIndex] = useState(0);
  const navigate = useNavigate();
  const can = useCan();
  const input = useRef<HTMLInputElement>(null);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        setOpen((o) => !o);
      }
    };
    const onOpen = () => setOpen(true);
    window.addEventListener("keydown", onKey);
    window.addEventListener("medsetgo:search", onOpen);
    return () => {
      window.removeEventListener("keydown", onKey);
      window.removeEventListener("medsetgo:search", onOpen);
    };
  }, []);

  useEffect(() => {
    if (!open) return;
    setQ("");
    setIndex(0);
    setTimeout(() => input.current?.focus(), 0);
    if (can("CASE_VIEW")) api.cases().then(setCases).catch(() => undefined);
    if (can("BOOKING_VIEW")) api.bookings().then(setBookings).catch(() => undefined);
  }, [open]); // eslint-disable-line react-hooks/exhaustive-deps

  const entries: Entry[] = useMemo(() => {
    const n = q.trim().toLowerCase();
    const pages = PAGES.filter((p) => !p.needs.length || can(...p.needs))
      .filter((p) => !n || p.label.toLowerCase().includes(n))
      .map((p) => ({ key: p.to, label: p.label, hint: "page", to: p.to }));
    const bookingMatches = bookings
      .filter((b) => !n || [b.bookingNumber, b.hospitalName, b.surgeonName, b.repName, b.patientName ?? "", b.reference ?? ""].some((s) => s.toLowerCase().includes(n)))
      .slice(0, 5)
      .map((b) => ({ key: b.id, label: `${b.bookingNumber} · ${b.hospitalName}`, hint: `${b.patientName ?? b.surgeonName} · ${b.surgeryDate}`, to: `/bookings/${b.id}`,
        pill: <BookingStatusPill status={b.status} label={b.statusLabel} /> }));
    const matches = [...bookingMatches, ...cases
      .filter((c) => !n || [c.caseNumber, c.hospitalName, c.surgeonName, c.repName].some((s) => s.toLowerCase().includes(n)))
      .slice(0, 5)
      .map((c) => ({ key: c.id, label: `${c.caseNumber} · ${c.items[0]?.itemName ?? c.hospitalName}`, hint: `${c.hospitalName} · ${c.surgeryDate}`, to: `/reservations/${c.id}`,
        pill: <StagePill stage={c.stage} label={c.stageLabel} /> }))];
    return n ? [...matches, ...pages] : [...pages.slice(0, 5), ...matches.slice(0, 5)];
  }, [q, cases, bookings, can]);

  if (!open) return null;
  const go = (e: Entry) => {
    setOpen(false);
    navigate(e.to);
  };

  return (
    <div className="modal-backdrop palette-backdrop" onMouseDown={() => setOpen(false)}>
      <div className="palette" onMouseDown={(e) => e.stopPropagation()} role="dialog" aria-label="Search">
        <input ref={input} value={q} placeholder="Search bookings, reservations, patients, pages…"
          onChange={(e) => { setQ(e.target.value); setIndex(0); }}
          onKeyDown={(e) => {
            if (e.key === "Escape") setOpen(false);
            if (e.key === "ArrowDown") { e.preventDefault(); setIndex((i) => Math.min(entries.length - 1, i + 1)); }
            if (e.key === "ArrowUp") { e.preventDefault(); setIndex((i) => Math.max(0, i - 1)); }
            if (e.key === "Enter" && entries[index]) go(entries[index]);
          }} />
        <div className="palette-list">
          {entries.length === 0 && <div className="empty">No matches.</div>}
          {entries.map((e, i) => (
            <button key={e.key} className={`palette-item ${i === index ? "on" : ""}`} onMouseEnter={() => setIndex(i)} onClick={() => go(e)}>
              <span>
                <span>{e.label}</span>
                {e.hint && <span className="faint"> {e.hint}</span>}
              </span>
              {e.pill}
            </button>
          ))}
        </div>
        <div className="palette-foot faint">↑↓ to move · Enter to open · Esc to close</div>
      </div>
    </div>
  );
}
