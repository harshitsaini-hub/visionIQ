package com.visioniq.controller;

import com.visioniq.repository.LocationRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"visioniq.ai.fail-fast=false"})
@AutoConfigureMockMvc
class LocationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LocationRepository locationRepository;

    @Test
    @DisplayName("H2 `locations` table should be seeded with 19,000+ All-India PIN records on startup")
    void testH2LocationsSeeded() throws Exception {
        long total = locationRepository.count();
        assertTrue(total >= 19000, "Expected >=19000 rows in H2 locations table, found: " + total);

        mockMvc.perform(get("/api/locations/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalLocations", greaterThanOrEqualTo(19000)))
                .andExpect(jsonPath("$.majorHubs").value(103));
    }

    @Test
    @DisplayName("GET /api/locations/search filters progressively on B -> Bh -> Bho and PIN prefix 462")
    void testProgressivePrefixSearchEndpoint() throws Exception {
        mockMvc.perform(get("/api/locations/search").param("q", "Bho").param("limit", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.query").value("Bho"))
                .andExpect(jsonPath("$.results[0].city").value("Bhopal"))
                .andExpect(jsonPath("$.results[0].pincode").value("462001"))
                .andExpect(jsonPath("$.results[*].city", everyItem(startsWithIgnoringCase("Bho"))));

        mockMvc.perform(get("/api/locations/search").param("q", "462").param("limit", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].pincode").value("462001"))
                .andExpect(jsonPath("$.results[*].pincode", everyItem(startsWith("462"))));
    }

    @Test
    @DisplayName("GET /api/locations/resolve supports non-hub All-India cities and returns 422 on ambiguous states")
    void testResolveEndpointAndValidationErrors() throws Exception {
        mockMvc.perform(get("/api/locations/resolve").param("q", "533001").param("field", "origin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.city").value("Kakinada"))
                .andExpect(jsonPath("$.pincode").value("533001"));

        mockMvc.perform(get("/api/locations/resolve").param("q", "Uttarakhand").param("field", "destination"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorType").value("AMBIGUOUS_STATE_WARNING"))
                .andExpect(jsonPath("$.suggestions[0]").exists());
    }
}
