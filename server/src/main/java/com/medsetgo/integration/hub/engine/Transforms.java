package com.medsetgo.integration.hub.engine;

import java.util.LinkedHashMap;
import java.util.Map;

final class Transforms {

    private Transforms() {
    }

    static String stripLeadingZeros(String s) {
        String trimmed = s.trim();
        return trimmed.replaceFirst("^0+(?=.)", "");
    }

    /**
     * {@code ZIMP=IMPLANT;ZINS=INSTRUMENT;*=INSTRUMENT}. Separators may be ; , or newlines.
     * Keys match case-insensitively after trimming. No match and no {@code *}: the value passes through.
     */
    static String valueMap(String value, String spec) {
        Map<String, String> map = parseMap(spec);
        String key = value == null ? "" : value.trim();
        for (Map.Entry<String, String> e : map.entrySet()) {
            if (!e.getKey().equals("*") && e.getKey().equalsIgnoreCase(key)) return e.getValue();
        }
        if (map.containsKey("*")) return map.get("*");
        return value;
    }

    static Map<String, String> parseMap(String spec) {
        Map<String, String> map = new LinkedHashMap<>();
        if (spec == null) return map;
        for (String pair : spec.split("[;,\\n]")) {
            int eq = pair.indexOf('=');
            if (eq < 0) continue;
            map.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
        }
        return map;
    }
}
