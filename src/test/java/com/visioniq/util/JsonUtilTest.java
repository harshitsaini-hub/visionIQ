package com.visioniq.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JsonUtilTest {

    @Test
    @DisplayName("Should preserve outer array brackets when extracting JSON array of objects")
    void testExtractJsonArrayOfObjects() {
        String raw = """
                ```json
                [
                  {"day": 0, "city": "Delhi", "pincode": "110001"},
                  {"day": 1, "city": "Jaipur", "pincode": "302001"},
                  {"day": 2, "city": "Mumbai", "pincode": "400001"}
                ]
                ```
                """;
        String extracted = JsonUtil.extractJson(raw);
        assertTrue(extracted.startsWith("[") && extracted.endsWith("]"),
                "Extracted JSON should keep surrounding array brackets: " + extracted);
        assertTrue(extracted.contains("\"Jaipur\""));
    }

    @Test
    @DisplayName("Should preserve outer braces when extracting JSON object containing arrays")
    void testExtractJsonObjectWithNestedArray() {
        String raw = "Sure, here is the object:\n{\"insight\": \"Fast corridor\", \"reasons\": [\"Low risk\", \"Clear\"]}\nEnd.";
        String extracted = JsonUtil.extractJson(raw);
        assertTrue(extracted.startsWith("{") && extracted.endsWith("}"),
                "Extracted JSON should keep surrounding object braces: " + extracted);
        assertTrue(extracted.contains("\"reasons\""));
    }
}
