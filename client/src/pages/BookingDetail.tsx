import { Fragment, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { api } from "../api";
import { useCan } from "../auth";
import Comments from "../components/Comments";
import { BookingStatusPill, Card, ErrorBanner, KindTag, Loading, Meta, StagePill, formatDate, formatDateTime, useAsync } from "../components/ui";
import { BOOKING_CATEGORIES } from "./Bookings";

/**
 * One booking. The rep sees the order and how far each item has got in their
 * own words; customer service sees the reservations behind it and can open each.
 */
export default function BookingDetail() {
  const { id = "" } = useParams();
  const can = useCan();
  const booking = useAsync(() => api.booking(id), [id]);
  const [open, setOpen] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const staff = can("CASE_VIEW");

  if (booking.error) return <div className="content"><ErrorBanner message={booking.error} /></div>;
  if (!booking.data) return <Loading />;
  const b = booking.data;
  const step = BOOKING_CATEGORIES.findIndex((c) => c.key === b.status);

  async function cancel() {
    const reason = window.prompt(`Cancel booking ${b.bookingNumber}? Items that have not shipped are cancelled. Reason:`, "Surgery cancelled");
    if (reason === null) return;
    setBusy(true);
    setError(null);
    try {
      await api.cancelBooking(b.id, reason);
      booking.reload();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <div className="topbar">
        <div>
          <div className="crumbs"><Link to="/bookings">Bookings</Link> /</div>
          <div className="row">
            <h1 className="mono">{b.bookingNumber}</h1>
            <BookingStatusPill status={b.status} label={b.statusLabel} title={b.statusDescription} />
          </div>
          <div className="topbar-sub">{b.statusDescription}</div>
        </div>
        {can("CASE_CANCEL") && b.cancellable && (
          <button className="btn danger" disabled={busy} onClick={cancel}>Cancel booking</button>
        )}
      </div>
      <div className="content">
        {error && <ErrorBanner message={error} />}

        {b.status !== "CANCELLED" && (
          <div className="steps-bar">
            {BOOKING_CATEGORIES.map((c, i) => (
              <div key={c.key} className={`step ${i < step ? "done" : i === step ? "current" : ""}`}>
                <span className="step-dot">{i < step ? "✓" : i + 1}</span>
                <span><strong>{c.label}</strong><span className="faint">{c.hint}</span></span>
              </div>
            ))}
          </div>
        )}

        <Card>
          <div className="meta-grid">
            <Meta label="Hospital" value={b.hospitalName} />
            <Meta label="Surgeon" value={b.surgeonName} />
            <Meta label="Representative" value={b.repName} />
            <Meta label="Patient" value={b.patientName ? <>{b.patientName}{b.patientId && <span className="faint"> · {b.patientId}</span>}</> : "—"} />
            <Meta label="Surgery date" value={formatDate(b.surgeryDate)} />
            <Meta label="Delivery date" value={formatDate(b.deliveryDate)} />
            <Meta label="Booked" value={<>{formatDateTime(b.createdAt)}{b.bookedBy && <span className="faint"> · {b.bookedBy}</span>}</>} />
          </div>
          {b.reference && <div className="banner info" style={{ marginTop: 16 }}><strong>Reference:</strong>&nbsp;{b.reference}</div>}
        </Card>

        <Card
          title={`Items · ${b.reservations.length}`}
          subtitle={staff ? "One reservation per item, each processed on its own." : "Each item is allocated and delivered on its own."}
          flush
        >
          <table>
            <thead>
              <tr>
                <th>Item</th>
                <th className="num">Qty</th>
                {staff && <th>Reservation</th>}
                <th>Status</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {b.reservations.map((r) => (
                <Fragment key={r.id}>
                  <tr>
                    <td>
                      <div className="row"><KindTag kind={r.itemKind} /> <span>{r.itemName}</span></div>
                      {r.openDemands > 0 && <div className="faint warn-text">{r.openDemands} short — being made ready</div>}
                      {r.trayCount > 0 && <div className="faint">{r.reservedTrays} of {r.trayCount} tray(s) allocated</div>}
                    </td>
                    <td className="num">{r.quantity}</td>
                    {staff && <td><Link className="mono link" to={`/reservations/${r.id}`}>{r.reservationNumber}</Link></td>}
                    <td>
                      {staff
                        ? <StagePill stage={r.stage} label={r.stageLabel} />
                        : <BookingStatusPill status={r.repStatus} label={r.repStatusLabel} />}
                    </td>
                    <td style={{ textAlign: "right" }}>
                      <button className="btn sm" onClick={() => setOpen(open === r.id ? null : r.id)}>
                        {open === r.id ? "Hide comments" : "Comments"}
                      </button>
                    </td>
                  </tr>
                  {open === r.id && (
                    <tr className="detail-row">
                      <td colSpan={staff ? 5 : 4}><Comments caseId={r.id} /></td>
                    </tr>
                  )}
                </Fragment>
              ))}
            </tbody>
          </table>
        </Card>
      </div>
    </>
  );
}
