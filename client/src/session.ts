/**
 * The signed-in session, kept in localStorage so a reload does not sign the
 * user out. A 401 from any call clears it, which sends the app back to login.
 */
export type Role = "ADMIN" | "CUSTOMER";

export interface SessionUser {
  username: string;
  displayName: string;
  role: Role;
  tenantId: string | null;
  tenantName: string | null;
  roles: string[];
  permissions: string[];
  partnerId: string | null;
  /** Holds the customer administrator role: may grant any permission, including booking. */
  administrator?: boolean;
}

export interface Session {
  token: string;
  user: SessionUser;
}

const KEY = "medsetgo.session";
type Listener = (session: Session | null) => void;
const listeners = new Set<Listener>();

export function readSession(): Session | null {
  try {
    const raw = localStorage.getItem(KEY);
    return raw ? (JSON.parse(raw) as Session) : null;
  } catch {
    return null;
  }
}

export function writeSession(session: Session | null) {
  try {
    if (session) localStorage.setItem(KEY, JSON.stringify(session));
    else localStorage.removeItem(KEY);
  } catch {
    // Private mode: the session simply lasts as long as the tab.
  }
  listeners.forEach((l) => l(session));
}

export function onSessionChange(listener: Listener) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

export function currentToken(): string | null {
  return readSession()?.token ?? null;
}
