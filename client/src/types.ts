export type CaseStatus =
  | "BOOKED"
  | "RESERVED"
  | "IN_SET_BUILD"
  | "READY_FOR_DISPATCH"
  | "DISPATCHED"
  | "AT_HOSPITAL"
  | "RETURNED"
  | "IN_INSPECTION"
  | "PENDING_RESOLUTION"
  | "INSPECTED"
  | "INVOICED"
  | "CLOSED"
  | "CANCELLED";

export type MaterialType = "INSTRUMENT" | "IMPLANT";

export type CaseItemType = "KIT" | "MATERIAL";

export interface CaseItemLine {
  itemType: CaseItemType;
  itemName: string;
  quantity: number;
  itemKind?: string;
}

export interface ItemAvailability {
  itemType: CaseItemType;
  itemId: string;
  itemName: string;
  quantity: number;
  available: boolean;
}

export interface CaseKit {
  id: string;
  kitTemplateId: string;
  kitTemplateName: string;
  sequence: number;
  label: string;
  kitInstanceSerial: string | null;
}

export interface CaseSummary {
  id: string;
  caseNumber: string;
  hospitalName: string;
  surgeonName: string;
  repName: string;
  items: CaseItemLine[];
  trayCount: number;
  surgeryDate: string;
  status: CaseStatus;
  statusDescription: string;
  updatedAt: string;
  repId: string | null;
  bookedBy: string | null;
  reservedTrays: number;
  openDemands: number;
  bookingId: string | null;
  bookingNumber: string | null;
  patientName: string | null;
  deliveryDate: string | null;
  stage: ReservationStage;
  stageLabel: string;
}

/** A reservation as customer service sees it. */
export type ReservationStage =
  | "BOOKED"
  | "RESERVED"
  | "PREPARING_SHIPMENT"
  | "SHIPPED"
  | "RETURNED"
  | "INSPECTION_IN_PROGRESS"
  | "COMPLETED"
  | "CANCELLED";

/** A booking as the sales rep sees it. */
export type BookingStatus = "BOOKING_REQUESTED" | "RESERVED" | "PROVISIONED" | "CANCELLED";

export type ItemKind = "KIT" | "IMPLANT" | "INSTRUMENT" | "MATERIAL";

export interface BookingReservation {
  id: string;
  reservationNumber: string;
  itemName: string;
  itemKind: ItemKind;
  quantity: number;
  status: CaseStatus;
  stage: ReservationStage;
  stageLabel: string;
  repStatus: BookingStatus;
  repStatusLabel: string;
  trayCount: number;
  reservedTrays: number;
  openDemands: number;
}

export interface Booking {
  id: string;
  bookingNumber: string;
  hospitalName: string;
  surgeonName: string;
  repId: string;
  repName: string;
  patientName: string | null;
  patientId: string | null;
  reference: string | null;
  surgeryDate: string;
  deliveryDate: string;
  status: BookingStatus;
  statusLabel: string;
  statusDescription: string;
  bookedBy: string | null;
  createdAt: string;
  cancellable: boolean;
  reservations: BookingReservation[];
}

export interface BuildLine {
  id: string;
  caseKitId: string;
  materialId: string;
  materialName: string;
  materialType: MaterialType;
  critical: boolean;
  expectedQuantity: number;
  pickedQuantity: number;
  lotNumber: string | null;
  expiryDate: string | null;
}

export interface InspectionLine {
  id: string;
  caseKitId: string;
  materialId: string;
  materialName: string;
  materialType: MaterialType;
  dispatchedQuantity: number;
  returnedQuantity: number;
  consumedQuantity: number;
  damagedQuantity: number;
  missingQuantity: number;
  reconciled: boolean;
}

export type HospitalResponse =
  | "WILL_RETURN"
  | "FOUND_AND_RETURNED"
  | "LOST"
  | "DAMAGED_IN_THEATRE"
  | "USED_IN_SURGERY";

