import { NavLink, Navigate, Route, Routes } from "react-router-dom";
import { ErrorBanner, Loading, useAsync } from "../components/ui";
import { SidebarUser } from "../App";
import { adminApi } from "./api";
import { CatalogContext } from "./common";
import Customers from "./Customers";
import CustomerDetail from "./CustomerDetail";
import DataModel from "./DataModel";
import Outbox from "./Outbox";
import AdminAuditPage from "./AuditPage";
import Bell from "../notify/Bell";
import NotificationsPage from "../notify/NotificationsPage";
import ProfilePage from "../notify/ProfilePage";

export default function AdminApp() {
  const catalog = useAsync(() => adminApi.catalog(), []);
  const tenants = useAsync(() => adminApi.tenants(), []);

  return (
    <div className="shell admin">
      <aside className="sidebar">
        <div className="brand">
          <div className="brand-mark admin-mark">MG</div>
          <div className="brand-text">
            <div className="brand-name">MedsetGo</div>
            <div className="brand-sub">Admin console</div>
          </div>
          <Bell />
        </div>
        <nav className="nav">
          <div className="nav-label">Platform</div>
          <NavLink to="/admin/customers" className="nav-item" end>
            Customers
            {tenants.data && <span className="nav-count">{tenants.data.length}</span>}
          </NavLink>
          <NavLink to="/admin/data-model" className="nav-item">Data model</NavLink>
          <NavLink to="/admin/audit" className="nav-item">Audit log</NavLink>
          <NavLink to="/admin/outbox" className="nav-item">Email outbox</NavLink>
          {tenants.data && tenants.data.length > 0 && (
            <>
              <div className="nav-label">Integrations</div>
              {tenants.data.map((t) => (
                <NavLink key={t.id} to={`/admin/customers/${t.id}`} className="nav-item">
                  <span className="nav-ellipsis">{t.name}</span>
                  {t.capabilitiesOnApi > 0 && <span className="nav-count live">{t.capabilitiesOnApi}/5</span>}
                </NavLink>
              ))}
            </>
          )}
        </nav>
        <SidebarUser />
      </aside>
      <main className="main">
        {catalog.error && (
          <div className="content">
            <ErrorBanner message={catalog.error} />
          </div>
        )}
        {catalog.loading || !catalog.data ? (
          <Loading />
        ) : (
          <CatalogContext.Provider value={catalog.data}>
            <Routes>
              <Route index element={<Navigate to="customers" replace />} />
              <Route path="customers" element={<Customers onChanged={tenants.reload} />} />
              <Route path="customers/:tenantId/*" element={<CustomerDetail onChanged={tenants.reload} />} />
              <Route path="data-model" element={<DataModel />} />
              <Route path="outbox" element={<Outbox />} />
              <Route path="audit" element={<AdminAuditPage />} />
              <Route path="notifications" element={<NotificationsPage />} />
              <Route path="profile" element={<ProfilePage />} />
              <Route path="*" element={<Navigate to="customers" replace />} />
            </Routes>
          </CatalogContext.Provider>
        )}
      </main>
    </div>
  );
}
