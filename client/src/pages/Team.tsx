import AccessManager from "../access/AccessManager";
import { teamApi } from "../access/types";
import { useAuth, useCan } from "../auth";

export default function Team() {
  const { session } = useAuth();
  const can = useCan();
  return (
    <>
      <div className="topbar">
        <div>
          <h1>Team &amp; roles</h1>
          <div className="topbar-sub">
            Who can sign in for {session?.user.tenantName} and what each role may do.{session?.user.administrator ? "" : " You can only grant permissions you hold yourself."}
          </div>
        </div>
      </div>
      <div className="content">
        <AccessManager
          api={teamApi}
          me={session?.user.username ?? null}
          granted={session?.user.administrator ? null : session?.user.permissions ?? []}
          canUsers={can("USERS_MANAGE")}
          canRoles={can("ROLES_MANAGE")}
        />
      </div>
    </>
  );
}
