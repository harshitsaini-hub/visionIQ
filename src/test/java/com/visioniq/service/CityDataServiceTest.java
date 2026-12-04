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

    @Test
    @DisplayName("All-India location directory should load 19,000+ PINs and filter strict prefixes progressively (B -> Bh -> Bho)")
    void testAllIndiaPrefixFilteringAndResolution() {
        assertTrue(cityDataService.getAllLocations().size() >= 19000,
                "Expected full All-India PIN directory (>=19,000 rows), got: " + cityDataService.getAllLocations().size());
        assertEquals(103, cityDataService.getCorridorHubsCount());

        CityDataService.PrefixSearchResult resB = cityDataService.searchPrefix("B", 50);
        CityDataService.PrefixSearchResult resBh = cityDataService.searchPrefix("bh", 50);
        CityDataService.PrefixSearchResult resBho = cityDataService.searchPrefix("Bho", 50);

        assertTrue(resB.totalMatches() > resBh.totalMatches(), "'B' should match more cities than 'Bh'");
        assertTrue(resBh.totalMatches() > resBho.totalMatches(), "'Bh' should match more cities than 'Bho'");
        assertFalse(resBho.matches().isEmpty(), "'Bho' should match Bhopal and other Bho* places");
        assertEquals("Bhopal", resBho.matches().get(0).city(), "Primary major hub Bhopal should rank first for 'Bho'");
        assertTrue(resBho.matches().stream().allMatch(c -> c.city().toLowerCase().startsWith("bho")),
                "All 'Bho' search hits must strictly start with 'Bho'");

        CityDataService.PrefixSearchResult resPin = cityDataService.searchPrefix("462", 25);
        assertFalse(resPin.matches().isEmpty());
        assertEquals("462001", resPin.matches().get(0).pincode());
        assertTrue(resPin.matches().stream().allMatch(c -> c.pincode().startsWith("462")));

        // Verify non-103-hub cities and dropdown "Place (PIN)" format resolve accurately
        CityDataService.City kakinada = cityDataService.resolveStrictLocation("Kakinada", "origin");
        assertEquals("533001", kakinada.pincode());

        CityDataService.City sectorPin = cityDataService.resolveStrictLocation("Sector 16 (160015)", "destination");
        assertEquals("160015", sectorPin.pincode());
    }

    @Test
    @DisplayName("Air transit hub candidate selection and vector failover must exclude non-airport towns like Haridwar and Susner")
    void testAirModeExcludesNonAirportTowns() {
        List<CityDataService.City> airCandidates = cityDataService.findCandidateHubs("110001", "248001", 6, "Air");
        assertTrue(airCandidates.stream().noneMatch(c -> c.city().equalsIgnoreCase("Haridwar")),
                "Non-airport town Haridwar must not be selected for Air corridor: " + airCandidates);

        List<CityDataService.City> airVector = cityDataService.calculateVectorPath("110001", "560001", 3, "Air");
        for (int i = 1; i < airVector.size() - 1; i++) {
            CityDataService.City stop = airVector.get(i);
            assertTrue(cityDataService.isHubEligibleForMode(stop, "Air"),
                    "Intermediate Air stop must be a commercial airport hub, got: " + stop.city());
        }
    }
}
