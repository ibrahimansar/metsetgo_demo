package com.medsetgo.integration.hub.service;

import com.medsetgo.integration.hub.model.AuthType;
import com.medsetgo.integration.hub.model.CanonicalEntity;
import com.medsetgo.integration.hub.model.IntegrationConnection;
import com.medsetgo.integration.hub.model.IntegrationEndpoint;
import com.medsetgo.integration.hub.model.PaginationType;
import com.medsetgo.integration.hub.model.SystemType;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

import static com.medsetgo.integration.hub.model.FieldMapping.of;
import static com.medsetgo.integration.hub.model.TransformType.NOT_EMPTY;
import static com.medsetgo.integration.hub.model.TransformType.STRIP_LEADING_ZEROS;
import static com.medsetgo.integration.hub.model.TransformType.TEMPLATE;
import static com.medsetgo.integration.hub.model.TransformType.TO_BOOLEAN;
import static com.medsetgo.integration.hub.model.TransformType.TO_INTEGER;
import static com.medsetgo.integration.hub.model.TransformType.TO_NUMBER;
import static com.medsetgo.integration.hub.model.TransformType.VALUE_MAP;

/**
 * Starting points so an admin does not configure SAP from a blank page. A
 * preset creates a connection and its endpoints with the usual paths, record
 * locations, paging, error detection and mappings; everything stays editable.
 */
@Component
public class PresetCatalog {

    public record Preset(
            String id,
            String name,
            SystemType systemType,
            String description,
            AuthType defaultAuthType,
            String baseUrlHint,
            List<String> endpoints,
            BiFunction<String, String, List<IntegrationEndpoint>> builder,
            java.util.function.Consumer<IntegrationConnection> connectionDefaults
    ) {
    }

    public record PresetInfo(String id, String name, String systemType, String description, String defaultAuthType,
                             String baseUrlHint, List<String> endpoints) {
    }

    private final List<Preset> presets = List.of(
            new Preset("sap-bapi", "SAP ECC / S/4HANA — BAPI via REST gateway", SystemType.SAP_BAPI,
                    "Standard BAPIs (BAPI_MATERIAL_GETLIST, CSAP_MAT_BOM_READ, BAPI_CUSTOMER_GETLIST, BAPI_GOODSMVT_CREATE, "
                            + "BAPI_BILLINGDOC_CREATEMULTIPLE) and two Z function modules for kits and stock, exposed as JSON by "
                            + "SAP Gateway or Integration Suite. Material and customer numbers are zero-padded; RETURN tables carry errors.",
                    AuthType.OAUTH2_CLIENT_CREDENTIALS, "https://<gateway-host>/sap/bc/rest/zmedsetgo",
                    List.of("Materials", "Kit templates", "Kit BOM (per kit)", "Customers & partners", "Stock overview",
                            "Post goods movement", "Create billing document"),
                    PresetCatalog::sapBapi,
                    c -> {
                        c.setCsrfFetch(true);
                        c.setCsrfFetchPath("/bapi");
                        c.setDefaultHeadersJson("{\"sap-client\":\"100\"}");
                    }),
            new Preset("sap-odata", "SAP S/4HANA — OData v2 APIs", SystemType.SAP_ODATA,
                    "Released S/4HANA OData services (API_PRODUCT_SRV, API_BUSINESS_PARTNER, API_MATERIAL_STOCK_SRV). "
                            + "Records sit under d.results and page with $skip/$top.",
                    AuthType.BASIC, "https://<s4-host>",
                    List.of("Products", "Business partners", "Material stock"),
                    PresetCatalog::sapOData,
                    c -> {
                        c.setCsrfFetch(true);
                        c.setCsrfFetchPath("/sap/opu/odata/sap/API_PRODUCT_SRV/");
                        c.setDefaultQueryJson("{\"$format\":\"json\"}");
                    }),
            new Preset("generic-rest", "Generic REST / JSON", SystemType.REST,
                    "Endpoint skeletons for a typical REST API: data[] envelopes and next-page links. Paths are guesses — "
                            + "fetch the schema of each and let auto-map propose the fields.",
                    AuthType.API_KEY, "https://api.<vendor>.com/v1",
                    List.of("Products", "Kits", "Kit components (per kit)", "Accounts", "Inventory", "Stock movements", "Invoices"),
                    PresetCatalog::genericRest,
                    c -> { }),
            new Preset("blank", "Blank connection", SystemType.OTHER,
                    "Just the connection. Add endpoints one by one.",
                    AuthType.NONE, "https://", List.of(), (t, c) -> List.of(), c -> { })
    );

