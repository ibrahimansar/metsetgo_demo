import AccessManager from "../access/AccessManager";
import { tenantAccessApi } from "../access/types";

/** The platform admin's view of a customer's users and roles: same screens, no grant limits. */
export default function Users({ tenantId }: { tenantId: string }) {
  return (
    <div className="content">
      <AccessManager key={tenantId} api={tenantAccessApi(tenantId)} me={null} granted={null} />
    </div>
  );
}
