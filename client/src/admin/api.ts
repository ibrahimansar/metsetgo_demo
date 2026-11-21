import { del, post, put, request } from "../api";
import type {
  CapabilityStatus,
  Catalog,
  Connection,
  ConnectionRequest,
  Discovery,
  Endpoint,
  EndpointRequest,
  FieldMapping,
  MirrorPage,
  OutboundResult,
  Preview,
  Run,
  Tenant,
  TestResult,
} from "./types";

const t = (tenantId: string) => `/admin/tenants/${encodeURIComponent(tenantId)}`;

export const adminApi = {
  catalog: () => request<Catalog>("/admin/integration/catalog"),

  tenants: () => request<Tenant[]>("/admin/tenants"),
  tenant: (id: string) => request<Tenant>(t(id)),
  createTenant: (body: {
    id: string;
    name: string;
    industry?: string;
    contactEmail?: string;
    username?: string;
    displayName?: string;
    password?: string;
  }) => post<Tenant>("/admin/tenants", body),
  updateTenant: (id: string, body: Partial<Pick<Tenant, "name" | "industry" | "contactEmail" | "active">>) =>
    put<Tenant>(t(id), body),

  overview: (tenantId: string) => request<CapabilityStatus[]>(`${t(tenantId)}/integration/overview`),
  bind: (tenantId: string, capability: string, connectorId: string) =>
    put<CapabilityStatus>(`${t(tenantId)}/bindings/${capability}`, { connectorId }),

  connections: (tenantId: string) => request<Connection[]>(`${t(tenantId)}/connections`),
  connection: (tenantId: string, id: string) => request<Connection>(`${t(tenantId)}/connections/${id}`),
  createConnection: (tenantId: string, body: ConnectionRequest) => post<Connection>(`${t(tenantId)}/connections`, body),
  fromPreset: (tenantId: string, body: Record<string, string | undefined>) =>
    post<Connection>(`${t(tenantId)}/connections/from-preset`, body),
  updateConnection: (tenantId: string, id: string, body: ConnectionRequest) =>
    put<Connection>(`${t(tenantId)}/connections/${id}`, body),
  deleteConnection: (tenantId: string, id: string) => del<void>(`${t(tenantId)}/connections/${id}`),
  testConnection: (tenantId: string, id: string, path?: string) =>
    post<TestResult>(`${t(tenantId)}/connections/${id}/test`, { path: path || null }),
  authorizeUrl: (tenantId: string, id: string) =>
    request<{ url: string }>(
      `${t(tenantId)}/connections/${id}/oauth/authorize-url?redirectBase=${encodeURIComponent(window.location.origin)}`,
    ),
  clearToken: (tenantId: string, id: string) => post<Connection>(`${t(tenantId)}/connections/${id}/oauth/clear`),

  endpoints: (tenantId: string) => request<Endpoint[]>(`${t(tenantId)}/endpoints`),
  endpoint: (tenantId: string, id: string) => request<Endpoint>(`${t(tenantId)}/endpoints/${id}`),
  createEndpoint: (tenantId: string, body: EndpointRequest) => post<Endpoint>(`${t(tenantId)}/endpoints`, body),
  updateEndpoint: (tenantId: string, id: string, body: EndpointRequest) =>
    put<Endpoint>(`${t(tenantId)}/endpoints/${id}`, body),
  deleteEndpoint: (tenantId: string, id: string) => del<void>(`${t(tenantId)}/endpoints/${id}`),
  saveMappings: (tenantId: string, id: string, mappings: FieldMapping[]) =>
    put<Endpoint>(`${t(tenantId)}/endpoints/${id}/mappings`, mappings),
  discover: (tenantId: string, id: string, body: { sampleJson?: string; recordsPath?: string }) =>
    post<Discovery>(`${t(tenantId)}/endpoints/${id}/discover`, body),
  autoMap: (tenantId: string, id: string) => post<FieldMapping[]>(`${t(tenantId)}/endpoints/${id}/auto-map`),
  preview: (tenantId: string, id: string, mappings: FieldMapping[]) =>
    post<Preview>(`${t(tenantId)}/endpoints/${id}/preview`, { mappings, limit: 50 }),
  sync: (tenantId: string, id: string) => post<Run>(`${t(tenantId)}/endpoints/${id}/sync`),
  syncAll: (tenantId: string) => post<Run[]>(`${t(tenantId)}/sync-all`),
  sampleRequest: (tenantId: string, id: string) => request<unknown>(`${t(tenantId)}/endpoints/${id}/sample-request`),
  outboundTest: (tenantId: string, id: string, body: { request?: unknown; send: boolean }) =>
    post<OutboundResult>(`${t(tenantId)}/endpoints/${id}/outbound-test`, body),

  runs: (tenantId: string, endpointId?: string, limit = 50) =>
    request<Run[]>(`${t(tenantId)}/runs?limit=${limit}${endpointId ? `&endpointId=${endpointId}` : ""}`),
  mirror: (tenantId: string, entity: string, q?: string) =>
    request<MirrorPage>(`${t(tenantId)}/mirror/${entity}?limit=200${q ? `&q=${encodeURIComponent(q)}` : ""}`),
};