    public List<PresetInfo> list() {
        return presets.stream().map(p -> new PresetInfo(p.id(), p.name(), p.systemType().name(), p.description(),
                p.defaultAuthType().name(), p.baseUrlHint(), p.endpoints())).toList();
    }

    public Preset get(String id) {
        return presets.stream().filter(p -> p.id().equals(id)).findFirst()
                .orElseThrow(() -> new com.medsetgo.api.error.ApiErrors.BadRequest("Unknown preset " + id));
    }

    // ----------------------------------------------------------------- SAP BAPI

    private static final String SAP_ERRORS = "RETURN";

    private static IntegrationEndpoint sapEndpoint(String tenant, String connection, String name, CanonicalEntity entity,
                                                   String path, String recordsPath) {
        IntegrationEndpoint e = new IntegrationEndpoint(tenant, connection, name, entity);
        e.setPath(path);
        e.setRecordsPath(recordsPath);
        e.setResponseErrorPath(SAP_ERRORS);
        e.setResponseErrorField("TYPE");
        e.setResponseErrorValues("E,A");
        e.setResponseErrorMessageField("MESSAGE");
        return e;
    }

    static List<IntegrationEndpoint> sapBapi(String tenant, String connection) {
        List<IntegrationEndpoint> out = new ArrayList<>();

        IntegrationEndpoint materials = sapEndpoint(tenant, connection, "Materials (BAPI_MATERIAL_GETLIST)", CanonicalEntity.MATERIAL,
                "/bapi/BAPI_MATERIAL_GETLIST", "MATNRLIST");
        materials.setPaginationType(PaginationType.OFFSET);
        materials.setPageParam("SKIP");
        materials.setPageSizeParam("MAXROWS");
        materials.setPageSize(50);
        materials.setScheduleMinutes(60);
        materials.setMappings(List.of(
                of("id", "MATERIAL", STRIP_LEADING_ZEROS),
                of("name", "MATL_DESC"),
                of("type", "MATL_TYPE", VALUE_MAP, "ZIMP=IMPLANT;ZINS=INSTRUMENT;*=INSTRUMENT"),
                of("uom", "BASE_UOM", VALUE_MAP, "ST=EA;PC=EA"),
                of("lotManaged", "BATCH_MGMT", TO_BOOLEAN),
                of("serialManaged", "SERNP", NOT_EMPTY),
                of("manufacturer", "MANUFACTURER"),
                of("gtin", "EAN_UPC"),
                of("listPrice", "PRICE", TO_NUMBER),
                of("currency", "CURRENCY")));
        out.add(materials);

        IntegrationEndpoint kits = sapEndpoint(tenant, connection, "Kit templates (Z_MEDSET_KIT_GETLIST)", CanonicalEntity.KIT_TEMPLATE,
                "/bapi/Z_MEDSET_KIT_GETLIST", "ET_KITS");
        kits.setScheduleMinutes(240);
        kits.setMappings(List.of(
                of("id", "MATNR", STRIP_LEADING_ZEROS),
                of("name", "MAKTX"),
                of("specialty", "SPART", VALUE_MAP, "SP=SPINE;KN=KNEE;TR=TRAUMA;HP=HIP"),
                of("description", "LTEXT"),
                of("turnaroundDays", "ZZ_TAT", TO_INTEGER)));
        out.add(kits);

        IntegrationEndpoint bom = sapEndpoint(tenant, connection, "Kit BOM (CSAP_MAT_BOM_READ)", CanonicalEntity.KIT_BOM_LINE,
                "/bapi/CSAP_MAT_BOM_READ", "T_STPO");
        bom.setQueryParamsJson("{\"MATERIAL\":\"{{id|pad:18}}\",\"PLANT\":\"1000\",\"BOM_USAGE\":\"1\"}");
        bom.setFanOutEntity(CanonicalEntity.KIT_TEMPLATE);
        bom.setScheduleMinutes(240);
        bom.setMappings(List.of(
                of("kitTemplateId", "$context.id"),
                of("materialId", "COMPONENT", STRIP_LEADING_ZEROS),
                of("quantity", "COMP_QTY", TO_INTEGER),
                of("critical", "ZZ_CRITICAL", TO_BOOLEAN),
                of("materialName", "OBJECT_DESC")));
        out.add(bom);

        IntegrationEndpoint partners = sapEndpoint(tenant, connection, "Customers & partners (BAPI_CUSTOMER_GETLIST)", CanonicalEntity.PARTNER,
                "/bapi/BAPI_CUSTOMER_GETLIST", "ADDRESSDATA");
        partners.setScheduleMinutes(60);
        partners.setMappings(List.of(
                of("id", "CUSTOMER", STRIP_LEADING_ZEROS),
                of("name", "NAME"),
                of("type", "KTOKD", VALUE_MAP, "ZHOS=HOSPITAL;ZSUR=SURGEON;ZREP=SALES_REP"),
                of("city", "CITY"),
                of("country", "COUNTRYISO"),
                of("parentId", "PARENT_CUSTOMER", STRIP_LEADING_ZEROS)));
        out.add(partners);

        IntegrationEndpoint stock = sapEndpoint(tenant, connection, "Stock (Z_MEDSET_STOCK_OVERVIEW)", CanonicalEntity.STOCK,
                "/bapi/Z_MEDSET_STOCK_OVERVIEW", "ET_STOCK");
        stock.setScheduleMinutes(15);
        stock.setMappings(List.of(
                of("materialId", "MATNR", STRIP_LEADING_ZEROS),
                of("plant", "WERKS"),
                of("quantityOnHand", "LABST", TO_INTEGER),
                of("quantityBlocked", "SPEME", TO_INTEGER)));
        out.add(stock);

        IntegrationEndpoint gm = sapEndpoint(tenant, connection, "Post goods movement (BAPI_GOODSMVT_CREATE)", CanonicalEntity.GOODS_MOVEMENT,
                "/bapi/BAPI_GOODSMVT_CREATE", "");
        gm.setRequestBodyTemplate("""
                {
                  "GOODSMVT_HEADER": {
                    "PSTNG_DATE": "{{$now.sap}}",
                    "DOC_DATE": "{{$now.sap}}",
                    "REF_DOC_NO": "{{caseNumber}}",
                    "HEADER_TXT": "MedsetGo {{caseNumber}}"
                  },
                  "GOODSMVT_CODE": { "GM_CODE": "{{movementType|map:GOODS_ISSUE=03,GOODS_RECEIPT=01}}" },
                  "GOODSMVT_ITEM": {
                    "$each": "lines",
                    "$template": {
                      "MATERIAL": "{{materialId|pad:18}}",
                      "PLANT": "1000",
                      "STGE_LOC": "0001",
                      "MOVE_TYPE": "{{$root.movementType|map:GOODS_ISSUE=601,GOODS_RECEIPT=501}}",
                      "ENTRY_QNT": "{{quantity}}",
                      "BATCH": "{{serialOrLot|default:}}",
                      "CUSTOMER": "{{$root.partnerId|pad:10|default:}}"
                    }
                  }
                }""");
        gm.setMappings(List.of(
                of("documentNumber", "MATERIALDOCUMENT"),
                of("message", null, TEMPLATE, "Material document {{MATERIALDOCUMENT}}/{{MATDOCUMENTYEAR}}")));
        out.add(gm);

        IntegrationEndpoint billing = sapEndpoint(tenant, connection, "Create billing document (BAPI_BILLINGDOC_CREATEMULTIPLE)", CanonicalEntity.BILLING,
                "/bapi/BAPI_BILLINGDOC_CREATEMULTIPLE", "");
        billing.setRequestBodyTemplate("""
                {
                  "BILLINGDATAIN": {
                    "$each": "lines",
                    "$template": {
                      "REF_DOC": "{{$root.caseNumber}}",
                      "SOLD_TO": "{{$root.hospitalId|pad:10}}",
                      "MATERIAL": "{{materialId|pad:18}}",
                      "SHORT_TEXT": "{{description}}",
                      "REQ_QTY": "{{quantity}}",
                      "COND_VALUE": "{{unitPrice|fixed:2}}",
                      "CURRENCY": "{{$root.currency}}",
                      "SALES_ORG": "1000",
                      "DISTR_CHAN": "10",
                      "DIVISION": "00"
                    }
                  },
                  "TESTRUN": ""
                }""");
        billing.setMappings(List.of(
                of("documentNumber", "SUCCESS[0].BILL_DOC", STRIP_LEADING_ZEROS),
                of("totalAmount", "SUCCESS[0].NET_VALUE", TO_NUMBER),
                of("currency", "SUCCESS[0].CURRENCY")));
        out.add(billing);
        return out;
    }

