import { post, put, request } from "../api";
import { readSession } from "../session";

export interface NotificationItem {
  id: string;
  category: string;
  severity: "INFO" | "SUCCESS" | "WARNING" | "CRITICAL";
  title: string;
  body: string;
  link: string | null;
  caseId: string | null;
  caseNumber: string | null;
  actor: string | null;
  createdAt: string;
  read: boolean;
}

export interface Inbox {
  unread: number;
  items: NotificationItem[];
}

export interface Preference {
  category: string;
  label: string;
  description: string;
  inApp: boolean;
  email: boolean;
  defaultInApp: boolean;
  defaultEmail: boolean;
}

export interface Profile {
  username: string;
  displayName: string;
  email: string | null;
  partnerId: string | null;
  tenantName: string | null;
  roles: string[];
  permissions: string[];
}

export interface Comment {
  id: string;
  author: string;
  authorName: string;
  body: string;
  createdAt: string;
  mentions: string[];
}

export interface Colleague {
  username: string;
  displayName: string;
  roles: string[];
}

export interface OutboxMessage {
  id: string;
  tenantId: string | null;
  recipient: string;
  toAddress: string;
  subject: string;
  body: string;
  status: string;
  attempts: number;
  createdAt: string;
  sentAt: string | null;
}

/** Admins live under /api/admin; the same endpoints exist on both sides. */
const base = () => (readSession()?.user.role === "ADMIN" ? "/admin" : "");

export const notifyApi = {
  inbox: (unreadOnly = false, limit = 50) => request<Inbox>(`${base()}/notifications?unreadOnly=${unreadOnly}&limit=${limit}`),
  read: (id: string) => post<void>(`${base()}/notifications/${id}/read`),
  readAll: () => post<{ updated: number }>(`${base()}/notifications/read-all`),
  preferences: () => request<Preference[]>(`${base()}/notifications/preferences`),
  savePreferences: (body: { category: string; inApp: boolean; email: boolean }[]) =>
    put<Preference[]>(`${base()}/notifications/preferences`, body),
  profile: () => request<Profile>(`${base()}/profile`),
  saveProfile: (body: { displayName?: string; email?: string; currentPassword?: string; newPassword?: string }) =>
    put<Profile>(`${base()}/profile`, body),
  directory: () => request<Colleague[]>("/team/directory"),
  comments: (caseId: string) => request<Comment[]>(`/cases/${caseId}/comments`),
  addComment: (caseId: string, body: string) => post<Comment>(`/cases/${caseId}/comments`, { body }),
  outbox: () => request<OutboxMessage[]>("/admin/outbox?limit=200"),
};

export const CATEGORY_ICON: Record<string, string> = {
  BOOKINGS: "📋",
  RESERVATIONS: "🔒",
  WAREHOUSE: "📦",
  ON_DEMAND: "⚡",
  DELIVERY: "🚚",
  FINANCE: "💶",
  CANCELLATIONS: "✕",
  REMINDERS: "⏰",
  COMMENTS: "💬",
  MENTIONS: "@",
  INTEGRATION: "⚠",
};
