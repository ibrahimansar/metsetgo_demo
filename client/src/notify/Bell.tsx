import { useEffect, useRef, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { CATEGORY_ICON, notifyApi, type Inbox, type NotificationItem } from "./api";
import { readSession } from "../session";

export function ago(iso: string): string {
  const s = Math.round((Date.now() - new Date(iso).getTime()) / 1000);
  if (s < 60) return "just now";
  if (s < 3600) return `${Math.round(s / 60)} min ago`;
  if (s < 86400) return `${Math.round(s / 3600)} h ago`;
  return `${Math.round(s / 86400)} d ago`;
}

export function NotificationRow({ n, onOpen }: { n: NotificationItem; onOpen: (n: NotificationItem) => void }) {
  return (
    <button className={`notif ${n.read ? "" : "unread"} sev-${n.severity.toLowerCase()}`} onClick={() => onOpen(n)}>
      <span className="notif-icon" aria-hidden>{CATEGORY_ICON[n.category] ?? "•"}</span>
      <span className="notif-text">
        <span className="notif-title">{n.title}</span>
        <span className="notif-body">{n.body}</span>
        <span className="notif-meta">
          {ago(n.createdAt)}
          {n.actor && n.actor !== "seed" && n.actor !== "reminders" && <> · by {n.actor}</>}
        </span>
      </span>
      {!n.read && <span className="notif-dot" aria-label="unread" />}
    </button>
  );
}

/** The bell in the sidebar: unread count, the latest few, and a way to the rest. Polls every 20 seconds. */
export default function Bell() {
  const [inbox, setInbox] = useState<Inbox | null>(null);
  const [open, setOpen] = useState(false);
  const ref = useRef<HTMLDivElement>(null);
  const navigate = useNavigate();
  const admin = readSession()?.user.role === "ADMIN";

  const load = () => notifyApi.inbox(false, 8).then(setInbox).catch(() => undefined);

  useEffect(() => {
    load();
    const timer = setInterval(load, 20000);
    window.addEventListener("focus", load);
    return () => {
      clearInterval(timer);
      window.removeEventListener("focus", load);
    };
  }, []);

  useEffect(() => {
    if (!open) return;
    const close = (e: MouseEvent) => {
      if (ref.current && !ref.current.contains(e.target as Node)) setOpen(false);
    };
    const esc = (e: KeyboardEvent) => e.key === "Escape" && setOpen(false);
    document.addEventListener("mousedown", close);
    document.addEventListener("keydown", esc);
    return () => {
      document.removeEventListener("mousedown", close);
      document.removeEventListener("keydown", esc);
    };
  }, [open]);

  async function openItem(n: NotificationItem) {
    setOpen(false);
    if (!n.read) await notifyApi.read(n.id).catch(() => undefined);
    load();
    if (n.link) navigate(n.link);
  }

  const unread = inbox?.unread ?? 0;
  return (
    <div className="bell" ref={ref}>
      <button className={`bell-btn ${unread ? "has" : ""}`} onClick={() => { setOpen(!open); if (!open) load(); }}
        aria-label={`Notifications, ${unread} unread`} title="Notifications">
        <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden>
          <path d="M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9" />
          <path d="M13.73 21a2 2 0 0 1-3.46 0" />
        </svg>
        {unread > 0 && <span className="bell-count">{unread > 99 ? "99+" : unread}</span>}
      </button>
      {open && (
        <div className="bell-panel" role="dialog" aria-label="Notifications">
          <div className="bell-head">
            <strong>Notifications</strong>
            {unread > 0 && (
              <button className="link-btn dark" onClick={async () => { await notifyApi.readAll(); load(); }}>Mark all read</button>
            )}
          </div>
          <div className="bell-list">
            {(inbox?.items ?? []).length === 0 ? (
              <div className="empty">You're all caught up.</div>
            ) : (
              inbox!.items.map((n) => <NotificationRow key={n.id} n={n} onOpen={openItem} />)
            )}
          </div>
          <Link className="bell-foot" to={admin ? "/admin/notifications" : "/notifications"} onClick={() => setOpen(false)}>
            See all and notification settings
          </Link>
        </div>
      )}
    </div>
  );
}
