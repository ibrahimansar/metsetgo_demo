import { del, post, put, request } from "../api";

export interface PermissionInfo {
  name: string;
  group: string;
  label: string;
  description: string;
}

export interface RoleTemplate {
  key: string;
  label: string;
  description: string;
  locked: boolean;
  permissions: string[];
}

export interface AccessCatalog {
  permissions: PermissionInfo[];
  defaultRoles: RoleTemplate[];
}

export interface RoleView {
  id: string;
  key: string;
  name: string;
  description: string | null;
  builtIn: boolean;
  locked: boolean;
  modified: boolean;
  permissions: string[];
  users: number;
  updatedAt: string;
}

export interface UserView {
  username: string;
  displayName: string;
  active: boolean;
  createdAt: string;
  lastLoginAt: string | null;
  roleIds: string[];
  roleNames: string[];
  permissions: string[];
  email: string | null;
  partnerId: string | null;
}

export interface RoleRequest {
  name?: string;
  description?: string;
  permissions?: string[];
}

export interface UserRequest {
  username?: string;
  displayName?: string;
  password?: string;
  active?: boolean;
  roleIds?: string[];
  email?: string;
  partnerId?: string;
}

/** The same screens serve a customer's own administrator and the platform admin; only the base URL differs. */
export interface AccessApi {
  catalog: () => Promise<AccessCatalog>;
  roles: () => Promise<RoleView[]>;
  createRole: (body: RoleRequest) => Promise<RoleView>;
  updateRole: (id: string, body: RoleRequest) => Promise<RoleView>;
  resetRole: (id: string) => Promise<RoleView>;
  deleteRole: (id: string) => Promise<void>;
  users: () => Promise<UserView[]>;
  createUser: (body: UserRequest) => Promise<UserView>;
  updateUser: (username: string, body: UserRequest) => Promise<UserView>;
}

function accessApi(catalogPath: string, base: string): AccessApi {
  return {
    catalog: () => request<AccessCatalog>(catalogPath),
    roles: () => request<RoleView[]>(`${base}/roles`),
    createRole: (body) => post<RoleView>(`${base}/roles`, body),
    updateRole: (id, body) => put<RoleView>(`${base}/roles/${id}`, body),
    resetRole: (id) => post<RoleView>(`${base}/roles/${id}/reset`),
    deleteRole: (id) => del<void>(`${base}/roles/${id}`),
    users: () => request<UserView[]>(`${base}/users`),
    createUser: (body) => post<UserView>(`${base}/users`, body),
    updateUser: (username, body) => put<UserView>(`${base}/users/${encodeURIComponent(username)}`, body),
  };
}

export const teamApi = accessApi("/team/catalog", "/team");
export const tenantAccessApi = (tenantId: string) =>
  accessApi("/admin/access/catalog", `/admin/tenants/${encodeURIComponent(tenantId)}`);
