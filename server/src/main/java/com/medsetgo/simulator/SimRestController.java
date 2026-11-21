package com.medsetgo.simulator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.function.Supplier;

/**
 * "Zenith Surgical's" home-grown REST API: an API key header, {@code data[]}
 * envelopes, cursor links for paging, nested objects and lower-case enums —
 * nothing like SAP, which is the point.
 */
@RestController
@RequestMapping("/sim/rest/v1")
@ConditionalOnProperty(name = "medsetgo.simulator.enabled", havingValue = "true", matchIfMissing = true)
public class SimRestController {

    private static final int PAGE_SIZE = 4;

    private final SimState state;

    public SimRestController(SimState state) {
        this.state = state;
    }

    @GetMapping({"", "/"})
    public ResponseEntity<JsonNode> root(HttpServletRequest req) {
        return guarded(req, () -> obj().put("api", "Zenith Surgical API v1 (simulated)"));
    }

    @GetMapping("/products")
    public ResponseEntity<JsonNode> products(HttpServletRequest req, @RequestParam(defaultValue = "0") int cursor) {
        return guarded(req, () -> page("products", cursor, "/sim/rest/v1/products"));
    }

    @GetMapping("/kits")
    public ResponseEntity<JsonNode> kits(HttpServletRequest req, @RequestParam(defaultValue = "0") int cursor) {
        return guarded(req, () -> {
            ObjectNode o = page("kits", cursor, "/sim/rest/v1/kits");
            o.withArray("data").forEach(k -> ((ObjectNode) k).remove("components"));
            return o;
        });
    }

    @GetMapping("/kits/{code}")
    public ResponseEntity<JsonNode> kit(HttpServletRequest req, @PathVariable String code) {
        ResponseEntity<JsonNode> denied = authenticate(req);
        if (denied != null) return denied;
        for (JsonNode k : state.array(state.rest, "kits")) {
            if (k.path("code").asText().equals(code)) {
                ObjectNode o = obj();
                o.set("data", k.deepCopy());
                return ResponseEntity.ok(o);
            }
        }
        ObjectNode err = obj();
        err.putObject("error").put("code", "not_found").put("message", "No kit " + code);
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(err);
    }

    @GetMapping("/accounts")
    public ResponseEntity<JsonNode> accounts(HttpServletRequest req, @RequestParam(defaultValue = "0") int cursor) {
        return guarded(req, () -> page("accounts", cursor, "/sim/rest/v1/accounts"));
    }

    @GetMapping("/inventory")
    public ResponseEntity<JsonNode> inventory(HttpServletRequest req, @RequestParam(defaultValue = "0") int cursor) {
        return guarded(req, () -> page("inventory", cursor, "/sim/rest/v1/inventory"));
    }

    @PostMapping("/stock-movements")
    public ResponseEntity<JsonNode> movement(HttpServletRequest req, @RequestBody JsonNode body) {
        ResponseEntity<JsonNode> denied = authenticate(req);
        if (denied != null) return denied;
        if (!body.path("lines").isArray() || body.path("lines").isEmpty()) {
            state.log("REST", "stock-movements", body, "REJECTED");
            ObjectNode err = obj();
            err.putObject("error").put("code", "validation").put("message", "lines must not be empty");
            return ResponseEntity.unprocessableEntity().body(err);
        }
        String id = "SM-" + state.restDocs.getAndIncrement();
        state.log("REST", "stock-movements", body, "POSTED " + id);
        return ResponseEntity.status(HttpStatus.CREATED).body(obj().put("id", id).put("status", "posted"));
    }

    @PostMapping("/invoices")
    public ResponseEntity<JsonNode> invoice(HttpServletRequest req, @RequestBody JsonNode body) {
        ResponseEntity<JsonNode> denied = authenticate(req);
        if (denied != null) return denied;
        BigDecimal total = BigDecimal.ZERO;
        for (JsonNode l : body.path("lines")) {
            total = total.add(new BigDecimal(l.path("unit_price").asText("0")).multiply(new BigDecimal(l.path("qty").asText("0"))));
        }
        String number = "INV-" + state.restDocs.getAndIncrement();
        state.log("REST", "invoices", body, "POSTED " + number);
        ObjectNode o = obj();
        o.putObject("invoice").put("number", number).put("total", total).put("currency", "USD").put("status", "draft");
        return ResponseEntity.status(HttpStatus.CREATED).body(o);
    }

    private ObjectNode page(String collection, int cursor, String path) {
        ArrayNode all = state.array(state.rest, collection);
        ObjectNode o = obj();
        ArrayNode data = o.putArray("data");
        for (int i = cursor; i < Math.min(all.size(), cursor + PAGE_SIZE); i++) data.add(all.get(i).deepCopy());
        ObjectNode links = o.putObject("links");
        if (cursor + PAGE_SIZE < all.size()) links.put("next", path + "?cursor=" + (cursor + PAGE_SIZE));
        else links.putNull("next");
        o.putObject("meta").put("total", all.size());
        return o;
    }

    private ResponseEntity<JsonNode> guarded(HttpServletRequest req, Supplier<JsonNode> body) {
        ResponseEntity<JsonNode> denied = authenticate(req);
        return denied != null ? denied : ResponseEntity.ok(body.get());
    }

    private ResponseEntity<JsonNode> authenticate(HttpServletRequest req) {
        if (SimState.REST_API_KEY.equals(req.getHeader("X-API-Key"))) return null;
        ObjectNode err = obj();
        err.putObject("error").put("code", "invalid_api_key").put("message", "Provide a valid X-API-Key header");
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(err);
    }

    private ObjectNode obj() {
        return state.mapper().createObjectNode();
    }
}
