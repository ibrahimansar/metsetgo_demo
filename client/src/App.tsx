import { useEffect } from "react";
import type { ReactNode } from "react";
import { Link, NavLink, Navigate, Route, Routes, useLocation, useParams } from "react-router-dom";
import { setMoney, useAsync } from "./components/ui";
import { api } from "./api";
import { useAuth, useCan } from "./auth";
import type { Role } from "./session";
import Login from "./pages/Login";
import Dashboard from "./pages/Dashboard";
import Cases from "./pages/Cases";
import CaseDetail from "./pages/CaseDetail";
import NewBooking from "./pages/NewBooking";
import PendingReservations from "./pages/PendingReservations";
import Demands from "./pages/Demands";
import Kits from "./pages/Kits";
import Integration from "./pages/Integration";
import AdminApp from "./admin/AdminApp";
import Team from "./pages/Team";
import Schedule from "./pages/Schedule";
import Bell from "./notify/Bell";
import NotificationsPage from "./notify/NotificationsPage";
import ProfilePage from "./notify/ProfilePage";
import CommandPalette from "./components/CommandPalette";
import { AuditPage, SettingsPage } from "./pages/Settings";
import Bookings from "./pages/Bookings";
import BookingDetail from "./pages/BookingDetail";

export function SidebarUser() {
  const { session, signOut } = useAuth();
  if (!session) return null;
  const { user } = session;
  const profile = user.role === "ADMIN" ? "/admin/profile" : "/profile";
  return (
    <div className="sidebar-user">
      <Link to={profile} className="avatar" title="Your profile">{initials(user.displayName)}</Link>
      <Link to={profile} className="sidebar-user-text">
        <div className="sidebar-user-name">{user.displayName}</div>
        <div className="sidebar-user-org" title={user.roles?.join(", ")}>
          {user.role === "ADMIN" ? "Platform admin" : user.roles?.join(", ") || user.tenantName}
        </div>
      </Link>
      <button className="link-btn" onClick={() => signOut()} title="Sign out">
        Sign out
      </button>
    </div>
  );
}

function initials(name: string) {
  return name
    .split(/\s+/)
    .filter((w) => /^[A-Za-z]/.test(w) && !/^(dr|prof)\.?$/i.test(w))
    .slice(0, 2)
    .map((w) => w[0].toUpperCase())
    .join("");
}

function Sidebar() {
  // The sidebar never unmounts, so without a poll the badges would still show
  // what was true when the tab was opened.
  const { data, reload } = useAsync(() => api.dashboard(), []);
  const { session } = useAuth();
  const can = useCan();

  useEffect(() => {
    const timer = setInterval(reload, 15000);
    return () => clearInterval(timer);
  }, [reload]);

  return (
    <aside className="sidebar">
      <div className="brand">
        <div className="brand-mark">MG</div>
        <div className="brand-text">
          <div className="brand-name">MedsetGo</div>
          <div className="brand-sub">{session?.user.tenantName ?? "Surgical kit logistics"}</div>
        </div>
        <Bell />
      </div>
      <button className="sidebar-search" onClick={() => window.dispatchEvent(new Event("medsetgo:search"))}>
        <span>Search…</span><kbd>⌘K</kbd>
      </button>

      <nav className="nav">
        <div className="nav-label">Operations</div>
        <NavLink to="/dashboard" className="nav-item">Overview</NavLink>
        {can("BOOKING_VIEW") && <NavLink to="/bookings" end className="nav-item">Bookings</NavLink>}
        {can("CASE_VIEW") && (
          <NavLink to="/reservations" className="nav-item">
            Reservations
            {data && <span className="nav-count">{data.totalCases}</span>}
          </NavLink>
        )}
        {can("CASE_BOOK") && <NavLink to="/bookings/new" className="nav-item">New booking</NavLink>}
        {can("BOOKING_VIEW") && <NavLink to="/schedule" className="nav-item">Schedule</NavLink>}
        {can("DEMAND_VIEW") && (
          <NavLink to="/demands" className="nav-item">
            On-demand orders
            {data && data.openDemands > 0 && <span className="nav-count alert">{data.openDemands}</span>}
          </NavLink>
        )}
        {can("PENDING_VIEW") && (
          <NavLink to="/pending" className="nav-item">
            Pending reservations
            {data && data.openPendingReservations > 0 && (
              <span className="nav-count alert">{data.openPendingReservations}</span>
            )}
          </NavLink>
        )}

        {can("KITS_VIEW") && (
          <>
            <div className="nav-label">Inventory</div>
            <NavLink to="/kits" className="nav-item">
              Kit instances
              {data && <span className="nav-count">{data.totalKits}</span>}
            </NavLink>
          </>
        )}

        {can("USERS_MANAGE", "ROLES_MANAGE", "SETTINGS_MANAGE", "DATA_SOURCES_VIEW") && <div className="nav-label">Settings</div>}
        {can("USERS_MANAGE", "ROLES_MANAGE") && <NavLink to="/team" className="nav-item">Team &amp; roles</NavLink>}
        {can("SETTINGS_MANAGE") && <NavLink to="/settings" className="nav-item">Bookings &amp; currency</NavLink>}
        {can("USERS_MANAGE", "ROLES_MANAGE", "SETTINGS_MANAGE") && <NavLink to="/audit" className="nav-item">Audit log</NavLink>}
        {can("DATA_SOURCES_VIEW") && <NavLink to="/integration" className="nav-item">Data sources</NavLink>}
      </nav>

      <SidebarUser />
    </aside>
  );
}

