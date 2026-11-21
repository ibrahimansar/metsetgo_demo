import { useState } from "react";
import type { FormEvent } from "react";
import { Card, ErrorBanner, Loading, useAsync } from "../components/ui";
import { notifyApi } from "./api";

export default function ProfilePage() {
  const profile = useAsync(() => notifyApi.profile(), []);
  const [form, setForm] = useState<{ displayName?: string; email?: string }>({});
  const [pw, setPw] = useState({ currentPassword: "", newPassword: "", confirm: "" });
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  if (profile.error) return <div className="content"><ErrorBanner message={profile.error} /></div>;
  if (!profile.data) return <Loading />;
  const p = profile.data;

  async function save(e: FormEvent, body: Record<string, string | undefined>, done: string) {
    e.preventDefault();
    setError(null);
    setMessage(null);
    try {
      await notifyApi.saveProfile(body);
      setMessage(done);
      setPw({ currentPassword: "", newPassword: "", confirm: "" });
      profile.reload();
    } catch (err) {
      setError((err as Error).message);
    }
  }

  return (
    <>
      <div className="topbar">
        <div>
          <h1>Your profile</h1>
          <div className="topbar-sub"><span className="mono">{p.username}</span>{p.tenantName && <> · {p.tenantName}</>}</div>
        </div>
      </div>
      <div className="content">
        {message && <div className="banner info">{message}</div>}
        {error && <ErrorBanner message={error} />}
        <div className="two-col">
          <div className="stack-lg">
            <Card title="Details" subtitle="Your email is where notifications you chose to receive by email are sent.">
              <form className="form-grid" onSubmit={(e) => save(e, { displayName: form.displayName, email: form.email }, "Details saved.")}>
                <div className="field"><label>Display name</label>
                  <input value={form.displayName ?? p.displayName} onChange={(e) => setForm({ ...form, displayName: e.target.value })} /></div>
                <div className="field"><label>Email</label>
                  <input type="email" value={form.email ?? p.email ?? ""} onChange={(e) => setForm({ ...form, email: e.target.value })} /></div>
                <div className="btn-row span-2"><button className="btn primary" type="submit">Save details</button></div>
              </form>
            </Card>
            <Card title="Change password">
              <form className="form-grid" onSubmit={(e) => {
                if (pw.newPassword !== pw.confirm) { e.preventDefault(); setError("The new passwords do not match"); return; }
                save(e, { currentPassword: pw.currentPassword, newPassword: pw.newPassword }, "Password changed.");
              }}>
                <div className="field span-2"><label>Current password</label>
                  <input type="password" autoComplete="current-password" value={pw.currentPassword} onChange={(e) => setPw({ ...pw, currentPassword: e.target.value })} required /></div>
                <div className="field"><label>New password</label>
                  <input type="password" autoComplete="new-password" value={pw.newPassword} onChange={(e) => setPw({ ...pw, newPassword: e.target.value })} required minLength={6} /></div>
                <div className="field"><label>Repeat new password</label>
                  <input type="password" autoComplete="new-password" value={pw.confirm} onChange={(e) => setPw({ ...pw, confirm: e.target.value })} required /></div>
                <div className="btn-row span-2"><button className="btn" type="submit">Change password</button></div>
              </form>
            </Card>
          </div>
          <Card title="What you can do" subtitle="Set by your administrator.">
            <div className="stack-lg">
              <div className="row wrap">{p.roles.length ? p.roles.map((r) => <span key={r} className="pill accent">{r}</span>) : <span className="faint">Platform administrator</span>}</div>
              {p.partnerId && <div className="faint">Cases assigned to sales rep <span className="mono">{p.partnerId}</span> are yours.</div>}
              <ul className="perm-list">
                {p.permissions.map((x) => <li key={x}>{x.toLowerCase().replace(/_/g, " ")}</li>)}
              </ul>
            </div>
          </Card>
        </div>
      </div>
    </>
  );
}
