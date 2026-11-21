import { api } from "../api";
import { Card, ErrorBanner, Loading, humanise, useAsync } from "../components/ui";

/**
 * Read-only for customers: which system feeds each part of the product. The
 * wiring itself is configured by the MedsetGo administrator, per customer.
 */
export default function Integration() {
  const { data, error, loading } = useAsync(() => api.bindings(), []);
  const kits = useAsync(() => api.kitTemplates(), []);

  return (
    <>
      <div className="topbar">
        <div>
          <h1>Data sources</h1>
          <div className="topbar-sub">
            Where your master data comes from and where postings go. Managed by your MedsetGo administrator.
          </div>
        </div>
      </div>

      <div className="content">
        {error && <ErrorBanner message={error} />}

        <div className="banner info">
          <div>
            <strong>MedsetGo owns the process, not the master data.</strong>
            <div style={{ marginTop: 4 }}>
              Bookings, reservations, set builds, inspections and pending reservations live here. Materials,
              partners and stock are mirrored from your systems; goods movements and billing documents are posted
              back into them.
            </div>
          </div>
        </div>

        {loading ? (
          <Loading />
        ) : (
          <div className="grid cols-2">
            {(data ?? []).map((b) => (
              <Card key={b.capability} title={humanise(b.capability)} subtitle={b.description}>
                <div className="spread">
                  <span className="faint">Served by</span>
                  <span className={`pill ${b.activeConnector === "api" ? "ok" : "accent"}`}>
                    {b.activeConnector === "api" ? "Your system (live integration)" : "Demo data"}
                  </span>
                </div>
              </Card>
            ))}
          </div>
        )}

        <Card title="Kit templates" subtitle="Mirrored from your catalogue — read only, never edited here" flush>
          {kits.loading ? (
            <Loading />
          ) : (
            <table>
              <thead>
                <tr>
                  <th>Id</th>
                  <th>Name</th>
                  <th>Specialty</th>
                  <th className="num">BOM lines</th>
                  <th className="num">Implant lines</th>
                  <th className="num">Turnaround</th>
                </tr>
              </thead>
              <tbody>
                {(kits.data ?? []).map((t) => (
                  <tr key={t.id}>
                    <td className="mono">{t.id}</td>
                    <td>{t.name}</td>
                    <td className="muted">{humanise(t.specialty)}</td>
                    <td className="num">{t.bom.length}</td>
                    <td className="num">{t.bom.filter((b) => b.type === "IMPLANT").length}</td>
                    <td className="num muted">{t.turnaroundDays} days</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </Card>
      </div>
    </>
  );
}
