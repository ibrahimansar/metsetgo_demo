import { useMemo, useState } from "react";
import { Card, ErrorBanner, Loading, formatDateTime, useAsync } from "../components/ui";
import type { CurrencyApi, CurrencySettings } from "./api";

/**
 * A customer's currency: what it bills in, how amounts are written, and the
 * rates for prices that arrive in other currencies.
 */
export default function CurrencySettingsPanel({ api, editable }: { api: CurrencyApi; editable: boolean }) {
  const catalog = useAsync(() => api.catalog(), []);
  const current = useAsync(() => api.get(), []);
  const [draft, setDraft] = useState<Partial<CurrencySettings>>({});
  const [rateCode, setRateCode] = useState("");
  const [rateValue, setRateValue] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const s = current.data;
  const value = { ...s, ...draft } as CurrencySettings;
  const baseChanging = !!s && !!draft.baseCurrency && draft.baseCurrency !== s.baseCurrency;
  const dirty = !!s && (["baseCurrency", "locale", "rounding", "showOriginal"] as const).some((k) => draft[k] !== undefined && draft[k] !== s[k]);

  const preview = useMemo(() => {
    if (!s) return "";
    try {
      return new Intl.NumberFormat(value.locale, { style: "currency", currency: value.baseCurrency }).format(1234567.891);
    } catch {
      return "—";
    }
  }, [s, value.locale, value.baseCurrency]);

  async function act(work: () => Promise<CurrencySettings>, done: string) {
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      await work();
      setDraft({});
      current.reload();
      setNotice(done);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  if (current.error) return <ErrorBanner message={current.error} />;
  if (!s || !catalog.data) return <Loading />;
  const c = catalog.data;
  const known = new Set(c.common.map((x) => x.code));
  const others = c.all.filter((x) => !known.has(x.code));

  const currencyOptions = (exclude?: string) => (
    <>
      <optgroup label="Common">
        {c.common.filter((x) => x.code !== exclude).map((x) => <option key={x.code} value={x.code}>{x.code} — {x.name}</option>)}
      </optgroup>
      <optgroup label="All ISO 4217">
        {others.filter((x) => x.code !== exclude).map((x) => <option key={x.code} value={x.code}>{x.code} — {x.name}</option>)}
      </optgroup>
    </>
  );

  return (
    <div className="stack-lg">
      {error && <ErrorBanner message={error} />}
      {notice && <div className="banner info">{notice}</div>}
      <div className="two-col currency-cols">
        <Card title="Billing currency" subtitle="Every billable amount is converted into this before it is invoiced.">
          <div className="form-grid">
            <div className="field">
              <label>Base currency</label>
              <select value={value.baseCurrency} disabled={!editable} onChange={(e) => setDraft({ ...draft, baseCurrency: e.target.value })}>
                {currencyOptions()}
              </select>
            </div>
            <div className="field">
              <label>Number format</label>
              <select value={value.locale} disabled={!editable} onChange={(e) => setDraft({ ...draft, locale: e.target.value })}>
                {c.locales.map((l) => <option key={l.tag} value={l.tag}>{l.name} — {l.sample}</option>)}
              </select>
            </div>
            <div className="field">
              <label>Rounding after conversion</label>
              <select value={value.rounding} disabled={!editable} onChange={(e) => setDraft({ ...draft, rounding: e.target.value })}>
                {c.roundingModes.map((m) => <option key={m} value={m}>{m.toLowerCase().replace("_", " ")}{m === "HALF_EVEN" ? " (banker's)" : ""}</option>)}
              </select>
            </div>
            <div className="field">
              <label>Converted lines</label>
              <label className="check">
                <input type="checkbox" checked={value.showOriginal} disabled={!editable} onChange={(e) => setDraft({ ...draft, showOriginal: e.target.checked })} />
                Show the original price and rate
              </label>
            </div>
            <div className="span-2 money-preview">
              <span className="faint">Amounts will read</span> <strong>{preview}</strong>
            </div>
          </div>
          {baseChanging && s.rates.length > 0 && (
            <div className="banner warn" style={{ marginTop: 12 }}>
              Changing the base currency removes the {s.rates.length} exchange rate(s) below: they are quoted against {s.baseCurrency}.
              Lines already billed keep the currency they were billed in.
            </div>
          )}
          {editable && (
            <div className="btn-row" style={{ marginTop: 14 }}>
              <button className="btn primary" disabled={!dirty || busy}
                onClick={() => act(() => api.update({ baseCurrency: draft.baseCurrency, locale: draft.locale, rounding: draft.rounding, showOriginal: draft.showOriginal }),
                  "Currency settings saved. Everyone sees the new format on their next page load.")}>
                Save
              </button>
              {dirty && <button className="btn" onClick={() => setDraft({})}>Discard</button>}
            </div>
          )}
          <div className="faint" style={{ marginTop: 10 }}>
            Last changed {formatDateTime(s.updatedAt)}{s.updatedBy ? ` by ${s.updatedBy}` : ""}.
          </div>
        </Card>

        <Card title="Exchange rates" subtitle={`For catalogue prices in other currencies. 1 unit of the currency = rate × ${s.baseCurrency}.`} flush>
          <table>
            <thead>
              <tr><th>Currency</th><th className="num">Rate</th><th /></tr>
            </thead>
            <tbody>
              {s.rates.length === 0 && (
                <tr><td colSpan={3} className="faint">No rates. Prices in a currency other than {s.baseCurrency} will refuse to bill until one is added.</td></tr>
              )}
              {s.rates.map((r) => (
                <tr key={r.currency}>
                  <td>
                    <div><strong className="mono">{r.currency}</strong> <span className="faint">{r.name}</span></div>
                    <div className="faint" style={{ fontSize: 11.5 }}>Updated {formatDateTime(r.updatedAt)}{r.updatedBy ? ` · ${r.updatedBy}` : ""}</div>
                  </td>
                  <td className="num mono nowrap">
                    <div>1 {r.currency} = {r.rate} {s.baseCurrency}</div>
                    <div className="faint" style={{ fontSize: 11.5 }}>1 {s.baseCurrency} = {r.inverse} {r.currency}</div>
                  </td>
                  <td style={{ textAlign: "right" }}>
                    {editable && (
                      <div className="btn-row" style={{ justifyContent: "flex-end" }}>
                        <button className="btn sm" onClick={() => { setRateCode(r.currency); setRateValue(String(r.rate)); }}>Edit</button>
                        <button className="btn sm danger" disabled={busy}
                          onClick={() => window.confirm(`Remove the ${r.currency} rate?`) && act(() => api.removeRate(r.currency), `${r.currency} rate removed.`)}>
                          Remove
                        </button>
                      </div>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          {editable && (
            <form className="card-foot rate-form" onSubmit={(e) => {
              e.preventDefault();
              act(() => api.setRate(rateCode, rateValue), `1 ${rateCode} = ${rateValue} ${s.baseCurrency} saved.`).then(() => { setRateCode(""); setRateValue(""); });
            }}>
              <span className="faint">1</span>
              <select value={rateCode} onChange={(e) => setRateCode(e.target.value)} required>
                <option value="">currency…</option>
                {currencyOptions(s.baseCurrency)}
              </select>
              <span className="faint">=</span>
              <input type="number" step="any" min="0" value={rateValue} onChange={(e) => setRateValue(e.target.value)} placeholder="rate" required />
              <span className="faint">{s.baseCurrency}</span>
              <button className="btn primary" type="submit" disabled={busy || !rateCode || !rateValue}>Set rate</button>
            </form>
          )}
        </Card>
      </div>
    </div>
  );
}
