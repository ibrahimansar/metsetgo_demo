import type {
  AppConfig,
  Booking,
  BuildLine,
  CaseDetail,
  CaseSummary,
  Dashboard,
  DemandRequest,
  HospitalResponse,
  InspectionLine,
  ItemAvailability,
  IntegrationBinding,
  KitInstance,
  KitTemplate,
  MaterialRef,
  PartnerRef,
  PendingReservation,
} from "./types";
import { currentToken, writeSession, type Session, type SessionUser } from "./session";

export class ApiError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

export async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const token = currentToken();
  const response = await fetch(`/api${path}`, {
    ...init,
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(init?.headers ?? {}),
    },
  });

  // An expired or revoked session: drop it and let the router send us to login.
  if (response.status === 401 && token && !path.startsWith("/auth/")) {
    writeSession(null);
  }

  if (!response.ok) {
    let message = `${response.status} ${response.statusText}`;
    try {
      const body = await response.json();
      if (body?.message) message = body.message;
    } catch {
      // A non-JSON error body is not worth surfacing over the status line.
    }
    throw new ApiError(response.status, message);
  }

  if (response.status === 204) return undefined as T;
  return (await response.json()) as T;
}

export const post = <T,>(path: string, body?: unknown) =>
  request<T>(path, { method: "POST", body: JSON.stringify(body ?? {}) });

export const put = <T,>(path: string, body: unknown) =>
  request<T>(path, { method: "PUT", body: JSON.stringify(body) });

export const del = <T,>(path: string) => request<T>(path, { method: "DELETE" });

export const api = {
  login: (username: string, password: string) =>
    post<Session>("/auth/login", { username, password }),
  logout: () => post<void>("/auth/logout"),
  me: () => request<SessionUser>("/me"),

  config: () => request<AppConfig>("/config"),
  dashboard: () => request<Dashboard>("/dashboard"),

  kitTemplates: () => request<KitTemplate[]>("/master/kit-templates"),
  kitTemplate: (id: string) => request<KitTemplate>(`/master/kit-templates/${id}`),
  materials: () => request<MaterialRef[]>("/master/materials"),

  partners: (type?: string) =>
    request<PartnerRef[]>(`/master/partners${type ? `?type=${type}` : ""}`),

  kits: () => request<KitInstance[]>("/kits"),
  bindings: () => request<IntegrationBinding[]>("/integration/bindings"),

  checkAvailability: (surgeryDate: string, items: { itemType: string; itemId: string; quantity: number }[]) =>
    post<ItemAvailability[]>("/availability/check", { surgeryDate, items }),

  cases: (status?: string[]) =>
    request<CaseSummary[]>(`/cases${status?.length ? `?status=${status.join(",")}` : ""}`),
  caseDetail: (id: string) => request<CaseDetail>(`/cases/${id}`),

  bookings: () => request<Booking[]>("/bookings"),
  booking: (id: string) => request<Booking>(`/bookings/${id}`),
  createBooking: (body: {
    hospitalId: string;
    surgeonId: string;
    repId: string;
    patientName: string;
    patientId: string;
    reference: string;
    surgeryDate: string;
    deliveryDate: string;
    items: { itemType: string; itemId: string; quantity: number }[];
  }) => post<Booking>("/bookings", body),
  cancelBooking: (id: string, reason: string) => post<Booking>(`/bookings/${id}/cancel`, { reason }),
  bookingSettings: () => request<{ deliveryLeadDays: number; updatedAt: string | null; updatedBy: string | null }>("/settings/booking"),
  saveBookingSettings: (deliveryLeadDays: number) =>
    put<{ deliveryLeadDays: number; updatedAt: string | null; updatedBy: string | null }>("/settings/booking", { deliveryLeadDays }),

  reserve: (id: string) => post<CaseSummary>(`/cases/${id}/reserve`),

  startBuild: (id: string) => post<CaseSummary>(`/cases/${id}/set-build/start`),
  autoPick: (id: string) => post<BuildLine[]>(`/cases/${id}/set-build/auto-pick`),
  updateBuildLine: (
    id: string,
    lineId: string,
    body: { pickedQuantity: number; lotNumber: string | null; expiryDate: string | null },
  ) => put<BuildLine>(`/cases/${id}/set-build/lines/${lineId}`, body),
  completeBuild: (id: string) => post<CaseSummary>(`/cases/${id}/set-build/complete`),

  dispatch: (id: string) => post<CaseSummary>(`/cases/${id}/dispatch`),
  deliver: (id: string) => post<CaseSummary>(`/cases/${id}/deliver`),
  receiveReturn: (id: string) => post<CaseSummary>(`/cases/${id}/return`),

  startInspection: (id: string) => post<CaseSummary>(`/cases/${id}/inspection/start`),
  updateInspectionLine: (
    id: string,
    lineId: string,
    body: { returnedQuantity: number; consumedQuantity: number; damagedQuantity: number },
  ) => put<InspectionLine>(`/cases/${id}/inspection/lines/${lineId}`, body),
  completeInspection: (id: string) => post<CaseSummary>(`/cases/${id}/inspection/complete`),

  invoice: (id: string) => post<CaseSummary>(`/cases/${id}/invoice`),
  close: (id: string) => post<CaseSummary>(`/cases/${id}/close`),
  cancel: (id: string, reason: string) => post<CaseSummary>(`/cases/${id}/cancel`, { reason }),

  // Test affordances; only mounted when the server has them enabled.
  advanceTo: (id: string, status: string) =>
    post<CaseSummary>(`/cases/${id}/demo/advance-to`, { status }),
  forceStatus: (id: string, status: string) =>
    post<CaseSummary>(`/cases/${id}/demo/force-status`, { status }),

  demands: (openOnly = true) => request<DemandRequest[]>(`/demands?openOnly=${openOnly}`),
  acknowledgeDemand: (id: string) => post<DemandRequest>(`/demands/${id}/acknowledge`),
  markDemandReady: (id: string, note: string) => post<DemandRequest>(`/demands/${id}/ready`, { note }),
  rejectDemand: (id: string, reason: string) => post<DemandRequest>(`/demands/${id}/reject`, { reason }),

  pendingReservations: (openOnly = true) =>
    request<PendingReservation[]>(`/pending-reservations?openOnly=${openOnly}`),
  respondToPending: (id: string, response: HospitalResponse, note: string) =>
    post<PendingReservation>(`/pending-reservations/${id}/respond`, { response, note }),
};