    // ---------------------------------------------------------------- SAP OData

    static List<IntegrationEndpoint> sapOData(String tenant, String connection) {
        List<IntegrationEndpoint> out = new ArrayList<>();
        IntegrationEndpoint products = new IntegrationEndpoint(tenant, connection, "Products (API_PRODUCT_SRV/A_Product)", CanonicalEntity.MATERIAL);
        products.setPath("/sap/opu/odata/sap/API_PRODUCT_SRV/A_Product");
        products.setQueryParamsJson("{\"$expand\":\"to_Description\",\"$filter\":\"ProductType eq 'ZIMP' or ProductType eq 'ZINS'\"}");
        products.setRecordsPath("d.results");
        products.setPaginationType(PaginationType.OFFSET);
        products.setPageParam("$skip");
        products.setPageSizeParam("$top");
        products.setPageSize(100);
        products.setResponseErrorPath("error");
        products.setResponseErrorField("code");
        products.setMappings(List.of(
                of("id", "Product"),
                of("name", "to_Description.results[0].ProductDescription"),
                of("type", "ProductType", VALUE_MAP, "ZIMP=IMPLANT;ZINS=INSTRUMENT;*=INSTRUMENT"),
                of("uom", "BaseUnit", VALUE_MAP, "ST=EA;PC=EA"),
                of("lotManaged", "IsBatchManagementRequired", TO_BOOLEAN),
                of("gtin", "ProductStandardID"),
                of("manufacturer", "ManufacturerNumber")));
        out.add(products);

        IntegrationEndpoint partners = new IntegrationEndpoint(tenant, connection, "Business partners (API_BUSINESS_PARTNER)", CanonicalEntity.PARTNER);
        partners.setPath("/sap/opu/odata/sap/API_BUSINESS_PARTNER/A_BusinessPartner");
        partners.setQueryParamsJson("{\"$expand\":\"to_BusinessPartnerAddress\"}");
        partners.setRecordsPath("d.results");
        partners.setPaginationType(PaginationType.NEXT_LINK);
        partners.setNextLinkPath("d.__next");
        partners.setMappings(List.of(
                of("id", "BusinessPartner", STRIP_LEADING_ZEROS),
                of("name", "BusinessPartnerFullName"),
                of("type", "BusinessPartnerGrouping", VALUE_MAP, "ZHOS=HOSPITAL;ZSUR=SURGEON;ZREP=SALES_REP"),
                of("city", "to_BusinessPartnerAddress.results[0].CityName"),
                of("country", "to_BusinessPartnerAddress.results[0].Country")));
        out.add(partners);

        IntegrationEndpoint stock = new IntegrationEndpoint(tenant, connection, "Material stock (API_MATERIAL_STOCK_SRV)", CanonicalEntity.STOCK);
        stock.setPath("/sap/opu/odata/sap/API_MATERIAL_STOCK_SRV/A_MatlStkInAcctMod");
        stock.setQueryParamsJson("{\"$filter\":\"InventoryStockType eq '01'\"}");
        stock.setRecordsPath("d.results");
        stock.setPaginationType(PaginationType.OFFSET);
        stock.setPageParam("$skip");
        stock.setPageSizeParam("$top");
        stock.setPageSize(500);
        stock.setMappings(List.of(
                of("materialId", "Material"),
                of("plant", "Plant"),
                of("quantityOnHand", "MatlWrhsStkQtyInMatlBaseUnit", TO_INTEGER)));
        out.add(stock);
        return out;
    }

