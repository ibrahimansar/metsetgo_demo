package com.medsetgo.integration.hub.model;

import com.medsetgo.integration.Capability;

import java.util.List;
import java.util.Optional;

import static com.medsetgo.integration.hub.model.FieldDef.opt;
import static com.medsetgo.integration.hub.model.FieldDef.req;
import static com.medsetgo.integration.hub.model.FieldType.BOOLEAN;
import static com.medsetgo.integration.hub.model.FieldType.DECIMAL;
import static com.medsetgo.integration.hub.model.FieldType.ENUM;
import static com.medsetgo.integration.hub.model.FieldType.INTEGER;
import static com.medsetgo.integration.hub.model.FieldType.STRING;

/**
 * Everything MedsetGo needs from a customer's systems, as the data it expects.
 *
 * This is the list the integration page is built around: each inbound entity is
 * a set of records an admin maps from the customer's payload, each outbound one
 * is a command we send and a document number we read back.
 */
public enum CanonicalEntity {

    MATERIAL(Capability.MATERIAL_CATALOG, Direction.INBOUND,
            "Material master",
            "Every instrument and implant that can sit in a tray or be ordered loose.",
            List.of(
                    req("id", "Material number", STRING, "Unique material id; referenced by BOMs, stock and billing.",
                            "MATNR", "MATERIAL", "material_id", "materialId", "product_id", "productId", "Product", "sku", "item_code", "ItemCode", "code"),
                    req("name", "Description", STRING, "Short description shown on build sheets and bookings.",
                            "MAKTX", "MATL_DESC", "description", "ProductDescription", "product_name", "title", "name"),
                    req("type", "Material type", ENUM, "INSTRUMENT comes back after surgery; IMPLANT is consumed and billed.",
                            "MTART", "MATL_TYPE", "ProductType", "category", "item_type", "kind").withAllowed("INSTRUMENT", "IMPLANT"),
                    opt("uom", "Unit of measure", STRING, "EA", "Base unit, defaults to EA.",
                            "MEINS", "BASE_UOM", "BaseUnit", "unit", "uom"),
                    opt("lotManaged", "Batch managed", BOOLEAN, "false", "Requires a lot number at set build.",
                            "XCHPF", "BATCH_MGMT", "IsBatchManagementRequired", "batch_managed", "batch_tracked", "lot_controlled", "lot_tracked", "batch"),
                    opt("serialManaged", "Serial managed", BOOLEAN, "false", "Requires a serial number per piece.",
                            "SERNP", "SerialNumberProfile", "serial_managed", "serial_tracked", "serialised", "serialized"),
                    opt("manufacturer", "Manufacturer", STRING, null, "Legal manufacturer for UDI.",
                            "MFRNR", "MANUFACTURER", "Manufacturer", "brand", "vendor", "make"),
                    opt("gtin", "GTIN / EAN", STRING, null, "GS1 GTIN printed on the label.",
                            "EAN11", "EAN_UPC", "ProductStandardID", "gtin", "ean", "barcode", "upc"),
                    opt("listPrice", "List price", DECIMAL, "0", "Unit price used when a consumed implant is billed.",
                            "PRICE", "NETPR", "STPRS", "price", "unit_price", "list_price", "amount"),
                    opt("currency", "Price currency", STRING, null, "ISO 4217 code of the list price. Empty = the customer's base currency; "
                            + "anything else is converted with the customer's exchange rates.",
                            "WAERS", "CURRENCY", "TransactionCurrency", "currency", "currency_code", "curr")
            )),

    KIT_TEMPLATE(Capability.MATERIAL_CATALOG, Direction.INBOUND,
            "Kit templates",
            "The definition of each surgical set — what a tray is, not a physical tray.",
            List.of(
                    req("id", "Kit id", STRING, "Unique template id; physical trays reference it.",
                            "MATNR", "KIT_ID", "kit_id", "set_id", "template_id", "id", "code"),
                    req("name", "Kit name", STRING, "e.g. Spine Posterior Fixation Set.",
                            "MAKTX", "KIT_NAME", "name", "description", "title"),
                    opt("specialty", "Specialty", STRING, "GENERAL", "Surgical specialty, e.g. SPINE, KNEE.",
                            "SPART", "DIVISION", "specialty", "speciality", "category"),
                    opt("description", "Long description", STRING, null, "Free text shown to representatives.",
                            "LTEXT", "LONG_TEXT", "long_description", "notes"),
                    opt("turnaroundDays", "Turnaround days", INTEGER, "2", "Cleaning and re-sterilisation days blocked after each use.",
                            "ZZ_TAT", "TURNAROUND", "turnaround_days", "turnaroundDays", "tat")
            )),

    KIT_BOM_LINE(Capability.MATERIAL_CATALOG, Direction.INBOUND,
            "Kit bill of materials",
            "What goes in each tray. Often read once per kit — use fan-out over kit templates.",
            List.of(
                    req("kitTemplateId", "Kit id", STRING, "Kit this line belongs to. With fan-out, map $context.id.",
                            "$context.id", "KIT_ID", "kit_id", "MATNR_HEADER", "parent", "template_id"),
                    req("materialId", "Component material", STRING, "Material number of the component.",
                            "COMPONENT", "IDNRK", "material_id", "component", "item", "materialId", "sku", "product_id", "item_code", "part_number"),
                    req("quantity", "Quantity", INTEGER, "Pieces of this component in the tray.",
                            "COMP_QTY", "MENGE", "quantity", "qty", "count"),
                    opt("critical", "Critical", BOOLEAN, "true", "A missing critical line blocks dispatch.",
                            "ZZ_CRITICAL", "critical", "mandatory", "required"),
                    opt("materialName", "Component name", STRING, null, "Falls back to the material master.",
                            "OBJECT_DESC", "COMPONENT_DESC", "MAKTX", "description", "name"),
                    opt("type", "Component type", ENUM, null, "Falls back to the material master.",
                            "MTART", "item_type").withAllowed("INSTRUMENT", "IMPLANT")
            )),

