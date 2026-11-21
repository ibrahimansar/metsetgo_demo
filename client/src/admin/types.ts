export type Direction = "INBOUND" | "OUTBOUND";
export type EntityName =
  | "MATERIAL"
  | "KIT_TEMPLATE"
  | "KIT_BOM_LINE"
  | "PARTNER"
  | "STOCK"
  | "GOODS_MOVEMENT"
  | "BILLING";
export type AuthType =
  | "NONE"
  | "BASIC"
  | "API_KEY"
  | "BEARER_TOKEN"
  | "OAUTH2_CLIENT_CREDENTIALS"
  | "OAUTH2_PASSWORD"
  | "OAUTH2_AUTHORIZATION_CODE";
export type PaginationType = "NONE" | "OFFSET" | "PAGE" | "NEXT_LINK";
export type TransformType =
  | "NONE"
  | "TRIM"
  | "UPPERCASE"
  | "LOWERCASE"
  | "STRIP_LEADING_ZEROS"
  | "TO_NUMBER"
  | "TO_INTEGER"
  | "TO_BOOLEAN"
  | "NOT_EMPTY"
  | "VALUE_MAP"
  | "CONSTANT"
  | "TEMPLATE";

export interface Option {
  value: string;
  label: string;
}

export interface FieldDef {
  name: string;
  label: string;
  type: "STRING" | "INTEGER" | "DECIMAL" | "BOOLEAN" | "ENUM";
  required: boolean;
  description: string;
  allowedValues: string[];
  defaultValue: string | null;
  synonyms: string[];
}

export interface EntityInfo {
  name: EntityName;
  label: string;
  description: string;
  direction: Direction;
  capability: string;
  fields: FieldDef[];
  keyFields: string[];
  requestFields: string[];
}

export interface PresetInfo {
  id: string;
  name: string;
  systemType: string;
  description: string;
  defaultAuthType: AuthType;
  baseUrlHint: string;
  endpoints: string[];
}

export interface Catalog {
  entities: EntityInfo[];
  capabilities: Option[];
  systemTypes: Option[];
  authTypes: Option[];
  paginationTypes: Option[];
  transforms: Option[];
  syncModes: Option[];
  presets: PresetInfo[];
  simulator: {
    enabled: boolean;
    baseUrl: string;
    notes: string;
    sapOAuthClientId: string;
    sapOAuthClientSecret: string;
    sapUser: string;
    sapPassword: string;
    restApiKey: string;
  };
}

export interface Tenant {
  id: string;
  name: string;
  industry: string | null;
  contactEmail: string | null;
  active: boolean;
  createdAt: string;
  users: number;
  connections: number;
  endpoints: number;
  capabilitiesOnApi: number;
  lastRunAt: string | null;
  lastRunStatus: string | null;
}

export interface TenantUser {
  username: string;
  displayName: string;
  role: string;
  active: boolean;
  createdAt: string;
  lastLoginAt: string | null;
}

export interface EntityStatus {
  entity: EntityName;
  label: string;
  description: string;
  direction: Direction;
  required: boolean;
  endpoints: number;
  enabledEndpoints: number;
  mirroredRecords: number;
  lastSyncAt: string | null;
  lastSyncStatus: string | null;
}

export interface CapabilityStatus {
  capability: string;
  description: string;
  activeConnector: string;
  activeConnectorLabel: string;
  availableConnectors: string[];
  apiReady: boolean;
  apiIssues: string[];
  entities: EntityStatus[];
}

export interface Connection {
  id: string;
  tenantId: string;
  name: string;
  systemType: string;
  description: string | null;
  baseUrl: string;
  enabled: boolean;
  timeoutMs: number;
  defaultHeadersJson: string | null;
  defaultQueryJson: string | null;
  csrfFetch: boolean;
  csrfFetchPath: string | null;
  authType: AuthType;
  username: string | null;
  apiKeyName: string | null;
  apiKeyLocation: string | null;
  tokenUrl: string | null;
  authorizeUrl: string | null;
  clientId: string | null;
  scope: string | null;
  audience: string | null;
  clientAuthMethod: string | null;
  extraTokenParamsJson: string | null;
  redirectUri: string | null;
  secrets: { password: boolean; apiKey: boolean; bearerToken: boolean; clientSecret: boolean };
  token: { hasAccessToken: boolean; hasRefreshToken: boolean; expiresAt: string | null; obtainedAt: string | null };
  lastTestAt: string | null;
  lastTestOk: boolean | null;
  lastTestMessage: string | null;
  endpointCount: number;
  createdAt: string;
  updatedAt: string;
}

