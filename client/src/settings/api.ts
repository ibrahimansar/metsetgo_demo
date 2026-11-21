import { del, put, request } from "../api";

export interface CurrencyInfo {
  code: string;
  name: string;
  symbol: string;
  decimals: number;
}

export interface CurrencyCatalog {
  common: CurrencyInfo[];
  all: CurrencyInfo[];
  locales: { tag: string; name: string; sample: string }[];
  roundingModes: string[];
}

export interface Rate {
  currency: string;
  name: string;
  rate: number;
  inverse: number;
  updatedAt: string;
  updatedBy: string | null;
}

export interface CurrencySettings {
  baseCurrency: string;
  baseName: string;
  symbol: string;
  decimals: number;
  locale: string;
  rounding: string;
  showOriginal: boolean;
  rates: Rate[];
  updatedAt: string;
  updatedBy: string | null;
}

export interface CurrencyApi {
  catalog: () => Promise<CurrencyCatalog>;
  get: () => Promise<CurrencySettings>;
  update: (body: { baseCurrency?: string; locale?: string; rounding?: string; showOriginal?: boolean }) => Promise<CurrencySettings>;
  setRate: (code: string, rate: string) => Promise<CurrencySettings>;
  removeRate: (code: string) => Promise<CurrencySettings>;
}

export const customerCurrencyApi: CurrencyApi = {
  catalog: () => request<CurrencyCatalog>("/settings/currency/catalog"),
  get: () => request<CurrencySettings>("/settings/currency"),
  update: (body) => put<CurrencySettings>("/settings/currency", body),
  setRate: (code, rate) => put<CurrencySettings>(`/settings/currency/rates/${code}`, { rate }),
  removeRate: (code) => del<CurrencySettings>(`/settings/currency/rates/${code}`),
};

export const tenantCurrencyApi = (tenantId: string): CurrencyApi => {
  const base = `/admin/tenants/${encodeURIComponent(tenantId)}/settings/currency`;
  return {
    catalog: () => request<CurrencyCatalog>("/admin/currency/catalog"),
    get: () => request<CurrencySettings>(base),
    update: (body) => put<CurrencySettings>(base, body),
    setRate: (code, rate) => put<CurrencySettings>(`${base}/rates/${code}`, { rate }),
    removeRate: (code) => del<CurrencySettings>(`${base}/rates/${code}`),
  };
};

// ------------------------------------------------------------------- audit

export interface AuditEntry {
  id: string;
  tenantId: string | null;
  actor: string;
  actorType: string;
  action: string;
  actionLabel: string;
  category: string;
  targetType: string | null;
  targetId: string | null;
  targetLabel: string | null;
  summary: string;
  changes: { field: string; from: string | null; to: string | null }[];
  ipAddress: string | null;
  occurredAt: string;
}

export interface AuditCatalog {
  categories: string[];
  actions: { value: string; label: string; category: string }[];
}

export interface AuditFilters {
  tenantId?: string;
  actor?: string;
  category?: string;
  q?: string;
  from?: string;
  to?: string;
}

export interface AuditApi {
  catalog: () => Promise<AuditCatalog>;
  list: (f: AuditFilters) => Promise<AuditEntry[]>;
  exportPath: (f: AuditFilters) => string;
}

const qs = (f: AuditFilters, extra: Record<string, string> = {}) => {
  const p = new URLSearchParams(extra);
  Object.entries(f).forEach(([k, v]) => v && p.set(k, v));
  return p.toString();
};

export const customerAuditApi: AuditApi = {
  catalog: () => request<AuditCatalog>("/team/audit/catalog"),
  list: (f) => request<AuditEntry[]>(`/team/audit?${qs(f, { limit: "300" })}`),
  exportPath: (f) => `/team/audit/export?${qs(f)}`,
};

export const adminAuditApi = (tenantId?: string): AuditApi => ({
  catalog: () => request<AuditCatalog>("/admin/audit/catalog"),
  list: (f) => request<AuditEntry[]>(`/admin/audit?${qs({ ...f, tenantId: tenantId ?? f.tenantId }, { limit: "300" })}`),
  exportPath: (f) => `/admin/audit/export?${qs({ ...f, tenantId: tenantId ?? f.tenantId })}`,
});

// ----------------------------------------------------------------- booking

export interface BookingSettings {
  deliveryLeadDays: number;
  updatedAt: string | null;
  updatedBy: string | null;
}

export interface BookingSettingsApi {
  get: () => Promise<BookingSettings>;
  save: (deliveryLeadDays: number) => Promise<BookingSettings>;
}

export const customerBookingSettingsApi: BookingSettingsApi = {
  get: () => request<BookingSettings>("/settings/booking"),
  save: (deliveryLeadDays) => put<BookingSettings>("/settings/booking", { deliveryLeadDays }),
};

export const tenantBookingSettingsApi = (tenantId: string): BookingSettingsApi => ({
  get: () => request<BookingSettings>(`/admin/tenants/${encodeURIComponent(tenantId)}/settings/booking`),
  save: (deliveryLeadDays) => put<BookingSettings>(`/admin/tenants/${encodeURIComponent(tenantId)}/settings/booking`, { deliveryLeadDays }),
});
