import { Fragment, useMemo, useState } from "react";
import type { FormEvent } from "react";
import { Card, ErrorBanner, Loading, formatDateTime, useAsync } from "../components/ui";
import { api as api_ } from "../api";
import { readSession } from "../session";
import type { AccessApi, AccessCatalog, PermissionInfo, RoleView, UserView } from "./types";

type Tab = "users" | "roles" | "matrix";

/**
 * Users and roles of one customer. {@code granted} is what the person at the
 * keyboard holds (null = platform admin, everything): the screen greys out what
 * they could not grant, the same rule the server enforces.
 */
export default function AccessManager({
  api,
  me,
  granted,
  canUsers = true,
  canRoles = true,
}: {
  api: AccessApi;
  me: string | null;
  granted: string[] | null;
  canUsers?: boolean;
  canRoles?: boolean;
}) {
  const catalog = useAsync(() => api.catalog(), []);
  const roles = useAsync(() => api.roles(), []);
  const users = useAsync(() => (canUsers ? api.users() : Promise.resolve([] as UserView[])), [canUsers]);
  const [tab, setTab] = useState<Tab>(canUsers ? "users" : "roles");
  const grantable = (perms: string[]) => granted === null || perms.every((p) => granted.includes(p));

  if (catalog.error) return <ErrorBanner message={catalog.error} />;
  if (!catalog.data || !roles.data) return <Loading />;

  const reloadAll = () => {
    roles.reload();
    users.reload();
  };

  return (
    <div className="stack-lg">
      <div className="tabs">
        {canUsers && <button className={`tab ${tab === "users" ? "on" : ""}`} onClick={() => setTab("users")}>Users <span className="tab-count">{users.data?.length ?? ""}</span></button>}
        <button className={`tab ${tab === "roles" ? "on" : ""}`} onClick={() => setTab("roles")}>Roles <span className="tab-count">{roles.data.length}</span></button>
        <button className={`tab ${tab === "matrix" ? "on" : ""}`} onClick={() => setTab("matrix")}>Permission matrix</button>
      </div>
      {tab === "users" && canUsers && (
        <Users api={api} me={me} roles={roles.data} users={users.data} error={users.error} grantable={grantable} onChanged={reloadAll} />
      )}
      {tab === "roles" && (
        <Roles api={api} catalog={catalog.data} roles={roles.data} editable={canRoles} grantable={grantable} granted={granted} onChanged={reloadAll} />
      )}
      {tab === "matrix" && <Matrix catalog={catalog.data} roles={roles.data} />}
    </div>
  );
}

// ======================================================================== users