/** Secrets: undefined keeps what is stored, "" clears, a value replaces. */
export type ConnectionRequest = Partial<
  Omit<Connection, "id" | "tenantId" | "secrets" | "token" | "lastTestAt" | "lastTestOk" | "lastTestMessage" | "endpointCount" | "createdAt" | "updatedAt">
> & {
  password?: string;
  apiKeyValue?: string;
  bearerToken?: string;
  clientSecret?: string;
};

export interface FieldMapping {
  targetField: string;
  sourcePath: string | null;
  transform: TransformType;
  transformArg: string | null;
  defaultValue: string | null;
}

export interface SourceField {
  path: string;
  type: string;
  sample: string | null;
  coverage: number;
}

export interface Endpoint {
  id: string;
  tenantId: string;
  connectionId: string;
  connectionName: string;
  name: string;
  entity: EntityName;
  direction: Direction;
  method: string;
  path: string;
  queryParamsJson: string | null;
  headersJson: string | null;
  requestBodyTemplate: string | null;
  recordsPath: string | null;
  paginationType: PaginationType;
  pageParam: string | null;
  pageSizeParam: string | null;
  pageSize: number;
  pageStart: number;
  nextLinkPath: string | null;
  maxPages: number;
  fanOutEntity: EntityName | null;
  filterPath: string | null;
  filterValue: string | null;
  syncMode: "FULL" | "UPSERT";
  scheduleMinutes: number;
  enabled: boolean;
  responseErrorPath: string | null;
  responseErrorField: string | null;
  responseErrorValues: string | null;
  responseErrorMessageField: string | null;
  mappings: FieldMapping[];
  sourceFields: SourceField[];
  hasSample: boolean;
  discoveredAt: string | null;
  lastSyncAt: string | null;
  lastSyncStatus: string | null;
  lastSyncMessage: string | null;
  createdAt: string;
  updatedAt: string;
}

export type EndpointRequest = Partial<
  Omit<Endpoint, "id" | "tenantId" | "connectionName" | "direction" | "sourceFields" | "hasSample" | "discoveredAt" | "lastSyncAt" | "lastSyncStatus" | "lastSyncMessage" | "createdAt" | "updatedAt">
>;

export interface RecordArray {
  path: string;
  count: number;
  sampleKeys: string[];
}

export interface Discovery {
  source: "live" | "pasted";
  url: string | null;
  httpStatus: number | null;
  durationMs: number | null;
  recordsPath: string;
  recordArrays: RecordArray[];
  recordCount: number;
  pages: number;
  fields: SourceField[];
  suggestions: FieldMapping[];
  rawSample: string;
  context: Record<string, unknown> | null;
  warnings: string[];
}

export interface PreviewRow {
  index: number;
  externalId: string;
  source: unknown;
  output: Record<string, unknown>;
  errors: string[];
}

export interface Preview {
  total: number;
  valid: number;
  invalid: number;
  unmappedRequired: string[];
  rows: PreviewRow[];
  context: Record<string, unknown> | null;
}

export interface Run {
  id: string;
  endpointId: string;
  endpointName: string;
  entity: EntityName;
  direction: Direction;
  trigger: string;
  status: "RUNNING" | "SUCCESS" | "PARTIAL" | "FAILED";
  startedAt: string;
  finishedAt: string | null;
  durationMs: number;
  requests: number;
  fetched: number;
  upserted: number;
  removed: number;
  failed: number;
  message: string | null;
  errorsJson: string | null;
  requestSnippet: string | null;
  responseSnippet: string | null;
}

export interface TestResult {
  ok: boolean;
  steps: { name: string; ok: boolean; detail: string; durationMs: number | null }[];
}

export interface OutboundResult {
  success: boolean;
  dryRun: boolean;
  documentNumber: string | null;
  message: string | null;
  totalAmount: number | null;
  currency: string | null;
  method: string;
  url: string;
  requestBody: string;
  httpStatus: number | null;
  responseBody: string | null;
  runId: string | null;
}

export interface MirrorPage {
  entity: EntityName;
  total: number;
  syncedAt: string | null;
  records: Record<string, unknown>[];
}
