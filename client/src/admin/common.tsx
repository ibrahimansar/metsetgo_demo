import { createContext, useContext, useState } from "react";
import type { ReactNode } from "react";
import type { Catalog, EntityInfo, EntityName } from "./types";

export const CatalogContext = createContext<Catalog | null>(null);

export function useCatalog(): Catalog {
  const catalog = useContext(CatalogContext);
  if (!catalog) throw new Error("Catalog not loaded");
  return catalog;
}

export function useEntity(name: EntityName | null | undefined): EntityInfo | undefined {
  const catalog = useCatalog();
  return catalog.entities.find((e) => e.name === name);
}

export function RunStatus({ status }: { status: string | null | undefined }) {
  if (!status) return <span className="pill">never run</span>;
  const tone = status === "SUCCESS" ? "ok" : status === "PARTIAL" ? "warn" : status === "FAILED" ? "danger" : "info";
  return (
    <span className={`pill ${tone}`}>
      <span className="pill-dot" />
      {status.charAt(0) + status.slice(1).toLowerCase()}
    </span>
  );
}

export function DirectionTag({ direction }: { direction: "INBOUND" | "OUTBOUND" }) {
  return (
    <span className={`tag ${direction === "INBOUND" ? "tag-in" : "tag-out"}`}>
      {direction === "INBOUND" ? "← pull" : "push →"}
    </span>
  );
}

export function timeAgo(iso: string | null | undefined): string {
  if (!iso) return "—";
  const seconds = Math.round((Date.now() - new Date(iso).getTime()) / 1000);
  if (seconds < 0) {
    const ahead = -seconds;
    if (ahead < 60) return `in ${ahead}s`;
    if (ahead < 3600) return `in ${Math.round(ahead / 60)} min`;
    return `in ${Math.round(ahead / 3600)} h`;
  }
  if (seconds < 60) return `${seconds}s ago`;
  if (seconds < 3600) return `${Math.round(seconds / 60)} min ago`;
  if (seconds < 86400) return `${Math.round(seconds / 3600)} h ago`;
  return `${Math.round(seconds / 86400)} d ago`;
}

export function Field({ label, hint, children, wide }: { label: string; hint?: ReactNode; children: ReactNode; wide?: boolean }) {
  return (
    <div className={`field ${wide ? "span-2" : ""}`}>
      <label>{label}</label>
      {children}
      {hint && <div className="field-hint">{hint}</div>}
    </div>
  );
}

/** A textarea for a JSON object; shows a parse error inline instead of letting the server reject it. */
export function JsonInput({
  value,
  onChange,
  placeholder,
  rows = 3,
  objectOnly = true,
}: {
  value: string;
  onChange: (v: string) => void;
  placeholder?: string;
  rows?: number;
  objectOnly?: boolean;
}) {
  let error: string | null = null;
  if (value.trim()) {
    try {
      const parsed = JSON.parse(value);
      if (objectOnly && (typeof parsed !== "object" || Array.isArray(parsed) || parsed === null)) error = "Must be a JSON object";
    } catch (e) {
      error = (e as Error).message;
    }
  }
  return (
    <>
      <textarea
        className={`code ${error ? "invalid" : ""}`}
        rows={rows}
        value={value}
        placeholder={placeholder}
        spellCheck={false}
        onChange={(e) => onChange(e.target.value)}
      />
      {error && <div className="field-error">{error}</div>}
    </>
  );
}

export function Tabs<T extends string>({
  tabs,
  active,
  onChange,
}: {
  tabs: { id: T; label: ReactNode }[];
  active: T;
  onChange: (id: T) => void;
}) {
  return (
    <div className="tabs" role="tablist">
      {tabs.map((t) => (
        <button
          key={t.id}
          role="tab"
          aria-selected={t.id === active}
          className={`tab ${t.id === active ? "on" : ""}`}
          onClick={() => onChange(t.id)}
        >
          {t.label}
        </button>
      ))}
    </div>
  );
}

/** Wraps an async action with busy and error state, so every button behaves the same. */
export function useAction() {
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  async function run<T>(key: string, work: () => Promise<T>): Promise<T | undefined> {
    setBusy(key);
    setError(null);
    try {
      return await work();
    } catch (e) {
      setError((e as Error).message);
      return undefined;
    } finally {
      setBusy(null);
    }
  }
  return { busy, error, setError, run };
}

export function CodeBlock({ children, maxHeight = 320 }: { children: ReactNode; maxHeight?: number }) {
  return (
    <pre className="code-block" style={{ maxHeight }}>
      {children}
    </pre>
  );
}

export const emptyToNull = (s: string | null | undefined) => (s && s.trim() ? s : null);
