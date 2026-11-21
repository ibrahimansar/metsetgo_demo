import { useState } from "react";
import type { FormEvent } from "react";
import { useNavigate } from "react-router-dom";
import { useAuth } from "../auth";

/** Dummy accounts seeded on every boot. Shown on purpose: this is a demo build. */
const DEMO_ACCOUNTS = [
  { username: "acme.user", password: "acme123", who: "Acme Orthopaedics GmbH · Administrator", what: "Everything, on SAP via the configured API" },
  { username: "acme.rep", password: "acme123", who: "Acme · Sales rep", what: "Places bookings and follows them: requested, reserved, provisioned" },
  { username: "acme.cs", password: "acme123", who: "Acme · Customer service", what: "Works each reservation: allocate, ship, inspect, complete" },
  { username: "demo.user", password: "demo123", who: "Demo Medical Devices · Administrator", what: "Runs on bundled demo data" },
  { username: "demo.rep", password: "demo123", who: "Demo · Sales rep", what: "Bookings only" },
  { username: "demo.cs", password: "demo123", who: "Demo · Customer service", what: "Bookings and reservations" },
  { username: "zenith.user", password: "zenith123", who: "Zenith Surgical Inc. · Administrator", what: "Not yet integrated" },
  { username: "admin", password: "admin123", who: "Platform administrator", what: "Admin console · customers and integrations" },
];

export default function Login() {
  const { signIn } = useAuth();
  const navigate = useNavigate();
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const session = await signIn(username, password);
      navigate(session.user.role === "ADMIN" ? "/admin" : "/dashboard", { replace: true });
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="login-page">
      <div className="login-panel">
        <div className="brand login-brand">
          <div className="brand-mark">MG</div>
          <div>
            <div className="brand-name dark">MedsetGo</div>
            <div className="brand-sub">Surgical kit logistics</div>
          </div>
        </div>

        <form className="card login-card" onSubmit={submit}>
          <h1>Sign in</h1>
          <div className="field">
            <label htmlFor="username">Username</label>
            <input id="username" autoComplete="username" value={username} onChange={(e) => setUsername(e.target.value)} autoFocus />
          </div>
          <div className="field">
            <label htmlFor="password">Password</label>
            <input id="password" type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} />
          </div>
          {error && <div className="banner error">{error}</div>}
          <button className="btn primary" type="submit" disabled={busy || !username || !password}>
            {busy ? "Signing in…" : "Sign in"}
          </button>
        </form>

        <div className="demo-accounts">
          <div className="nav-label dark">Demo accounts — click to fill</div>
          {DEMO_ACCOUNTS.map((a) => (
            <button
              key={a.username}
              type="button"
              className="demo-account"
              onClick={() => {
                setUsername(a.username);
                setPassword(a.password);
                setError(null);
              }}
            >
              <span>
                <strong>{a.who}</strong>
                <span className="faint">{a.what}</span>
              </span>
              <span className="mono muted">
                {a.username} / {a.password}
              </span>
            </button>
          ))}
        </div>
      </div>
    </div>
  );
}
