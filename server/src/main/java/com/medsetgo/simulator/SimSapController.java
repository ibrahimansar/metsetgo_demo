package com.medsetgo.simulator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Year;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.Supplier;

/**
 * "Acme Orthopaedics' SAP": standard BAPIs and two Z function modules exposed
 * as JSON over a REST gateway, plus three released S/4HANA OData services. It
 * behaves like the real thing where it matters to an integration: OAuth or
 * basic auth, zero-padded MATNR/KUNNR, quantities as "2.000", RETURN tables
 * carrying errors inside HTTP 200, and an x-csrf-token handshake for writes.
 */
@RestController
@RequestMapping("/sim/sap")
@ConditionalOnProperty(name = "medsetgo.simulator.enabled", havingValue = "true", matchIfMissing = true)
public class SimSapController {

    private static final String SESSION_COOKIE = "SAP_SESSIONID_SIM";

    private final SimState state;

    public SimSapController(SimState state) {
        this.state = state;
    }

    // ------------------------------------------------------------------ BAPI GETs

    @GetMapping("/bapi")
    public ResponseEntity<JsonNode> service(HttpServletRequest req, HttpServletResponse res) {
        return guarded(req, res, () -> {
            ObjectNode o = obj();
            o.put("service", "ZMEDSETGO — BAPI REST gateway (simulated)");
            o.put("sapClient", req.getHeader("sap-client") == null ? "000" : req.getHeader("sap-client"));
            return o;
        });
    }

    @GetMapping("/bapi/BAPI_MATERIAL_GETLIST")
    public ResponseEntity<JsonNode> materials(HttpServletRequest req, HttpServletResponse res,
                                              @RequestParam(name = "SKIP", defaultValue = "0") int skip,
                                              @RequestParam(name = "MAXROWS", defaultValue = "1000") int maxRows) {
        return guarded(req, res, () -> {
            ArrayNode all = state.array(state.sap, "materials");
            ObjectNode o = obj();
            ArrayNode list = o.putArray("MATNRLIST");
            for (int i = skip; i < Math.min(all.size(), skip + maxRows); i++) list.add(all.get(i));
            o.set("RETURN", ret("S", "%d materials selected".formatted(list.size())));
            return o;
        });
    }

    @GetMapping("/bapi/Z_MEDSET_KIT_GETLIST")
    public ResponseEntity<JsonNode> kits(HttpServletRequest req, HttpServletResponse res) {
        return guarded(req, res, () -> {
            ObjectNode o = obj();
            o.set("ET_KITS", state.array(state.sap, "kits").deepCopy());
            o.putArray("RETURN");
            return o;
        });
    }

    @GetMapping("/bapi/CSAP_MAT_BOM_READ")
    public ResponseEntity<JsonNode> bom(HttpServletRequest req, HttpServletResponse res,
                                        @RequestParam(name = "MATERIAL") String material,
                                        @RequestParam(name = "PLANT", defaultValue = "1000") String plant) {
        return guarded(req, res, () -> {
            ObjectNode o = obj();
            JsonNode lines = state.sap.get("boms").get(material);
            if (lines == null) {
                o.putArray("T_STPO");
                o.set("RETURN", ret("E", "Material %s has no BOM in plant %s".formatted(material, plant)));
            } else {
                o.set("T_STPO", lines.deepCopy());
                o.set("RETURN", ret("S", "BOM read"));
            }
            return o;
        });
    }

    @GetMapping("/bapi/BAPI_CUSTOMER_GETLIST")
    public ResponseEntity<JsonNode> customers(HttpServletRequest req, HttpServletResponse res) {
        return guarded(req, res, () -> {
            ObjectNode o = obj();
            o.set("ADDRESSDATA", state.array(state.sap, "customers").deepCopy());
            o.set("RETURN", ret("S", "Customers selected"));
            return o;
        });
    }

    @GetMapping("/bapi/Z_MEDSET_STOCK_OVERVIEW")
    public ResponseEntity<JsonNode> stock(HttpServletRequest req, HttpServletResponse res) {
        return guarded(req, res, () -> {
            ObjectNode o = obj();
            o.set("ET_STOCK", state.array(state.sap, "stock").deepCopy());
            o.putArray("RETURN");
            return o;
        });
    }

    // ----------------------------------------------------------------- BAPI POSTs

