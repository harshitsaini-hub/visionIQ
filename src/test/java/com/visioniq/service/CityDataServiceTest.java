package com.visioniq.service;

import com.visioniq.exception.LocationValidationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CityDataServiceTest {

    private CityDataService cityDataService;

    @BeforeEach
    void setUp() {
        cityDataService = new CityDataService();
        cityDataService.init();
    }

    @Test
    @DisplayName("Delhi to Mumbai corridor hubs should span western route rather than clustering near origin")
    void testDelhiToMumbaiCorridorHubs() {
        List<CityDataService.City> hubs = cityDataService.findCandidateHubs("110001", "400001", 6);
        assertFalse(hubs.isEmpty(), "Should find corridor hubs between Delhi and Mumbai");

        boolean reachesSouthernHalf = hubs.stream().anyMatch(c -> c.lat() < 24.0);
        assertTrue(reachesSouthernHalf, "Hubs should span southward along the corridor, got: " + hubs);

        assertTrue(hubs.stream().noneMatch(c -> c.city().equalsIgnoreCase("Kolkata")));
    }

    @Test
    @DisplayName("Mumbai to Bengaluru corridor should stay in southern India without hardcoded detours")
    void testMumbaiToBengaluruVectorPath() {
        List<CityDataService.City> path = cityDataService.calculateVectorPath("400001", "560001", 3);
        assertEquals(4, path.size());
        assertEquals("Mumbai", path.get(0).city());
        assertEquals("Bengaluru", path.get(3).city());
        assertTrue(path.stream().noneMatch(c -> c.city().equalsIgnoreCase("Gwalior")),
                "Mumbai to Bengaluru path must stay in southern corridor: " + path);
        Set<String> validCorridor = Set.of("Pune", "Solapur", "Kolhapur", "Belagavi", "Hubballi", "Panaji");
        boolean hasValidStop = path.subList(1, 3).stream().anyMatch(c -> validCorridor.contains(c.city()));
        assertTrue(hasValidStop, "Expected southern corridor hubs, got: " + path);
    }

    @Test
    @DisplayName("Short metro routes under 40km should return no intermediate candidate hubs")
    void testNearbyMetroRoute() {
        List<CityDataService.City> hubs = cityDataService.findCandidateHubs("110001", "122001", 6);
        assertTrue(hubs.isEmpty(), "Delhi to Gurgaon (<40km) should not need intermediate long-haul hubs");
    }

    @Test
    @DisplayName("Two-tier location validation catches ambiguous state names and unknown cities")
    void testStrictTwoTierLocationResolution() {
        CityDataService.City valid = cityDataService.resolveStrictLocation("Haridwar", "origin");
        assertEquals("249401", valid.pincode());

        LocationValidationException stateEx = assertThrows(
                LocationValidationException.class,
                () -> cityDataService.resolveStrictLocation("Uttarakhand", "destination")
        );
        assertEquals("AMBIGUOUS_STATE_WARNING", stateEx.getErrorType());
        assertFalse(stateEx.getSuggestions().isEmpty());

        LocationValidationException unknownEx = assertThrows(
                LocationValidationException.class,
                () -> cityDataService.resolveStrictLocation("Abrakadabra", "destination")
        );
        assertEquals("UNKNOWN_LOCATION_ERROR", unknownEx.getErrorType());
    }
}
