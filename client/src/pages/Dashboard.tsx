import { Link } from "react-router-dom";
import { api } from "../api";
import { useAuth, useCan } from "../auth";
import BookingCard from "../components/BookingCard";
import { daysUntil } from "../components/CaseCard";
import { BOOKING_CATEGORIES, isMyBooking } from "./Bookings";
import Attention from "../components/Attention";
import { Card, ErrorBanner, Empty, ItemSummary, Loading, StagePill, formatDate, humanise, useAsync } from "../components/ui";

/** Customer service's seven stages, and the internal steps that roll up into each. */
const STAGES: { label: string; statuses: string[] }[] = [
  { label: "Booked", statuses: ["BOOKED"] },
  { label: "Reserved", statuses: ["RESERVED"] },
  { label: "Preparing shipment", statuses: ["IN_SET_BUILD", "READY_FOR_DISPATCH"] },
  { label: "Shipped", statuses: ["DISPATCHED", "AT_HOSPITAL"] },
  { label: "Returned", statuses: ["RETURNED"] },
  { label: "Inspection in progress", statuses: ["IN_INSPECTION", "PENDING_RESOLUTION"] },
  { label: "Completed", statuses: ["INSPECTED", "INVOICED", "CLOSED"] },
];

export default function Dashboard() {
  const can = useCan();
  return can("CASE_VIEW") ? <OperationsOverview /> : <BookingOverview />;
}

/** For whoever books but does not run the warehouse: their bookings, in their three statuses. */
function BookingOverview() {
  const can = useCan();
  const { session } = useAuth();
  const me = session?.user;
  const { data, error, loading } = useAsync(() => api.bookings(), []);
  if (loading) return <Loading />;
  if (error) return <div className="content"><ErrorBanner message={error} /></div>;
  const all = (data ?? []).filter((b) => b.status !== "CANCELLED");
  const mine = all.filter((b) => isMyBooking(b, me?.username, me?.partnerId));
  const list = mine.length ? mine : all;
  const upcoming = list.filter((b) => daysUntil(b.surgeryDate) >= 0).sort((a, b) => a.surgeryDate.localeCompare(b.surgeryDate));
  const soon = upcoming.filter((b) => daysUntil(b.surgeryDate) <= 2 && b.status !== "PROVISIONED");

  return (
    <>
      <div className="topbar">
        <div>
          <h1>Overview</h1>
          <div className="topbar-sub">{mine.length ? "Your bookings" : "Bookings"} and how far each one has got.</div>
        </div>
        {can("CASE_BOOK") && <Link to="/bookings/new" className="btn primary">New booking</Link>}
      </div>
      <div className="content">
        {soon.length > 0 && (
          <div className="banner warn">
            <div><strong>{soon.length} booking(s) with surgery within two days</strong> whose material is not delivered yet.</div>
          </div>
        )}
        <div className="grid cols-4">
          {BOOKING_CATEGORIES.map((c) => (
            <Link key={c.key} to={`/bookings?status=${c.key}${mine.length ? "&mine=1" : ""}`} className="card kpi kpi-link">
              <div className="kpi-label">{c.label}</div>
              <div className="kpi-value">{upcoming.filter((b) => b.status === c.key).length}</div>
              <div className="kpi-note">{c.hint}</div>
            </Link>
          ))}
          <div className="card kpi">
            <div className="kpi-label">Surgeries next 7 days</div>
            <div className="kpi-value">{upcoming.filter((b) => daysUntil(b.surgeryDate) < 7).length}</div>
            <div className="kpi-note">Material must be on site</div>
          </div>
        </div>
        <div>
          <div className="spread">
            <h2 className="section-title">Upcoming surgeries</h2>
            <Link to={`/bookings${mine.length ? "?mine=1" : ""}`} className="link">All bookings</Link>
          </div>
          {upcoming.length === 0 ? <Empty>No upcoming bookings.</Empty> : (
            <div className="card-row">{upcoming.slice(0, 8).map((b) => <BookingCard key={b.id} b={b} />)}</div>
          )}
        </div>
      </div>
    </>
  );
}