    @PostMapping("/bapi/BAPI_GOODSMVT_CREATE")
    public ResponseEntity<JsonNode> goodsMovement(HttpServletRequest req, HttpServletResponse res, @RequestBody JsonNode body) {
        return guardedWrite(req, res, () -> {
            ObjectNode o = obj();
            List<String> errors = new ArrayList<>();
            if (body.path("GOODSMVT_CODE").path("GM_CODE").asText("").isBlank()) errors.add("GM_CODE is required");
            JsonNode items = body.path("GOODSMVT_ITEM");
            if (!items.isArray() || items.isEmpty()) errors.add("No items in GOODSMVT_ITEM");
            for (JsonNode item : items) {
                String matnr = item.path("MATERIAL").asText();
                if (findMaterial(matnr) == null) errors.add("Material %s does not exist".formatted(stripZeros(matnr)));
                if (matnr.length() != 18) errors.add("MATERIAL %s must be 18 characters".formatted(matnr));
                if (decimal(item.path("ENTRY_QNT")).signum() <= 0) errors.add("Quantity must be positive for " + stripZeros(matnr));
            }
            if (!errors.isEmpty()) {
                o.put("MATERIALDOCUMENT", "");
                ArrayNode r = o.putArray("RETURN");
                errors.forEach(e -> r.add(retLine("E", e)));
                state.log("SAP", "BAPI_GOODSMVT_CREATE", body, "REJECTED");
                return o;
            }
            for (JsonNode item : items) {
                if ("501".equals(item.path("MOVE_TYPE").asText())) {
                    receive(item.path("MATERIAL").asText(), item.path("PLANT").asText("1000"), decimal(item.path("ENTRY_QNT")).intValue());
                }
            }
            String doc = String.valueOf(state.materialDocs.getAndIncrement());
            o.put("MATERIALDOCUMENT", doc);
            o.put("MATDOCUMENTYEAR", String.valueOf(Year.now().getValue()));
            o.set("RETURN", state.mapper().createArrayNode());
            state.log("SAP", "BAPI_GOODSMVT_CREATE", body, "POSTED " + doc);
            return o;
        });
    }

    @PostMapping("/bapi/BAPI_BILLINGDOC_CREATEMULTIPLE")
    public ResponseEntity<JsonNode> billing(HttpServletRequest req, HttpServletResponse res, @RequestBody JsonNode body) {
        return guardedWrite(req, res, () -> {
            ObjectNode o = obj();
            List<String> errors = new ArrayList<>();
            JsonNode lines = body.path("BILLINGDATAIN");
            if (!lines.isArray() || lines.isEmpty()) errors.add("BILLINGDATAIN is empty");
            BigDecimal total = BigDecimal.ZERO;
            for (JsonNode line : lines) {
                String soldTo = line.path("SOLD_TO").asText();
                JsonNode customer = findCustomer(soldTo);
                if (customer == null || !"ZHOS".equals(customer.path("KTOKD").asText())) {
                    errors.add("Sold-to party %s is not a hospital account".formatted(stripZeros(soldTo)));
                }
                if (findMaterial(line.path("MATERIAL").asText()) == null) {
                    errors.add("Material %s does not exist".formatted(stripZeros(line.path("MATERIAL").asText())));
                }
                total = total.add(decimal(line.path("REQ_QTY")).multiply(decimal(line.path("COND_VALUE"))));
            }
            o.putArray("SUCCESS");
            if (!errors.isEmpty()) {
                ArrayNode r = o.putArray("RETURN");
                errors.forEach(e -> r.add(retLine("E", e)));
                state.log("SAP", "BAPI_BILLINGDOC_CREATEMULTIPLE", body, "REJECTED");
                return o;
            }
            String doc = "00" + state.billingDocs.getAndIncrement();
            ObjectNode success = ((ArrayNode) o.get("SUCCESS")).addObject();
            success.put("BILL_DOC", doc);
            success.put("NET_VALUE", total.setScale(2, RoundingMode.HALF_UP).toPlainString());
            success.put("CURRENCY", "EUR");
            o.set("RETURN", ret("S", "Billing document %s saved".formatted(doc)));
            state.log("SAP", "BAPI_BILLINGDOC_CREATEMULTIPLE", body, "POSTED " + doc);
            return o;
        });
    }

    // ---------------------------------------------------------------------- OData

