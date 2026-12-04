package com.visioniq.service;

import com.visioniq.model.Carrier;
import com.visioniq.model.RankedCarrier;
import com.visioniq.repository.CarrierRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

class CarrierServiceTest {

    @Mock
    private GeminiService geminiService;

    @Mock
    private WeatherService weatherService;

    @Mock
    private RouteEstimationService routeEstimationService;

    @Mock
    private CarrierRepository carrierRepository;

    private CarrierService carrierService;
    private Carrier airCarrier;
    private Carrier roadCarrier;
    private Carrier postalRailCarrier;
    private Carrier coldChainAirCarrier;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        CityDataService cityDataService = new CityDataService();
        cityDataService.init();
        carrierService = new CarrierService(geminiService, weatherService, routeEstimationService, carrierRepository, cityDataService);

        airCarrier = new Carrier();
        airCarrier.setId(1L);
        airCarrier.setName("BlueDart");
        airCarrier.setMode("Air");
        airCarrier.setEstimatedDays(2);
        airCarrier.setCostPerKg(120.0);
        airCarrier.setReliabilityScore(90.0);
        airCarrier.setActiveStatus(true);
        airCarrier.setColdChainCapable(true);

        roadCarrier = new Carrier();
        roadCarrier.setId(2L);
        roadCarrier.setName("Delhivery");
        roadCarrier.setMode("Road");
        roadCarrier.setEstimatedDays(4);
        roadCarrier.setCostPerKg(45.0);
        roadCarrier.setReliabilityScore(80.0);
        roadCarrier.setActiveStatus(true);
        roadCarrier.setColdChainCapable(false);

        postalRailCarrier = new Carrier();
        postalRailCarrier.setId(3L);
        postalRailCarrier.setName("India Post");
        postalRailCarrier.setMode("Rail");
        postalRailCarrier.setEstimatedDays(7);
        postalRailCarrier.setCostPerKg(20.0);
        postalRailCarrier.setCategory("GENERAL");
        postalRailCarrier.setReliabilityScore(65.0);
        postalRailCarrier.setActiveStatus(true);
        postalRailCarrier.setColdChainCapable(false);

        coldChainAirCarrier = new Carrier();
        coldChainAirCarrier.setId(4L);
        coldChainAirCarrier.setName("Kuehne+Nagel India");
        coldChainAirCarrier.setMode("Air");
        coldChainAirCarrier.setEstimatedDays(3);
        coldChainAirCarrier.setCostPerKg(150.0);
        coldChainAirCarrier.setCategory("COLD_CHAIN");
        coldChainAirCarrier.setReliabilityScore(92.0);
        coldChainAirCarrier.setActiveStatus(true);
        coldChainAirCarrier.setColdChainCapable(true);

