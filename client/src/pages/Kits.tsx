import { api } from "../api";
import { Card, Empty, ErrorBanner, Loading, humanise, useAsync } from "../components/ui";

const TONE: Record<string, string> = {
  AVAILABLE: "ok",
  IN_BUILD: "accent",
  DISPATCHED: "accent",
  AT_CUSTOMER: "warn",
  IN_TRANSIT_RETURN: "warn",
  IN_INSPECTION: "warn",
  QUARANTINE: "danger",
};

export default function Kits() {
  const { data, error, loading } = useAsync(() => api.kits(), []);

  return (
    <>
      <div className="topbar">
        <div>
          <h1>Kit instances</h1>
          <div className="topbar-sub">
            Physical trays MedsetGo owns outright. The ERP knows the material; only we know where the tray is.
          </div>
        </div>
      </div>

      <div className="content">
        {error && <ErrorBanner message={error} />}
        <Card flush>
          {loading ? (
            <Loading />
          ) : (data ?? []).length === 0 ? (
            <Empty>No kit instances.</Empty>
          ) : (
            <table>
              <thead>
                <tr>
                  <th>Serial</th>
                  <th>Template</th>
                  <th>State</th>
                  <th>Location</th>
                  <th className="num">Turnaround</th>
                </tr>
              </thead>
              <tbody>
                {(data ?? []).map((k) => (
                  <tr key={k.id}>
                    <td className="mono">{k.serialNumber}</td>
                    <td>
                      <div className="stack">
                        <span>{k.kitTemplateName}</span>
                        <span className="faint mono">{k.kitTemplateId}</span>
                      </div>
                    </td>
                    <td><span className={`pill ${TONE[k.status] ?? ""}`}>{humanise(k.status)}</span></td>
                    <td className="muted">{k.currentLocation}</td>
                    <td className="num muted">{k.turnaroundDays} days</td>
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