    @GetMapping("/sap/opu/odata/sap/API_PRODUCT_SRV/")
    public ResponseEntity<JsonNode> productService(HttpServletRequest req, HttpServletResponse res) {
        return guarded(req, res, () -> {
            ObjectNode o = obj();
            o.putObject("d").putArray("EntitySets").add("A_Product").add("A_ProductDescription");
            return o;
        });
    }

    @GetMapping("/sap/opu/odata/sap/API_PRODUCT_SRV/A_Product")
    public ResponseEntity<JsonNode> products(HttpServletRequest req, HttpServletResponse res,
                                             @RequestParam(name = "$skip", defaultValue = "0") int skip,
                                             @RequestParam(name = "$top", defaultValue = "1000") int top) {
        return guarded(req, res, () -> {
            ArrayNode all = state.array(state.sap, "materials");
            ObjectNode o = obj();
            ArrayNode results = o.putObject("d").putArray("results");
            for (int i = skip; i < Math.min(all.size(), skip + top); i++) {
                JsonNode m = all.get(i);
                ObjectNode p = results.addObject();
                p.putObject("__metadata").put("type", "API_PRODUCT_SRV.A_ProductType");
                p.put("Product", stripZeros(m.path("MATERIAL").asText()));
                p.put("ProductType", m.path("MATL_TYPE").asText());
                p.put("BaseUnit", m.path("BASE_UOM").asText());
                p.put("IsBatchManagementRequired", "X".equals(m.path("BATCH_MGMT").asText()));
                p.put("ProductStandardID", m.path("EAN_UPC").asText());
                p.put("ManufacturerNumber", m.path("MANUFACTURER").asText());
                p.putObject("to_Description").putArray("results").addObject()
                        .put("Language", "EN").put("ProductDescription", m.path("MATL_DESC").asText());
            }
            return o;
        });
    }

    @GetMapping("/sap/opu/odata/sap/API_BUSINESS_PARTNER/A_BusinessPartner")
    public ResponseEntity<JsonNode> businessPartners(HttpServletRequest req, HttpServletResponse res,
                                                     @RequestParam(name = "$skiptoken", defaultValue = "0") int skipToken) {
        return guarded(req, res, () -> {
            ArrayNode all = state.array(state.sap, "customers");
            int pageSize = 4;
            ObjectNode o = obj();
            ObjectNode d = o.putObject("d");
            ArrayNode results = d.putArray("results");
            for (int i = skipToken; i < Math.min(all.size(), skipToken + pageSize); i++) {
                JsonNode c = all.get(i);
                ObjectNode bp = results.addObject();
                bp.put("BusinessPartner", c.path("CUSTOMER").asText());
                bp.put("BusinessPartnerFullName", c.path("NAME").asText());
                bp.put("BusinessPartnerGrouping", c.path("KTOKD").asText());
                bp.putObject("to_BusinessPartnerAddress").putArray("results").addObject()
                        .put("CityName", c.path("CITY").asText()).put("Country", c.path("COUNTRYISO").asText());
            }
            if (skipToken + pageSize < all.size()) {
                d.put("__next", req.getRequestURL() + "?$skiptoken=" + (skipToken + pageSize) + "&$format=json");
            }
            return o;
        });
    }

    @GetMapping("/sap/opu/odata/sap/API_MATERIAL_STOCK_SRV/A_MatlStkInAcctMod")
    public ResponseEntity<JsonNode> odataStock(HttpServletRequest req, HttpServletResponse res,
                                               @RequestParam(name = "$skip", defaultValue = "0") int skip,
                                               @RequestParam(name = "$top", defaultValue = "1000") int top) {
        return guarded(req, res, () -> {
            ArrayNode all = state.array(state.sap, "stock");
            ObjectNode o = obj();
            ArrayNode results = o.putObject("d").putArray("results");
            for (int i = skip; i < Math.min(all.size(), skip + top); i++) {
                JsonNode s = all.get(i);
                results.addObject()
                        .put("Material", stripZeros(s.path("MATNR").asText()))
                        .put("Plant", s.path("WERKS").asText())
                        .put("InventoryStockType", "01")
                        .put("MatlWrhsStkQtyInMatlBaseUnit", s.path("LABST").asText());
            }
            return o;
        });
    }

    // ------------------------------------------------------------------- plumbing

