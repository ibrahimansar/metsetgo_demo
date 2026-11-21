import { createContext, useContext, useEffect, useState } from "react";
import type { ReactNode } from "react";
import { api } from "./api";
import { onSessionChange, readSession, writeSession, type Session } from "./session";

interface AuthValue {
  session: Session | null;
  signIn: (username: string, password: string) => Promise<Session>;
  signOut: () => Promise<void>;
}

const AuthContext = createContext<AuthValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(() => readSession());

  useEffect(() => {
    const off = onSessionChange(setSession);
    return () => {
      off();
    };
  }, []);

  // Roles can change while someone is signed in: re-read who we are on load and on focus.
  useEffect(() => {
    if (!session || session.user.role !== "CUSTOMER") return;
    const refresh = () => {
      api
        .me()
        .then((user) => {
          const current = readSession();
          if (current && JSON.stringify(current.user) !== JSON.stringify(user)) writeSession({ ...current, user });
        })
        .catch(() => undefined);
    };
    refresh();
    window.addEventListener("focus", refresh);
    const timer = setInterval(refresh, 30000);
    return () => {
      window.removeEventListener("focus", refresh);
      clearInterval(timer);
    };
  }, [session?.token]); // eslint-disable-line react-hooks/exhaustive-deps

  async function signIn(username: string, password: string) {
    const result = await api.login(username, password);
    writeSession(result);
    return result;
  }

  async function signOut() {
    try {
      await api.logout();
    } catch {
      // Signing out locally is what matters; the server token expires on its own.
    }
    writeSession(null);
  }

  return <AuthContext.Provider value={{ session, signIn, signOut }}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthValue {
  const value = useContext(AuthContext);
  if (!value) throw new Error("useAuth outside AuthProvider");
  return value;
}

/** What the signed-in user may do. The server enforces the same rules; this only hides what would be refused. */
export function useCan() {
  const { session } = useAuth();
  const granted = new Set(session?.user.permissions ?? []);
  const admin = session?.user.role === "ADMIN";
  return (...permissions: string[]) => admin || permissions.some((p) => granted.has(p));
}
