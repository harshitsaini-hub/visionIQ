package com.visioniq.util;

/**
 * Utility for cleaning AI-generated JSON responses.
 */
public class JsonUtil {

    private JsonUtil() {}

    /**
     * Strips markdown code fences and extracts the JSON object/array from raw AI output.
     */
    public static String extractJson(String raw) {
        if (raw == null || raw.isBlank()) return raw;
        String cleaned = raw.replace("```json", "").replace("```", "").trim();

        int objStart = cleaned.indexOf("{");
        int arrStart = cleaned.indexOf("[");

        if (arrStart != -1 && (objStart == -1 || arrStart < objStart)) {
            int arrEnd = cleaned.lastIndexOf("]");
            if (arrEnd > arrStart) {
                return cleaned.substring(arrStart, arrEnd + 1);
            }
        }

        if (objStart != -1) {
            int objEnd = cleaned.lastIndexOf("}");
            if (objEnd > objStart) {
                return cleaned.substring(objStart, objEnd + 1);
            }
        }

        return cleaned;
    }
}