    private ResponseEntity<JsonNode> guarded(HttpServletRequest req, HttpServletResponse res, Supplier<JsonNode> body) {
        ResponseEntity<JsonNode> denied = authenticate(req);
        if (denied != null) return denied;
        if ("fetch".equalsIgnoreCase(req.getHeader("x-csrf-token"))) {
            String session = SimState.random();
            String token = SimState.random();
            state.csrfBySession.put(session, token);
            Cookie cookie = new Cookie(SESSION_COOKIE, session);
            cookie.setPath("/");
            res.addCookie(cookie);
            res.setHeader("x-csrf-token", token);
        }
        return ResponseEntity.ok(body.get());
    }

    private ResponseEntity<JsonNode> guardedWrite(HttpServletRequest req, HttpServletResponse res, Supplier<JsonNode> body) {
        ResponseEntity<JsonNode> denied = authenticate(req);
        if (denied != null) return denied;
        String session = null;
        if (req.getCookies() != null) {
            for (Cookie c : req.getCookies()) if (SESSION_COOKIE.equals(c.getName())) session = c.getValue();
        }
        String expected = session == null ? null : state.csrfBySession.get(session);
        if (expected == null || !expected.equals(req.getHeader("x-csrf-token"))) {
            ObjectNode err = obj();
            err.putObject("error").put("code", "CSRF").put("message", "CSRF token validation failed");
            return ResponseEntity.status(HttpStatus.FORBIDDEN).header("x-csrf-token", "Required").body(err);
        }
        return ResponseEntity.ok(body.get());
    }

    private ResponseEntity<JsonNode> authenticate(HttpServletRequest req) {
        String auth = req.getHeader("Authorization");
        boolean ok = false;
        if (auth != null && auth.startsWith("Bearer ")) {
            ok = state.validAccessToken(auth.substring(7).trim());
        } else if (auth != null && auth.startsWith("Basic ")) {
            String decoded = new String(Base64.getDecoder().decode(auth.substring(6)), StandardCharsets.UTF_8);
            ok = decoded.equals(SimState.SAP_USER + ":" + SimState.SAP_PASSWORD);
        }
        if (ok) return null;
        ObjectNode err = obj();
        err.putObject("error").put("code", "401").put("message", "Logon failed: missing or invalid credentials");
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).header("WWW-Authenticate", "Bearer").body(err);
    }

    private JsonNode findMaterial(String matnr) {
        for (JsonNode m : state.array(state.sap, "materials")) if (m.path("MATERIAL").asText().equals(matnr)) return m;
        return null;
    }

    private JsonNode findCustomer(String kunnr) {
        for (JsonNode c : state.array(state.sap, "customers")) if (c.path("CUSTOMER").asText().equals(kunnr)) return c;
        return null;
    }

    private synchronized void receive(String matnr, String plant, int quantity) {
        for (JsonNode s : state.array(state.sap, "stock")) {
            if (s.path("MATNR").asText().equals(matnr) && s.path("WERKS").asText().equals(plant)) {
                BigDecimal now = decimal(s.path("LABST")).add(BigDecimal.valueOf(quantity));
                ((ObjectNode) s).put("LABST", now.setScale(3, RoundingMode.HALF_UP).toPlainString());
                return;
            }
        }
        state.array(state.sap, "stock").addObject().put("MATNR", matnr).put("WERKS", plant).put("LGORT", "0001")
                .put("LABST", BigDecimal.valueOf(quantity).setScale(3, RoundingMode.HALF_UP).toPlainString()).put("SPEME", "0.000");
    }

    private static BigDecimal decimal(JsonNode n) {
        try {
            return n.isNumber() ? n.decimalValue() : new BigDecimal(n.asText("0").trim());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private static String stripZeros(String s) {
        return s.replaceFirst("^0+(?=.)", "");
    }

    private ObjectNode obj() {
        return state.mapper().createObjectNode();
    }

    private ArrayNode ret(String type, String message) {
        ArrayNode a = state.mapper().createArrayNode();
        a.add(retLine(type, message));
        return a;
    }

    private ObjectNode retLine(String type, String message) {
        ObjectNode r = obj();
        r.put("TYPE", type);
        r.put("ID", "ZMS");
        r.put("NUMBER", "E".equals(type) ? "100" : "000");
        r.put("MESSAGE", message);
        return r;
    }
}