/** Signed in with the right role, or off to login / to the other side of the product. */
function RequireRole({ role, children }: { role: Role; children: ReactNode }) {
  const { session } = useAuth();
  const location = useLocation();
  if (!session) return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  if (session.user.role !== role) {
    return <Navigate to={session.user.role === "ADMIN" ? "/admin" : "/dashboard"} replace />;
  }
  return <>{children}</>;
}

/** Old /cases/:id links (from earlier notifications) still land on the reservation. */
function CaseRedirect() {
  const { id } = useParams();
  return <Navigate to={`/reservations/${id}`} replace />;
}

/** A page the user's roles do not cover: say so, rather than showing a wall of 403s. */
function Allowed({ any, children }: { any: string[]; children: ReactNode }) {
  const can = useCan();
  if (can(...any)) return <>{children}</>;
  return (
    <div className="content">
      <div className="banner warn">
        <div>
          <strong>Your role does not include this page.</strong>
          <div style={{ marginTop: 4 }}>Ask your administrator if you need access.</div>
        </div>
      </div>
    </div>
  );
}

function CustomerApp() {
  const config = useAsync(() => api.config().then((c) => { setMoney(c.money); return c; }), []);
  if (!config.data && !config.error) return <div className="loading">Loading…</div>;
  return (
    <div className="shell">
      <Sidebar />
      <CommandPalette />
      <main className="main">
        <Routes>
          <Route path="/" element={<Navigate to="/dashboard" replace />} />
          <Route path="/dashboard" element={<Dashboard />} />
          <Route path="/bookings" element={<Allowed any={["BOOKING_VIEW"]}><Bookings /></Allowed>} />
          <Route path="/bookings/:id" element={<Allowed any={["BOOKING_VIEW"]}><BookingDetail /></Allowed>} />
          <Route path="/reservations" element={<Allowed any={["CASE_VIEW"]}><Cases /></Allowed>} />
          <Route path="/reservations/:id" element={<Allowed any={["CASE_VIEW"]}><CaseDetail /></Allowed>} />
          <Route path="/cases" element={<Navigate to="/reservations" replace />} />
          <Route path="/cases/:id" element={<CaseRedirect />} />
          <Route path="/bookings/new" element={<Allowed any={["CASE_BOOK"]}><NewBooking /></Allowed>} />
          <Route path="/demands" element={<Allowed any={["DEMAND_VIEW"]}><Demands /></Allowed>} />
          <Route path="/pending" element={<Allowed any={["PENDING_VIEW"]}><PendingReservations /></Allowed>} />
          <Route path="/kits" element={<Allowed any={["KITS_VIEW"]}><Kits /></Allowed>} />
          <Route path="/integration" element={<Allowed any={["DATA_SOURCES_VIEW"]}><Integration /></Allowed>} />
          <Route path="/schedule" element={<Allowed any={["BOOKING_VIEW"]}><Schedule /></Allowed>} />
          <Route path="/notifications" element={<NotificationsPage />} />
          <Route path="/settings" element={<SettingsPage />} />
          <Route path="/settings/currency" element={<Navigate to="/settings" replace />} />
          <Route path="/audit" element={<Allowed any={["USERS_MANAGE", "ROLES_MANAGE", "SETTINGS_MANAGE"]}><AuditPage /></Allowed>} />
          <Route path="/profile" element={<ProfilePage />} />
          <Route path="/team" element={<Allowed any={["USERS_MANAGE", "ROLES_MANAGE"]}><Team /></Allowed>} />
          <Route path="*" element={<Navigate to="/dashboard" replace />} />
        </Routes>
      </main>
    </div>
  );
}

export default function App() {
  const { session } = useAuth();
  return (
    <Routes>
      <Route
        path="/login"
        element={
          session ? <Navigate to={session.user.role === "ADMIN" ? "/admin" : "/dashboard"} replace /> : <Login />
        }
      />
      <Route
        path="/admin/*"
        element={
          <RequireRole role="ADMIN">
            <AdminApp />
          </RequireRole>
        }
      />
      <Route
        path="/*"
        element={
          <RequireRole role="CUSTOMER">
            {/* Keyed by user so nothing cached from one customer survives into the next sign-in. */}
            <CustomerApp key={session?.user.username} />
          </RequireRole>
        }
      />
    </Routes>
  );
}
