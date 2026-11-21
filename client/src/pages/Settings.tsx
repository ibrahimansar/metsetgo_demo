import { useCan } from "../auth";
import CurrencySettingsPanel from "../settings/CurrencySettingsPanel";
import AuditLog from "../settings/AuditLog";
import { customerAuditApi, customerBookingSettingsApi, customerCurrencyApi } from "../settings/api";
import BookingSettingsCard from "../settings/BookingSettingsCard";

export function SettingsPage() {
  const can = useCan();
  return (
    <>
      <div className="topbar">
        <div>
          <h1>Bookings &amp; currency</h1>
          <div className="topbar-sub">How new bookings are proposed, the currency you bill in, and exchange rates.</div>
        </div>
      </div>
      <div className="content">
        {!can("SETTINGS_MANAGE") && <div className="banner info">Read only — changing these needs the “Manage settings” permission.</div>}
        <BookingSettingsCard api={customerBookingSettingsApi} editable={can("SETTINGS_MANAGE")} />
        <CurrencySettingsPanel api={customerCurrencyApi} editable={can("SETTINGS_MANAGE")} />
      </div>
    </>
  );
}

export function AuditPage() {
  return (
    <>
      <div className="topbar">
        <div>
          <h1>Audit log</h1>
          <div className="topbar-sub">Every change to users, roles, settings and your integration — including those made by MedsetGo staff.</div>
        </div>
      </div>
      <div className="content">
        <AuditLog api={customerAuditApi} />
      </div>
    </>
  );
}
