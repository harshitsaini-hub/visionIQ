package com.visioniq.service;

import com.visioniq.model.RouteStop;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

class RouteEstimationServiceTest {

    @Mock
    private GeminiService geminiService;

    private CityDataService cityDataService;
    private RouteEstimationService routeEstimationService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        cityDataService = new CityDataService();
        cityDataService.init();
        routeEstimationService = new RouteEstimationService(geminiService, cityDataService);
    }

    @Test
    @DisplayName("Air transit estimation excludes non-airport intermediate cities like Haridwar even if returned by LLM")
    void testAirModeRejectsNonAirportIntermediateStop() {
        when(geminiService.getActiveProviderLabel()).thenReturn("Groq AI");
        when(geminiService.callGemini(anyString())).thenReturn("""
                [
                  {"day": 0, "city": "Delhi", "pincode": "110001"},
                  {"day": 1, "city": "Haridwar", "pincode": "249401"},
                  {"day": 2, "city": "Dehradun", "pincode": "248001"}
                ]
                """);

        RouteEstimationService.RouteEstimationOutcome outcome =
                routeEstimationService.estimateRouteWithProvenance("110001", "248001", "Air", 2);

        List<RouteStop> stops = outcome.stops();
        assertTrue(stops.size() >= 2);
        assertEquals("Delhi", stops.get(0).getCity());
        assertEquals("Dehradun", stops.get(stops.size() - 1).getCity());
        assertTrue(stops.stream().noneMatch(s -> "Haridwar".equalsIgnoreCase(s.getCity())),
                "Air transit should never route via non-airport Haridwar, got: " + stops);
    }

    @Test
    @DisplayName("Timeline stops compress and normalize strictly onto Day 0 through estimatedDays")
    void testNormalizesTimelineStrictlyToCarrierEtaDays() {
        when(geminiService.getActiveProviderLabel()).thenReturn("Groq AI");
        when(geminiService.callGemini(anyString())).thenReturn("""
                [
                  {"day": 0, "city": "Mumbai", "pincode": "400001"},
                  {"day": 1, "city": "Pune", "pincode": "411001"},
                  {"day": 2, "city": "Hyderabad", "pincode": "500001"},
                  {"day": 3, "city": "Bengaluru", "pincode": "560001"}
                ]
                """);

        RouteEstimationService.RouteEstimationOutcome outcome =
                routeEstimationService.estimateRouteWithProvenance("400001", "560001", "Air", 2);

        List<RouteStop> stops = outcome.stops();
        assertEquals(3, stops.size(), "2-day Air corridor should compress strictly to Day 0 -> Day 1 -> Day 2");
        assertEquals(0, stops.get(0).getDay());
        assertEquals(1, stops.get(1).getDay());
        assertEquals(2, stops.get(2).getDay());
        assertEquals("Bengaluru", stops.get(2).getCity());
    }
}