export interface PendingReservation {
  id: string;
  caseId: string;
  caseNumber: string;
  hospitalName: string;
  caseKitId: string;
  caseKitLabel: string;
  materialId: string;
  materialName: string;
  quantity: number;
  reason: "MISSING" | "DAMAGED";
  status: "OPEN" | "AWAITING_RETURN" | "RESOLVED";
  hospitalResponse: HospitalResponse | null;
  resolutionNote: string | null;
  raisedAt: string;
  resolvedAt: string | null;
}

export type DemandStatus = "REQUESTED" | "ACKNOWLEDGED" | "READY" | "REJECTED";

export interface DemandRequest {
  id: string;
  caseId: string;
  caseNumber: string;
  hospitalName: string;
  surgeryDate: string;
  itemType: CaseItemType;
  itemName: string;
  orderedQuantity: number;
  shortQuantity: number;
  status: DemandStatus;
  statusDescription: string;
  note: string | null;
  fulfilmentReference: string | null;
  raisedAt: string;
  settledAt: string | null;
}

export interface BillableUsage {
  id: string;
  materialId: string;
  description: string;
  quantity: number;
  unitPrice: number;
  lineTotal: number;
  kind: "IMPLANT_CONSUMED" | "MISSING_CHARGE" | "DAMAGE_CHARGE";
  currency: string | null;
  sourceCurrency: string | null;
  sourceUnitPrice: number | null;
  exchangeRate: number | null;
}

export interface CaseEvent {
  id: string;
  type: string;
  fromStatus: CaseStatus | null;
  toStatus: CaseStatus | null;
  actor: string;
  detail: string | null;
  occurredAt: string;
}

export interface CaseDetail {
  summary: CaseSummary;
  notes: string | null;
  goodsIssueDocument: string | null;
  billingDocument: string | null;
  allowedTransitions: CaseStatus[];
  trays: CaseKit[];
  buildLines: BuildLine[];
  inspectionLines: InspectionLine[];
  pendingReservations: PendingReservation[];
  demands: DemandRequest[];
  billableUsage: BillableUsage[];
  billableTotal: number;
  billableCurrency: string;
  timeline: CaseEvent[];
}

export interface KitBomLine {
  materialId: string;
  materialName: string;
  type: MaterialType;
  quantity: number;
  critical: boolean;
}

export interface MaterialRef {
  id: string;
  name: string;
  type: MaterialType;
  uom: string;
  lotManaged: boolean;
  serialManaged: boolean;
  manufacturer: string;
  gtin: string;
  listPrice: number;
}

export interface KitTemplate {
  id: string;
  name: string;
  specialty: string;
  description: string;
  turnaroundDays: number;
  bom: KitBomLine[];
}

export interface PartnerRef {
  id: string;
  name: string;
  type: "HOSPITAL" | "SURGEON" | "SALES_REP";
  city: string;
  country: string;
  parentId: string | null;
}

export interface KitInstance {
  id: string;
  serialNumber: string;
  kitTemplateId: string;
  kitTemplateName: string;
  status: string;
  currentLocation: string;
  turnaroundDays: number;
}

export interface IntegrationBinding {
  capability: string;
  description: string;
  activeConnector: string;
  activeConnectorLabel: string;
  availableConnectors: string[];
}

export interface StatusOption {
  value: CaseStatus;
  description: string;
}

export interface Money {
  currency: string;
  symbol: string;
  decimals: number;
  locale: string;
  showOriginal: boolean;
}

export interface AppConfig {
  demoControlsEnabled: boolean;
  money: Money;
  deliveryLeadDays: number;
  statuses: StatusOption[];
}

export interface Dashboard {
  totalCases: number;
  totalKits: number;
  openPendingReservations: number;
  openDemands: number;
  surgeriesNextSevenDays: number;
  casesByStatus: Record<string, number>;
  kitsByStatus: Record<string, number>;
  upcoming: CaseSummary[];
}
