package dev.hwei.ai;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Petits constructeurs de JSON Schema pour décrire les paramètres des outils. */
public final class Schemas {

    private Schemas() {
    }

    public static Map<String, Object> object(Map<String, Object> properties, List<String> required) {
        var schema = new LinkedHashMap<String, Object>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", required);
        return schema;
    }

    public static Map<String, Object> none() {
        return object(Map.of(), List.of());
    }

    public static Map<String, Object> string(String description) {
        return Map.of("type", "string", "description", description);
    }

    public static Map<String, Object> integer(String description, int min, int max) {
        return Map.of("type", "integer", "description", description, "minimum", min, "maximum", max);
    }

    public static Map<String, Object> bool(String description) {
        return Map.of("type", "boolean", "description", description);
    }

    public static Map<String, Object> enumeration(String description, List<String> values) {
        return Map.of("type", "string", "description", description, "enum", values);
    }

    public static Map<String, Object> stringList(String description) {
        return Map.of("type", "array", "description", description, "items", Map.of("type", "string"));
    }
}