function OperationsOverview() {
  const can = useCan();
  const { data, error, loading } = useAsync(() => api.dashboard(), []);
  const cases = useAsync(() => api.cases(), []);

  if (loading) return <Loading />;
  if (error) return <div className="content"><ErrorBanner message={error} /></div>;
  if (!data) return null;

  const peak = Math.max(1, ...STAGES.map((st) => st.statuses.reduce((n, x) => n + (data.casesByStatus[x] ?? 0), 0)));

  return (
    <>
      <div className="topbar">
        <div>
          <h1>Overview</h1>
          <div className="topbar-sub">Every reservation in the pipeline, and the kits backing them.</div>
        </div>
        {can("CASE_BOOK") && <Link to="/bookings/new" className="btn primary">New booking</Link>}
      </div>

      <div className="content">
        {cases.data && <Attention cases={cases.data} dashboard={data} />}

        <div className="grid cols-4">
          <div className="card kpi">
            <div className="kpi-label">Reservations</div>
            <div className="kpi-value">{data.totalCases}</div>
            <div className="kpi-note">Across all lifecycle stages</div>
          </div>
          <div className="card kpi">
            <div className="kpi-label">Surgeries next 7 days</div>
            <div className="kpi-value">{data.surgeriesNextSevenDays}</div>
            <div className="kpi-note">Kits that must be on site</div>
          </div>
          <div className="card kpi">
            <div className="kpi-label">Kit instances</div>
            <div className="kpi-value">{data.totalKits}</div>
            <div className="kpi-note">{data.kitsByStatus.AVAILABLE ?? 0} free in the warehouse</div>
          </div>
          <div className={`card kpi ${data.openPendingReservations > 0 ? "alert" : ""}`}>
            <div className="kpi-label">Open pending reservations</div>
            <div className="kpi-value">{data.openPendingReservations}</div>
            <div className="kpi-note">Discrepancies being chased</div>
          </div>
        </div>

        <div className="grid cols-2">
          <Card title="Lifecycle pipeline" subtitle="Where every reservation currently sits">
            <div className="pipeline">
              {STAGES.map((stage) => {
                const count = stage.statuses.reduce((n, st) => n + (data.casesByStatus[st] ?? 0), 0);
                const disputed = data.casesByStatus.PENDING_RESOLUTION ?? 0;
                const tone = stage.statuses.includes("PENDING_RESOLUTION") && disputed > 0 ? "alert" : count === 0 ? "quiet" : "";
                return (
                  <div className="pipeline-row" key={stage.label}>
                    <div className="pipeline-name">{stage.label}</div>
                    <div className="pipeline-track">
                      <div className={`pipeline-fill ${tone}`} style={{ width: `${(count / peak) * 100}%` }} />
                    </div>
                    <div className="pipeline-value">{count}</div>
                  </div>
                );
              })}
            </div>
          </Card>

          <Card title="Kit instances by state" subtitle="Physical location of every tray">
            <div className="pipeline">
              {Object.entries(data.kitsByStatus).map(([status, count]) => (
                <div className="pipeline-row" key={status}>
                  <div className="pipeline-name">{humanise(status)}</div>
                  <div className="pipeline-track">
                    <div
                      className={`pipeline-fill ${status === "QUARANTINE" ? "alert" : count === 0 ? "quiet" : ""}`}
                      style={{ width: `${(count / Math.max(1, data.totalKits)) * 100}%` }}
                    />
                  </div>
                  <div className="pipeline-value">{count}</div>
                </div>
              ))}
            </div>
          </Card>
        </div>

        <Card title="In flight" subtitle="Reservations that still need something to happen" flush>
          {data.upcoming.length === 0 ? (
            <Empty>Nothing in flight.</Empty>
          ) : (
            <div className="table-scroll"><table>
              <thead>
                <tr>
                  <th>Reservation</th>
                  <th>Surgery</th>
                  <th>Hospital</th>
                  <th>Surgeon</th>
                  <th>Items</th>
                  <th>Status</th>
                </tr>
              </thead>
              <tbody>
                {data.upcoming.map((c) => (
                  <tr key={c.id} className="clickable">
                    <td>
                      <Link to={`/reservations/${c.id}`} className="mono">{c.caseNumber}</Link>
                    </td>
                    <td>{formatDate(c.surgeryDate)}</td>
                    <td>{c.hospitalName}</td>
                    <td className="muted">{c.surgeonName}</td>
                    <td><ItemSummary items={c.items} /></td>
                    <td><StagePill stage={c.stage} label={c.stageLabel} /></td>
                  </tr>
                ))}
              </tbody>
            </table></div>
          )}
        </Card>
      </div>
    </>
  );
}
