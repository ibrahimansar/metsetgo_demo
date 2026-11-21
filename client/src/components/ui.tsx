import { useCallback, useEffect, useState } from "react";
import type { ReactNode } from "react";
import type { CaseStatus } from "../types";

/** Small async helper so every page gets loading, error and refetch for free. */
export function useAsync<T>(loader: () => Promise<T>, deps: unknown[] = []) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  const run = useCallback(() => {
    setLoading(true);
    loader()
      .then((result) => {
        setData(result);
        setError(null);
      })
      .catch((e: Error) => setError(e.message))
      .finally(() => setLoading(false));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps);

  useEffect(run, [run]);

  return { data, error, loading, reload: run };
}

export function Card({
  title,
  subtitle,
  actions,
  children,
  flush,
  scroll = true,
}: {
  title?: ReactNode;
  subtitle?: ReactNode;
  actions?: ReactNode;
  children: ReactNode;
  flush?: boolean;
  /** Flush cards scroll sideways when a wide table does not fit. Off for cards holding pop-ups. */
  scroll?: boolean;
}) {
  return (
    <section className="card">
      {(title || actions) && (
        <header className="card-head">
          <div>
            <h2>{title}</h2>
            {subtitle && <div className="card-head-sub">{subtitle}</div>}
          </div>
          {actions}
        </header>
      )}
      <div className={flush ? "card-body flush" : "card-body"}>
        {flush && scroll ? <div className="table-scroll">{children}</div> : children}
      </div>
    </section>
  );
}

const STATUS_TONE: Record<CaseStatus, string> = {
  BOOKED: "info",
  RESERVED: "info",
  IN_SET_BUILD: "accent",
  READY_FOR_DISPATCH: "accent",
  DISPATCHED: "accent",
  AT_HOSPITAL: "warn",
  RETURNED: "warn",
  IN_INSPECTION: "warn",
  PENDING_RESOLUTION: "danger",
  INSPECTED: "ok",
  INVOICED: "ok",
  CLOSED: "",
  CANCELLED: "",
};

export const humanise = (value: string) =>
  value
    .toLowerCase()
    .split("_")
    .map((w) => w.charAt(0).toUpperCase() + w.slice(1))
    .join(" ");

export function StatusPill({ status }: { status: CaseStatus | string }) {
  const tone = STATUS_TONE[status as CaseStatus] ?? "";
  return (
    <span className={`pill ${tone}`}>
      <span className="pill-dot" />
      {humanise(status)}
    </span>
  );
}

export function Loading() {
  return <div className="loading">Loading…</div>;
}

export function ErrorBanner({ message }: { message: string }) {
  return <div className="banner error">{message}</div>;
}

export function Empty({ children }: { children: ReactNode }) {
  return <div className="empty">{children}</div>;
}

/**
 * What was ordered, as the person who booked it would read it back: names and
 * counts only. Internal ids belong on the warehouse screens, not here.
 */
export function ItemSummary({
  items,
}: {
  items: { itemType: string; itemName: string; quantity: number; itemKind?: string }[];
}) {
  if (items.length === 0) return <span className="faint">nothing ordered</span>;
  return (
    <div className="stack">
      {items.map((i, index) => (
        <span key={`${i.itemName}-${index}`} className="item-line">
          <KindTag kind={i.itemKind ?? (i.itemType === "KIT" ? "KIT" : "MATERIAL")} />
          <span className="ellipsis" title={i.itemName}>
            {i.quantity > 1 && <strong>{i.quantity} × </strong>}
            {i.itemName}
          </span>
        </span>
      ))}
    </div>
  );
}

export function Meta({ label, value }: { label: string; value: ReactNode }) {
  return (
    <div className="meta-item">
      <div>{label}</div>
      <div>{value ?? "—"}</div>
    </div>
  );
}

export const formatDate = (iso: string | null) =>
  iso ? new Date(iso).toLocaleDateString(undefined, { day: "2-digit", month: "short", year: "numeric" }) : "—";

export const formatDateTime = (iso: string) =>
  new Date(iso).toLocaleString(undefined, {
    day: "2-digit",
    month: "short",
    hour: "2-digit",
    minute: "2-digit",
  });

/**
 * How this customer writes money, set once from /api/config after sign-in.
 * Amounts are always formatted in the customer's locale, in the currency the
 * amount is actually in.
 */
let money = { currency: "INR", locale: "en-IN", showOriginal: true };

export function setMoney(next: { currency: string; locale: string; showOriginal: boolean }) {
  money = next;
}

export function moneySettings() {
  return money;
}

export const formatMoney = (value: number, currency?: string | null) => {
  try {
    return new Intl.NumberFormat(money.locale, { style: "currency", currency: currency || money.currency }).format(value);
  } catch {
    return `${(currency || money.currency)} ${value}`;
  }
};

/* ------------------------------------------------- bookings and reservations */

const STAGE_TONE: Record<string, string> = {
  BOOKED: "info",
  RESERVED: "info",
  PREPARING_SHIPMENT: "accent",
  SHIPPED: "warn",
  RETURNED: "warn",
  INSPECTION_IN_PROGRESS: "danger",
  COMPLETED: "ok",
  CANCELLED: "",
};

/** A reservation's status, in customer service's words. */
export function StagePill({ stage, label }: { stage: string; label: string }) {
  return (
    <span className={`pill ${STAGE_TONE[stage] ?? ""}`}>
      <span className="pill-dot" />
      {label}
    </span>
  );
}

const BOOKING_TONE: Record<string, string> = {
  BOOKING_REQUESTED: "info",
  RESERVED: "accent",
  PROVISIONED: "ok",
  CANCELLED: "",
};

/** A booking's status, in the sales rep's words. */
export function BookingStatusPill({ status, label, title }: { status: string; label: string; title?: string }) {
  return (
    <span className={`pill ${BOOKING_TONE[status] ?? ""}`} title={title}>
      <span className="pill-dot" />
      {label}
    </span>
  );
}

export const KIND_LABEL: Record<string, string> = { KIT: "Kit", IMPLANT: "Implant", INSTRUMENT: "Instrument", MATERIAL: "Material" };

export function KindTag({ kind }: { kind: string }) {
  return <span className={`kind kind-${kind.toLowerCase()}`}>{KIND_LABEL[kind] ?? kind}</span>;
}
