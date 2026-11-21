import { useMemo, useState } from "react";
import { useNavigate } from "react-router-dom";
import { Card, ErrorBanner, Loading, useAsync } from "../components/ui";
import { CATEGORY_ICON, notifyApi, type NotificationItem, type Preference } from "./api";
import { NotificationRow } from "./Bell";

function dayLabel(iso: string) {
  const d = new Date(iso);
  const today = new Date();
  const y = new Date();
  y.setDate(today.getDate() - 1);
  if (d.toDateString() === today.toDateString()) return "Today";
  if (d.toDateString() === y.toDateString()) return "Yesterday";
  return d.toLocaleDateString(undefined, { weekday: "long", day: "numeric", month: "short" });
}

export default function NotificationsPage() {
  const [tab, setTab] = useState<"inbox" | "settings">("inbox");
  return (
    <>
      <div className="topbar">
        <div>
          <h1>Notifications</h1>
          <div className="topbar-sub">What happened on the cases you work on, and how you want to hear about it.</div>
        </div>
      </div>
      <div className="content">
        <div className="tabs">
          <button className={`tab ${tab === "inbox" ? "on" : ""}`} onClick={() => setTab("inbox")}>Inbox</button>
          <button className={`tab ${tab === "settings" ? "on" : ""}`} onClick={() => setTab("settings")}>Settings</button>
        </div>
        {tab === "inbox" ? <InboxView /> : <Settings />}
      </div>
    </>
  );
}

function InboxView() {
  const [unreadOnly, setUnreadOnly] = useState(false);
  const [category, setCategory] = useState<string | null>(null);
  const inbox = useAsync(() => notifyApi.inbox(unreadOnly, 200), [unreadOnly]);
  const navigate = useNavigate();

  const items = (inbox.data?.items ?? []).filter((n) => !category || n.category === category);
  const categories = useMemo(() => Array.from(new Set((inbox.data?.items ?? []).map((n) => n.category))), [inbox.data]);
  const groups = items.reduce<Record<string, NotificationItem[]>>((acc, n) => {
    (acc[dayLabel(n.createdAt)] ??= []).push(n);
    return acc;
  }, {});

  async function open(n: NotificationItem) {
    if (!n.read) await notifyApi.read(n.id).catch(() => undefined);
    if (n.link) navigate(n.link);
    else inbox.reload();
  }

  return (
    <>
      {inbox.error && <ErrorBanner message={inbox.error} />}
      <div className="spread">
        <div className="filter-row">
          <button className={`chip ${!unreadOnly ? "on" : ""}`} onClick={() => setUnreadOnly(false)}>All</button>
          <button className={`chip ${unreadOnly ? "on" : ""}`} onClick={() => setUnreadOnly(true)}>Unread {inbox.data ? `(${inbox.data.unread})` : ""}</button>
          <span style={{ width: 12 }} />
          {categories.map((c) => (
            <button key={c} className={`chip ${category === c ? "on" : ""}`} onClick={() => setCategory(category === c ? null : c)}>
              {CATEGORY_ICON[c]} {c.charAt(0) + c.slice(1).toLowerCase().replace("_", " ")}
            </button>
          ))}
        </div>
        <button className="btn" disabled={!inbox.data?.unread} onClick={async () => { await notifyApi.readAll(); inbox.reload(); }}>
          Mark all read
        </button>
      </div>
      {inbox.loading && !inbox.data ? (
        <Loading />
      ) : items.length === 0 ? (
        <Card><div className="empty">Nothing here.</div></Card>
      ) : (
        Object.entries(groups).map(([day, list]) => (
          <Card key={day} title={day} flush>
            <div className="notif-list">{list.map((n) => <NotificationRow key={n.id} n={n} onOpen={open} />)}</div>
          </Card>
        ))
      )}
    </>
  );
}

function Settings() {
  const prefs = useAsync(() => notifyApi.preferences(), []);
  const [draft, setDraft] = useState<Preference[] | null>(null);
  const [saved, setSaved] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const rows = draft ?? prefs.data ?? [];

  function set(category: string, key: "inApp" | "email", value: boolean) {
    setDraft(rows.map((p) => (p.category === category ? { ...p, [key]: value } : p)));
    setSaved(false);
  }

  async function save() {
    try {
      const result = await notifyApi.savePreferences(rows.map((p) => ({ category: p.category, inApp: p.inApp, email: p.email })));
      setDraft(null);
      prefs.reload();
      setSaved(true);
      void result;
    } catch (e) {
      setError((e as Error).message);
    }
  }

  if (prefs.loading && !prefs.data) return <Loading />;
  return (
    <Card title="How you hear about things"
      subtitle="Who gets what follows their role; here you choose the channel. Critical alerts — a surgery at risk — always show in the app."
      flush>
      {error && <ErrorBanner message={error} />}
      <table>
        <thead>
          <tr><th>Category</th><th className="center">In app</th><th className="center">Email</th></tr>
        </thead>
        <tbody>
          {rows.map((p) => (
            <tr key={p.category}>
              <td>
                <div style={{ fontWeight: 500 }}>{CATEGORY_ICON[p.category]} {p.label}</div>
                <div className="faint">{p.description}</div>
              </td>
              <td className="center"><Toggle on={p.inApp} label={`${p.label} in app`} onChange={(v) => set(p.category, "inApp", v)} /></td>
              <td className="center"><Toggle on={p.email} label={`${p.label} by email`} onChange={(v) => set(p.category, "email", v)} /></td>
            </tr>
          ))}
        </tbody>
      </table>
      <div className="card-foot btn-row">
        <button className="btn primary" disabled={!draft} onClick={save}>Save settings</button>
        {saved && <span className="pill ok">Saved</span>}
        <button className="btn" disabled={!rows.length} onClick={() => setDraft(rows.map((p) => ({ ...p, inApp: p.defaultInApp, email: p.defaultEmail })))}>
          Restore defaults
        </button>
      </div>
    </Card>
  );
}

export function Toggle({ on, onChange, label }: { on: boolean; onChange: (v: boolean) => void; label: string }) {
  return (
    <button role="switch" aria-checked={on} aria-label={label} className={`toggle ${on ? "on" : ""}`} onClick={() => onChange(!on)}>
      <span />
    </button>
  );
}