function Users({
  api,
  me,
  roles,
  users,
  error,
  grantable,
  onChanged,
}: {
  api: AccessApi;
  me: string | null;
  roles: RoleView[];
  users: UserView[] | null;
  error: string | null;
  grantable: (p: string[]) => boolean;
  onChanged: () => void;
}) {
  const [editing, setEditing] = useState<string | "new" | null>(null);
  if (error) return <ErrorBanner message={error} />;
  if (!users) return <Loading />;
  const current = users.find((u) => u.username === editing);

  return (
    <>
      <Card
        title="Users"
        subtitle="Everyone who signs in for this customer. A user's permissions are the union of their roles."
        actions={<button className="btn primary" onClick={() => setEditing("new")}>Add user</button>}
        flush
      >
        <table>
          <thead>
            <tr><th>User</th><th>Roles</th><th>Status</th><th>Last sign-in</th><th /></tr>
          </thead>
          <tbody>
            {users.map((u) => {
              const touchable = grantable(u.permissions);
              return (
                <tr key={u.username} className={editing === u.username ? "selected" : ""}>
                  <td>
                    <div style={{ fontWeight: 500 }}>{u.displayName}{u.username === me && <span className="faint"> (you)</span>}</div>
                    <div className="faint mono">{u.username}</div>
                  </td>
                  <td>
                    <div className="row wrap">
                      {u.roleNames.length === 0 ? <span className="pill danger">no role</span> : u.roleNames.map((r) => <span key={r} className="pill accent">{r}</span>)}
                    </div>
                  </td>
                  <td>{u.active ? <span className="pill ok">Active</span> : <span className="pill">Disabled</span>}</td>
                  <td className="muted">{u.lastLoginAt ? formatDateTime(u.lastLoginAt) : "never"}</td>
                  <td style={{ textAlign: "right" }}>
                    <button className="btn sm" disabled={!touchable} title={touchable ? "" : "This user holds permissions you do not"}
                      onClick={() => setEditing(u.username)}>Edit</button>
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </Card>
      {editing && (
        <UserForm
          key={editing}
          api={api}
          user={current ?? null}
          self={current?.username === me}
          roles={roles}
          grantable={grantable}
          onDone={() => {
            setEditing(null);
            onChanged();
          }}
          onCancel={() => setEditing(null)}
        />
      )}
    </>
  );
}

function UserForm({
  api,
  user,
  self,
  roles,
  grantable,
  onDone,
  onCancel,
}: {
  api: AccessApi;
  user: UserView | null;
  self: boolean;
  roles: RoleView[];
  grantable: (p: string[]) => boolean;
  onDone: () => void;
  onCancel: () => void;
}) {
  const [username, setUsername] = useState("");
  const [displayName, setDisplayName] = useState(user?.displayName ?? "");
  const [password, setPassword] = useState("");
  const [active, setActive] = useState(user?.active ?? true);
  const [roleIds, setRoleIds] = useState<string[]>(user?.roleIds ?? []);
  const [email, setEmail] = useState(user?.email ?? "");
  const [partnerId, setPartnerId] = useState(user?.partnerId ?? "");
  // Customer side only: the sales reps of this customer's master data, to link a user to.
  const reps = useAsync(() => (readSession()?.user.role === "CUSTOMER" ? api_.partners("SALES_REP") : Promise.resolve([])), []);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const effective = useMemo(() => {
    const all = new Set<string>();
    roles.filter((r) => roleIds.includes(r.id)).forEach((r) => r.permissions.forEach((p) => all.add(p)));
    return all.size;
  }, [roles, roleIds]);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      if (user) {
        await api.updateUser(user.username, {
          displayName,
          active,
          roleIds,
          email,
          partnerId,
          ...(password ? { password } : {}),
        });
      } else {
        await api.createUser({ username, displayName, password, roleIds, active, email, partnerId });
      }
      onDone();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <Card title={user ? `Edit ${user.displayName}` : "Add user"} actions={<button className="btn sm" onClick={onCancel}>Close</button>}>
      <form onSubmit={submit} className="form-grid">
        {user ? (
          <div className="field"><label>Username</label><div className="mono" style={{ padding: "8px 0" }}>{user.username}</div></div>
        ) : (
          <div className="field"><label>Username</label><input value={username} onChange={(e) => setUsername(e.target.value)} placeholder="firstname.lastname" required /></div>
        )}
        <div className="field"><label>Display name</label><input value={displayName} onChange={(e) => setDisplayName(e.target.value)} /></div>
        <div className="field">
          <label>{user ? "New password" : "Password"}</label>
          <input type="text" autoComplete="new-password" value={password} onChange={(e) => setPassword(e.target.value)}
            placeholder={user ? "leave empty to keep" : "at least 6 characters"} required={!user} />
        </div>
        <div className="field">
          <label>Status</label>
          <label className="check" title={self ? "You cannot disable yourself" : ""}>
            <input type="checkbox" checked={active} disabled={self} onChange={(e) => setActive(e.target.checked)} /> Active — can sign in
          </label>
        </div>
        <div className="field">
          <label>Email</label>
          <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} placeholder="for email notifications" />
        </div>
        <div className="field">
          <label>Is sales rep</label>
          {(reps.data ?? []).length > 0 ? (
            <select value={partnerId} onChange={(e) => setPartnerId(e.target.value)}>
              <option value="">— not a sales rep —</option>
              {reps.data!.map((r) => <option key={r.id} value={r.id}>{r.name}</option>)}
            </select>
          ) : (
            <input value={partnerId} onChange={(e) => setPartnerId(e.target.value)} placeholder="sales-rep partner id, e.g. 300001" />
          )}
          <div className="field-hint">Cases assigned to this rep reach this user's notifications and "Mine".</div>
        </div>
        <div className="field span-2">
          <label>Roles {effective > 0 && <span className="faint">· {effective} permission(s) in total</span>}</label>
          {self && <div className="faint">You cannot change your own roles; another administrator has to.</div>}
          <div className="role-pick">
            {roles.map((r) => {
              const allowed = grantable(r.permissions);
              return (
                <label key={r.id} className={`role-option ${roleIds.includes(r.id) ? "on" : ""} ${!allowed || self ? "off" : ""}`}
                  title={!allowed ? "Includes permissions you do not hold" : r.description ?? ""}>
                  <input type="checkbox" checked={roleIds.includes(r.id)} disabled={!allowed || self}
                    onChange={(e) => setRoleIds(e.target.checked ? [...roleIds, r.id] : roleIds.filter((x) => x !== r.id))} />
                  <span>
                    <strong>{r.name}</strong>
                    <span className="faint">{r.permissions.length} permission(s)</span>
                  </span>
                </label>
              );
            })}
          </div>
        </div>
        <div className="span-2">{error && <ErrorBanner message={error} />}</div>
        <div className="btn-row span-2">
          <button className="btn primary" type="submit" disabled={busy || roleIds.length === 0}>{user ? "Save user" : "Create user"}</button>
        </div>
      </form>
    </Card>
  );
}

// ======================================================================== roles

function Roles({
  api,
  catalog,
  roles,
  editable,
  grantable,
  granted,
  onChanged,
}: {
  api: AccessApi;
  catalog: AccessCatalog;
  roles: RoleView[];
  editable: boolean;
  grantable: (p: string[]) => boolean;
  granted: string[] | null;
  onChanged: () => void;
}) {
  const [selected, setSelected] = useState<string | "new">(roles[0]?.id ?? "new");
  const [seed, setSeed] = useState<RoleView | null>(null);
  const role = roles.find((r) => r.id === selected) ?? null;

  return (
    <div className="roles-layout">
      <Card flush title="Roles" actions={editable && <button className="btn sm primary" onClick={() => { setSeed(null); setSelected("new"); }}>New role</button>}>
        <div className="role-list">
          {roles.map((r) => (
            <button key={r.id} className={`role-item ${selected === r.id ? "on" : ""}`} onClick={() => setSelected(r.id)}>
              <span className="spread">
                <strong>{r.name}</strong>
                <span className="faint">{r.users} user{r.users === 1 ? "" : "s"}</span>
              </span>
              <span className="row wrap">
                {r.locked ? <span className="tag">locked</span> : r.builtIn ? <span className="tag">default</span> : <span className="tag tag-out">custom</span>}
                {r.modified && <span className="tag warn-tag">changed</span>}
                <span className="faint">{r.permissions.length} permission(s)</span>
              </span>
            </button>
          ))}
        </div>
      </Card>
      <RoleEditor
        key={`${selected}-${role?.updatedAt ?? ""}-${seed?.id ?? ""}`}
        api={api}
        catalog={catalog}
        role={selected === "new" ? null : role}
        seed={seed}
        editable={editable}
        grantable={grantable}
        granted={granted}
        onSaved={(id) => {
          onChanged();
          if (id) setSelected(id);
        }}
        onDuplicate={(r) => {
          setSeed(r);
          setSelected("new");
        }}
        onDeleted={() => {
          onChanged();
          setSelected(roles[0]?.id ?? "new");
        }}
      />
    </div>
  );
}

function RoleEditor({
  api,
  catalog,
  role,
  seed,
  editable,
  grantable,
  granted,
  onSaved,
  onDuplicate,
  onDeleted,
}: {
  api: AccessApi;
  catalog: AccessCatalog;
  role: RoleView | null;
  seed: RoleView | null;
  editable: boolean;
  grantable: (p: string[]) => boolean;
  granted: string[] | null;
  onSaved: (id?: string) => void;
  onDuplicate: (r: RoleView) => void;
  onDeleted: () => void;
}) {
  const [name, setName] = useState(role?.name ?? (seed ? `${seed.name} (copy)` : ""));
  const [description, setDescription] = useState(role?.description ?? seed?.description ?? "");
  const [perms, setPerms] = useState<string[]>(role?.permissions ?? seed?.permissions ?? []);
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const [busy, setBusy] = useState(false);
  const groups = useMemo(() => groupBy(catalog.permissions), [catalog]);
  const template = role?.builtIn ? catalog.defaultRoles.find((d) => d.key === role.key) : undefined;
  const readOnly = !editable || (role !== null && !grantable(role.permissions) && granted !== null);
  const dirty = role === null || name !== role.name || (description ?? "") !== (role.description ?? "")
    || [...perms].sort().join() !== [...role.permissions].sort().join();

  async function act(work: () => Promise<unknown>, after: () => void) {
    setBusy(true);
    setError(null);
    setSaved(false);
    try {
      await work();
      after();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const toggle = (p: string, on: boolean) => setPerms(on ? [...perms, p] : perms.filter((x) => x !== p));
  const canTouch = (p: string) => granted === null || granted.includes(p);

  return (
    <Card
      title={role ? role.name : seed ? "New role (from a copy)" : "New role"}
      subtitle={role?.locked
        ? "Locked: can always manage users and roles, so this customer can never lock itself out. Placing bookings is left to reps."
        : template ? `Default role. ${role?.modified ? "Changed from the default." : "As shipped."}` : role ? "Custom role for this customer." : "Pick what this role may do."}
      actions={role && (
        <div className="btn-row">
          {editable && <button className="btn sm" onClick={() => onDuplicate(role)}>Duplicate</button>}
          {editable && template && role.modified && !role.locked && (
            <button className="btn sm" disabled={busy} onClick={() => act(() => api.resetRole(role.id), () => onSaved())}>Reset to default</button>
          )}
          {editable && !role.locked && (
            <button className="btn sm danger" disabled={busy || role.users > 0} title={role.users > 0 ? "Assigned to users" : ""}
              onClick={() => window.confirm(`Delete role "${role.name}"?`) && act(() => api.deleteRole(role.id), onDeleted)}>Delete</button>
          )}
        </div>
      )}
    >
      <div className="stack-lg">
        <div className="form-grid">
          <div className="field"><label>Name</label><input value={name} disabled={readOnly} onChange={(e) => setName(e.target.value)} placeholder="e.g. Logistics lead" /></div>
          <div className="field"><label>Description</label><input value={description ?? ""} disabled={readOnly} onChange={(e) => setDescription(e.target.value)} /></div>
        </div>
        <div className="perm-groups">
          {Object.entries(groups).map(([group, list]) => (
            <div key={group} className="perm-group">
              <div className="form-section">{group}</div>
              {list.map((p) => {
                const on = perms.includes(p.name);
                const blocked = readOnly || role?.locked || !canTouch(p.name);
                return (
                  <label key={p.name} className={`perm ${on ? "on" : ""} ${blocked ? "off" : ""}`}
                    title={!canTouch(p.name) ? "You do not hold this permission, so you cannot grant it" : ""}>
                    <input type="checkbox" checked={on} disabled={blocked} onChange={(e) => toggle(p.name, e.target.checked)} />
                    <span>
                      <strong>{p.label}</strong>
                      <span className="faint">{p.description}</span>
                    </span>
                  </label>
                );
              })}
            </div>
          ))}
        </div>
        {error && <ErrorBanner message={error} />}
        {!readOnly && !role?.locked && (
          <div className="btn-row">
            <button className="btn primary" disabled={busy || !dirty || !name.trim() || perms.length === 0}
              onClick={() =>
                act(
                  async () => {
                    const body = { name, description, permissions: perms };
                    const result = role ? await api.updateRole(role.id, body) : await api.createRole(body);
                    onSaved(result.id);
                  },
                  () => setSaved(true),
                )
              }>
              {role ? "Save role" : "Create role"}
            </button>
            {saved && <span className="pill ok">Saved — applies on each user's next click</span>}
            <span className="faint">{perms.length} of {catalog.permissions.length} permissions</span>
          </div>
        )}
        {role?.locked && editable && (
          <div className="btn-row">
            <button className="btn primary" disabled={busy || !dirty || !name.trim()}
              onClick={() => act(() => api.updateRole(role.id, { name, description }), () => { setSaved(true); onSaved(); })}>
              Save name
            </button>
          </div>
        )}
      </div>
    </Card>
  );
}

function Matrix({ catalog, roles }: { catalog: AccessCatalog; roles: RoleView[] }) {
  const groups = groupBy(catalog.permissions);
  return (
    <Card title="Who can do what" subtitle="Every permission against every role of this customer." flush>
      <div className="table-scroll">
        <table className="matrix compact">
          <thead>
            <tr>
              <th>Permission</th>
              {roles.map((r) => <th key={r.id} className="center">{r.name}</th>)}
            </tr>
          </thead>
          <tbody>
            {Object.entries(groups).map(([group, list]) => (
              <Fragment key={group}>
                <tr className="matrix-group"><td colSpan={roles.length + 1}>{group}</td></tr>
                {list.map((p) => (
                  <tr key={p.name}>
                    <td title={p.description}>{p.label}</td>
                    {roles.map((r) => (
                      <td key={r.id} className="center">{r.permissions.includes(p.name) ? <span className="tick">✓</span> : <span className="faint">·</span>}</td>
                    ))}
                  </tr>
                ))}
              </Fragment>
            ))}
          </tbody>
        </table>
      </div>
    </Card>
  );
}

function groupBy(list: PermissionInfo[]): Record<string, PermissionInfo[]> {
  return list.reduce<Record<string, PermissionInfo[]>>((acc, p) => {
    (acc[p.group] ??= []).push(p);
    return acc;
  }, {});
}