        when(carrierRepository.findByActiveStatusTrue()).thenReturn(List.of(airCarrier, roadCarrier));
        when(carrierRepository.findByCategoryInAndActiveStatusTrue(anyList())).thenReturn(List.of(airCarrier, roadCarrier));
        when(weatherService.buildWeatherSummary(anyString(), anyString())).thenReturn("Clear weather");
        when(routeEstimationService.estimateRouteStops(anyString(), anyString(), anyString(), anyInt())).thenReturn(List.of());
        when(weatherService.batchFetchForecasts(anyList(), anyMap())).thenReturn(List.of());
        when(geminiService.analyzeRouteWithWeather(anyString(), anyString(), anyString(), anyString())).thenReturn("Route looks clear");
    }

    @Test
    @DisplayName("Should rank carriers and attach auditable simulated formulas")
    void testGetRankedCarriers() {
        List<RankedCarrier> ranked = carrierService.getRankedCarriers(
                "110001", "400001", "Electronics", "FASTEST", true, false
        );

        assertNotNull(ranked);
        assertEquals(2, ranked.size());
        assertEquals("BlueDart", ranked.get(0).getName(), "BlueDart Air should rank first for FASTEST priority");
        assertNotNull(ranked.get(0).getTimeline());
        assertTrue(ranked.get(0).isSimulatedMetrics());
        assertTrue(ranked.get(0).getCorridorDistanceKm() > 1000);
        assertNotNull(ranked.get(0).getEtaFormula());
        assertNotNull(ranked.get(0).getTariffFormula());
        assertNotNull(ranked.get(0).getScoreBreakdown());
        assertEquals("Route looks clear", carrierService.getLastRouteInsight());
    }

    @Test
    @DisplayName("Should filter out non-refrigerated slow postal rail modes for FASTEST Food & Perishables")
    void testFastPerishableFiltersIncompatibleModes() {
        when(carrierRepository.findByCategoryInAndActiveStatusTrue(anyList()))
                .thenReturn(List.of(coldChainAirCarrier, postalRailCarrier));

        List<RankedCarrier> ranked = carrierService.getRankedCarriers(
                "110001", "400001", "Food & Perishables", "FASTEST", false, true
        );

        assertEquals(1, ranked.size());
        assertEquals("Kuehne+Nagel India", ranked.get(0).getName());
        assertFalse(carrierService.getLastFilteredOutWarnings().isEmpty());
        assertTrue(carrierService.getLastFilteredOutWarnings().get(0).contains("India Post"));
    }

    @Test
    @DisplayName("Should attach explicit cold-chain spoilage warning for non-refrigerated carriers on BALANCED perishables")
    void testBalancedPerishableFlagsSpoilageRisk() {
        when(carrierRepository.findByCategoryInAndActiveStatusTrue(anyList()))
                .thenReturn(List.of(coldChainAirCarrier, postalRailCarrier));

        List<RankedCarrier> ranked = carrierService.getRankedCarriers(
                "110001", "400001", "Food & Perishables", "BALANCED", false, true
        );

        RankedCarrier railResult = ranked.stream()
                .filter(c -> c.getName().equals("India Post"))
                .findFirst()
                .orElseThrow();

        assertFalse(railResult.isColdChainCompatible());
        assertNotNull(railResult.getComplianceWarning());
        assertTrue(railResult.getComplianceWarning().contains("SPOILAGE RISK"));
    }

    @Test
    @DisplayName("Tariff derivation formula must match exact 0.1 km precision and paisa-accurate summation")
    void testTariffFormulaExactPrecision() {
        List<RankedCarrier> ranked = carrierService.getRankedCarriers(
                "110001", "533001", "Electronics", "FASTEST", true, false
        );
        RankedCarrier top = ranked.get(0);
        Pattern pattern = Pattern.compile(
                "Base ₹([\\d.]+)/kg \\+ \\(([\\d.]+) km × ₹([\\d.]+)/km = ₹([\\d.]+)\\)(?: \\+ ₹([\\d.]+) handling surcharge)? = ₹([\\d.]+)/kg"
        );
        Matcher m = pattern.matcher(top.getTariffFormula());
        assertTrue(m.find(), "Unexpected tariff formula format: " + top.getTariffFormula());

        double base = Double.parseDouble(m.group(1));
        double distDisplayed = Double.parseDouble(m.group(2));
        double rate = Double.parseDouble(m.group(3));
        double distCharge = Double.parseDouble(m.group(4));
        double surcharge = m.group(5) != null ? Double.parseDouble(m.group(5)) : 0.0;
        double total = Double.parseDouble(m.group(6));

        assertEquals(top.getCorridorDistanceKm(), distDisplayed, 0.01);
        assertEquals(Math.round(distDisplayed * rate * 100.0) / 100.0, distCharge, 0.001);
        assertEquals(Math.round((base + distCharge + surcharge) * 100.0) / 100.0, total, 0.001);
        assertEquals(top.getCostPerKg(), total, 0.001);
    }

    @Test
    @DisplayName("RiskPenalty string explicitly states cutoff or active hazard reason in provenance")
    void testRiskPenaltyProvenanceLabel() {
        List<RankedCarrier> airSafe = carrierService.getRankedCarriers(
                "110001", "400001", "Electronics", "FASTEST", false, false
        );
        RankedCarrier topAir = airSafe.get(0);
        assertTrue(topAir.getScoreBreakdown().contains("RiskPenalty(0.00, VRI \u2264 30)")
                        || topAir.getScoreBreakdown().contains("RiskPenalty(0.00, no hazard triggers)"),
                "Zero risk penalty should explain threshold/no-hazard reason: " + topAir.getScoreBreakdown());

        List<RankedCarrier> fragileRun = carrierService.getRankedCarriers(
                "110001", "400001", "Electronics", "BALANCED", true, false
        );
        RankedCarrier fragileRoad = fragileRun.stream()
                .filter(c -> "Road".equalsIgnoreCase(c.getMode()))
                .findFirst()
                .orElseThrow();
        assertTrue(fragileRoad.getScoreBreakdown().contains("cargo/weather hazard"),
                "Non-zero risk penalty should state active hazard: " + fragileRoad.getScoreBreakdown());
    }
}