    // ------------------------------------------------------------- generic REST

    static List<IntegrationEndpoint> genericRest(String tenant, String connection) {
        List<IntegrationEndpoint> out = new ArrayList<>();
        out.add(rest(tenant, connection, "Products", CanonicalEntity.MATERIAL, "/products"));
        out.add(rest(tenant, connection, "Kits", CanonicalEntity.KIT_TEMPLATE, "/kits"));
        IntegrationEndpoint components = rest(tenant, connection, "Kit components (per kit)", CanonicalEntity.KIT_BOM_LINE, "/kits/{{id}}");
        components.setRecordsPath("data.components");
        components.setPaginationType(PaginationType.NONE);
        components.setFanOutEntity(CanonicalEntity.KIT_TEMPLATE);
        components.setMappings(List.of(of("kitTemplateId", "$context.id")));
        out.add(components);
        out.add(rest(tenant, connection, "Accounts", CanonicalEntity.PARTNER, "/accounts"));
        out.add(rest(tenant, connection, "Inventory", CanonicalEntity.STOCK, "/inventory"));

        IntegrationEndpoint movements = new IntegrationEndpoint(tenant, connection, "Stock movements", CanonicalEntity.GOODS_MOVEMENT);
        movements.setPath("/stock-movements");
        movements.setRequestBodyTemplate("""
                {
                  "reference": "{{caseNumber}}",
                  "type": "{{movementType|map:GOODS_ISSUE=issue,GOODS_RECEIPT=receipt}}",
                  "account_id": "{{partnerId}}",
                  "lines": { "$each": "lines", "$template": { "sku": "{{materialId}}", "qty": "{{quantity|int}}", "lot": "{{serialOrLot}}" } }
                }""");
        out.add(movements);

        IntegrationEndpoint invoices = new IntegrationEndpoint(tenant, connection, "Invoices", CanonicalEntity.BILLING);
        invoices.setPath("/invoices");
        invoices.setRequestBodyTemplate("""
                {
                  "reference": "{{caseNumber}}",
                  "account_id": "{{hospitalId}}",
                  "lines": { "$each": "lines", "$template": { "sku": "{{materialId}}", "description": "{{description}}", "qty": "{{quantity|int}}", "unit_price": "{{unitPrice|number}}" } }
                }""");
        out.add(invoices);
        return out;
    }

    private static IntegrationEndpoint rest(String tenant, String connection, String name, CanonicalEntity entity, String path) {
        IntegrationEndpoint e = new IntegrationEndpoint(tenant, connection, name, entity);
        e.setPath(path);
        e.setRecordsPath("data");
        e.setPaginationType(PaginationType.NEXT_LINK);
        e.setNextLinkPath("links.next");
        return e;
    }
}