    PARTNER(Capability.PARTNER, Direction.INBOUND,
            "Partners",
            "Hospitals you ship to, the surgeons who operate there, and your sales representatives.",
            List.of(
                    req("id", "Partner id", STRING, "Customer / business partner number.",
                            "KUNNR", "CUSTOMER", "BusinessPartner", "PARTNER", "partner_id", "customer_id", "id"),
                    req("name", "Name", STRING, "Display name.",
                            "NAME1", "NAME", "BusinessPartnerFullName", "name", "full_name", "display_name"),
                    req("type", "Partner type", ENUM, "HOSPITAL, SURGEON or SALES_REP.",
                            "KTOKD", "ACCOUNT_GROUP", "BusinessPartnerCategory", "type", "role", "partner_type").withAllowed("HOSPITAL", "SURGEON", "SALES_REP"),
                    opt("city", "City", STRING, null, "", "ORT01", "CITY", "CityName", "city", "town"),
                    opt("country", "Country", STRING, null, "ISO country code.", "LAND1", "COUNTRYISO", "COUNTRY", "Country", "country", "country_code"),
                    opt("parentId", "Parent partner", STRING, null, "For a surgeon, the hospital they operate at.",
                            "PARENT_CUSTOMER", "KUNNR_PARENT", "parent_id", "hospital_id", "parentId")
            )),

    STOCK(Capability.STOCK, Direction.INBOUND,
            "Stock",
            "On-hand quantities for consumable implants, per plant or warehouse.",
            List.of(
                    req("materialId", "Material number", STRING, "", "MATNR", "MATERIAL", "Product", "material_id", "sku", "item_code"),
                    req("plant", "Plant / warehouse", STRING, "", "WERKS", "PLANT", "Plant", "warehouse", "location", "site"),
                    req("quantityOnHand", "On hand", INTEGER, "Unrestricted quantity.", "LABST", "UNRESTRICTED", "MatlWrhsStkQtyInMatlBaseUnit", "on_hand", "quantity", "qty", "available"),
                    opt("quantityBlocked", "Blocked", INTEGER, "0", "Blocked or in quality inspection.", "SPEME", "BLOCKED", "blocked", "quantity_blocked", "reserved")
            )),

    GOODS_MOVEMENT(Capability.GOODS_MOVEMENT, Direction.OUTBOUND,
            "Goods movements",
            "We post a goods issue when trays leave and a goods receipt when the warehouse makes stock ready.",
            List.of(
                    req("documentNumber", "Document number", STRING, "Material document number returned by the system.",
                            "MATERIALDOCUMENT", "MBLNR", "document_number", "documentNumber", "id"),
                    opt("message", "Message", STRING, null, "Shown on the case timeline.", "MESSAGE", "message", "status_text")
            )),

    BILLING(Capability.BILLING, Direction.OUTBOUND,
            "Billing documents",
            "We request an invoice for consumed implants and read back the billing document.",
            List.of(
                    req("documentNumber", "Billing document", STRING, "Billing / invoice document number.",
                            "BILL_DOC", "VBELN", "BillingDocument", "invoice_number", "documentNumber", "id"),
                    opt("totalAmount", "Total amount", DECIMAL, null, "Net value as invoiced.", "NET_VALUE", "NETWR", "TotalNetAmount", "total", "amount"),
                    opt("currency", "Currency", STRING, null, "", "CURRENCY", "WAERK", "TransactionCurrency", "currency"),
                    opt("message", "Message", STRING, null, "", "MESSAGE", "message")
            ));

    private final Capability capability;
    private final Direction direction;
    private final String label;
    private final String description;
    private final List<FieldDef> fields;

    CanonicalEntity(Capability capability, Direction direction, String label, String description, List<FieldDef> fields) {
        this.capability = capability;
        this.direction = direction;
        this.label = label;
        this.description = description;
        this.fields = fields;
    }

    public Capability getCapability() { return capability; }
    public Direction getDirection() { return direction; }
    public String getLabel() { return label; }
    public String getDescription() { return description; }
    public List<FieldDef> getFields() { return fields; }

    public Optional<FieldDef> field(String name) {
        return fields.stream().filter(f -> f.name().equals(name)).findFirst();
    }

    /** The fields that together identify one mirrored record. */
    public List<String> keyFields() {
        return switch (this) {
            case KIT_BOM_LINE -> List.of("kitTemplateId", "materialId");
            case STOCK -> List.of("materialId", "plant");
            case MATERIAL, KIT_TEMPLATE, PARTNER -> List.of("id");
            case GOODS_MOVEMENT, BILLING -> List.of("documentNumber");
        };
    }

    /** Inbound entities in the order they must sync: a BOM fans out over kits, so kits go first. */
    public static List<CanonicalEntity> inboundInSyncOrder() {
        return List.of(MATERIAL, KIT_TEMPLATE, KIT_BOM_LINE, PARTNER, STOCK);
    }

    /** Fields of the request we send for an outbound entity — what a body template can reference. */
    public List<String> requestFields() {
        return switch (this) {
            case GOODS_MOVEMENT -> List.of("caseNumber", "movementType", "partnerId",
                    "lines[].materialId", "lines[].quantity", "lines[].serialOrLot");
            case BILLING -> List.of("caseNumber", "hospitalId", "currency",
                    "lines[].materialId", "lines[].description", "lines[].quantity", "lines[].unitPrice");
            default -> List.of();
        };
    }
}
