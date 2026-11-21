package com.medsetgo.audit;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/** Builds the field-by-field "from → to" of a change. */
public final class Changes {

    public record Change(String field, String from, String to) {
    }

    private final List<Change> list = new ArrayList<>();

    public static Changes start() {
        return new Changes();
    }

    /** Before/after snapshots of the same object; only fields that differ are kept. */
    public static Changes diff(Map<String, ?> before, Map<String, ?> after) {
        Changes c = new Changes();
        Map<String, Object> keys = new LinkedHashMap<>(before);
        keys.putAll(after);
        for (String k : keys.keySet()) c.field(k, before.get(k), after.get(k));
        return c;
    }

    public Changes field(String field, Object from, Object to) {
        String f = text(from);
        String t = text(to);
        if (!Objects.equals(f, t)) list.add(new Change(field, f, t));
        return this;
    }

    /** A secret: record that it changed, never what to. */
    public Changes secret(String field, boolean wasSet, String newValue) {
        if (newValue == null) return this;
        if (newValue.isEmpty()) {
            if (wasSet) list.add(new Change(field, "(set)", "(cleared)"));
        } else {
            list.add(new Change(field, wasSet ? "(set)" : "(not set)", "(changed)"));
        }
        return this;
    }

    /** For sets: shows what was added and removed rather than two long lists. */
    public Changes set(String field, Collection<?> before, Collection<?> after) {
        Set<String> b = new TreeSet<>(before.stream().map(String::valueOf).toList());
        Set<String> a = new TreeSet<>(after.stream().map(String::valueOf).toList());
        Set<String> added = new TreeSet<>(a);
        added.removeAll(b);
        Set<String> removed = new TreeSet<>(b);
        removed.removeAll(a);
        if (!added.isEmpty() || !removed.isEmpty()) {
            list.add(new Change(field, removed.isEmpty() ? null : "− " + String.join(", ", removed),
                    added.isEmpty() ? null : "+ " + String.join(", ", added)));
        }
        return this;
    }

    public Changes note(String field, String value) {
        list.add(new Change(field, null, value));
        return this;
    }

    public boolean isEmpty() {
        return list.isEmpty();
    }

    public List<Change> list() {
        return List.copyOf(list);
    }

    private static String text(Object o) {
        if (o == null) return null;
        String s = o instanceof Collection<?> c ? String.join(", ", new TreeSet<>(c.stream().map(String::valueOf).toList())) : String.valueOf(o);
        return s.isEmpty() ? null : s;
    }
}
