import { useAsync } from "../components/ui";
import AuditLog from "../settings/AuditLog";
import { adminAuditApi } from "../settings/api";
import { adminApi } from "./api";

export default function AdminAuditPage() {
  const tenants = useAsync(() => adminApi.tenants(), []);
  return (
    <>
      <div className="topbar">
        <div>
          <h1>Audit log</h1>
          <div className="topbar-sub">Administrative changes across every customer, and sign-ins. Append-only.</div>
        </div>
      </div>
      <div className="content">
        <AuditLog api={adminAuditApi()} showTenant tenants={tenants.data ?? []} />
      </div>
    </>
  );
}
