import { NavLink, Navigate, Route, Routes, useParams } from "react-router-dom";
import { ErrorBanner, Loading, useAsync } from "../components/ui";
import { adminApi } from "./api";
import Overview from "./Overview";
import Connections from "./Connections";
import ConnectionEditor from "./ConnectionEditor";
import Endpoints from "./Endpoints";
import EndpointEditor from "./EndpointEditor";
import Runs from "./Runs";
import MirrorBrowser from "./MirrorBrowser";
import Users from "./Users";
import CurrencySettingsPanel from "../settings/CurrencySettingsPanel";
import AuditLog from "../settings/AuditLog";
import { adminAuditApi, tenantBookingSettingsApi, tenantCurrencyApi } from "../settings/api";
import BookingSettingsCard from "../settings/BookingSettingsCard";

export default function CustomerDetail({ onChanged }: { onChanged: () => void }) {
  const { tenantId = "" } = useParams();
  const tenant = useAsync(() => adminApi.tenant(tenantId), [tenantId]);

  async function toggleActive() {
    if (!tenant.data) return;
    await adminApi.updateTenant(tenantId, { active: !tenant.data.active });
    tenant.reload();
    onChanged();
  }

  const base = `/admin/customers/${tenantId}`;
  return (
    <>
      <div className="topbar">
        <div>
          <div className="crumbs">
            <NavLink to="/admin/customers">Customers</NavLink> /
          </div>
          <h1>{tenant.data?.name ?? tenantId}</h1>
          <div className="topbar-sub">
            <span className="mono">{tenantId}</span> · {tenant.data?.industry ?? ""}
          </div>
        </div>
        {tenant.data && (
          <div className="row">
            {tenant.data.active ? <span className="pill ok">Active</span> : <span className="pill danger">Disabled — users cannot sign in</span>}
            <button className="btn sm" onClick={toggleActive}>{tenant.data.active ? "Disable" : "Enable"}</button>
          </div>
        )}
      </div>
      <div className="subnav">
        <NavLink to={`${base}/overview`}>Overview</NavLink>
        <NavLink to={`${base}/connections`}>Connections</NavLink>
        <NavLink to={`${base}/endpoints`}>Data flows &amp; mapping</NavLink>
        <NavLink to={`${base}/runs`}>Sync history</NavLink>
        <NavLink to={`${base}/data`}>Mirrored data</NavLink>
        <NavLink to={`${base}/users`}>Users &amp; roles</NavLink>
        <NavLink to={`${base}/currency`}>Bookings &amp; currency</NavLink>
        <NavLink to={`${base}/audit`}>Audit log</NavLink>
      </div>
      {tenant.error && (
        <div className="content">
          <ErrorBanner message={tenant.error} />
        </div>
      )}
      {tenant.loading && !tenant.data ? (
        <Loading />
      ) : (
        <Routes>
          <Route index element={<Navigate to="overview" replace />} />
          <Route path="overview" element={<Overview tenantId={tenantId} onChanged={onChanged} />} />
          <Route path="connections" element={<Connections tenantId={tenantId} />} />
          <Route path="connections/:connectionId" element={<ConnectionEditor tenantId={tenantId} />} />
          <Route path="endpoints" element={<Endpoints tenantId={tenantId} />} />
          <Route path="endpoints/:endpointId" element={<EndpointEditor tenantId={tenantId} />} />
          <Route path="runs" element={<Runs tenantId={tenantId} />} />
          <Route path="data" element={<MirrorBrowser tenantId={tenantId} />} />
          <Route path="users" element={<Users tenantId={tenantId} />} />
          <Route path="currency" element={<div className="content">
            <BookingSettingsCard key={`b-${tenantId}`} api={tenantBookingSettingsApi(tenantId)} editable />
            <CurrencySettingsPanel key={tenantId} api={tenantCurrencyApi(tenantId)} editable />
          </div>} />
          <Route path="audit" element={<div className="content"><AuditLog key={tenantId} api={adminAuditApi(tenantId)} /></div>} />
        </Routes>
      )}
    </>
  );
}
