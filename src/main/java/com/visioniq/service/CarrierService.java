package com.visioniq.service;

import com.visioniq.model.Carrier;
import com.visioniq.model.DayWeather;
import com.visioniq.model.JourneyTimeline;
import com.visioniq.model.RankedCarrier;
import com.visioniq.model.RouteStop;
import com.visioniq.repository.CarrierRepository;
import com.visioniq.service.RouteEstimationService.RouteEstimationOutcome;
import com.visioniq.util.CategoryResolver;
import com.visioniq.util.JsonUtil;
import com.visioniq.util.ScoringEngine;
import com.visioniq.util.ScoringEngine.ScoreAuditResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
public class CarrierService {

    private static final String DEFAULT_CARGO_TYPE = "General goods";
    private static final ZoneId IST_ZONE = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter DISPLAY_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'IST'");

    private final GeminiService geminiService;
    private final WeatherService weatherService;
    private final RouteEstimationService routeEstimationService;
    private final CarrierRepository carrierRepository;
    private final CityDataService cityDataService;
    private final ObjectMapper mapper = new ObjectMapper();

    private volatile String lastRouteInsight;
    private volatile double lastCorridorDistanceKm;
    private volatile String lastWeatherSource;
    private volatile String lastTelemetryFetchedAt;
    private volatile String lastTelemetryDisplayTime;
    private volatile String lastWaypointSource;
    private volatile List<String> lastFilteredOutWarnings = List.of();

    public CarrierService(GeminiService geminiService,
                          WeatherService weatherService,
                          RouteEstimationService routeEstimationService,
                          CarrierRepository carrierRepository,
                          CityDataService cityDataService) {
        this.geminiService = geminiService;
        this.weatherService = weatherService;
        this.routeEstimationService = routeEstimationService;
        this.carrierRepository = carrierRepository;
        this.cityDataService = cityDataService;
    }

    @SuppressWarnings("null")
    public List<RankedCarrier> getRankedCarriers(
            String origin, String destination, String cargoType,
            String priority, boolean fragile, boolean perishable) {

        String safeCargoType = (cargoType == null || cargoType.trim().isEmpty()) ? DEFAULT_CARGO_TYPE : cargoType.trim();
        String cargoLower = safeCargoType.toLowerCase(Locale.ROOT);

        boolean fragileCargo = cargoLower.contains("glass") || cargoLower.contains("electronic") || fragile;
        boolean perishableCargo = cargoLower.contains("food")
                || cargoLower.contains("fish")
                || cargoLower.contains("meat")
                || cargoLower.contains("pharma")
                || cargoLower.contains("dairy")
                || cargoLower.contains("frozen")
                || cargoLower.contains("vaccine")
                || cargoLower.contains("perishable")
                || cargoLower.contains("cold chain")
                || perishable;

        String resolvedCategory = CategoryResolver.resolve(safeCargoType);
        if (resolvedCategory == null) {
            resolvedCategory = geminiService.resolveCargoCategory(safeCargoType);
            System.out.println("[INFO] AI resolved '" + safeCargoType + "' -> " + resolvedCategory);
        } else {
            System.out.println("[INFO] Direct resolved '" + safeCargoType + "' -> " + resolvedCategory);
        }

        List<String> categories = new ArrayList<>();
        categories.add(resolvedCategory);
        if (!"GENERAL".equals(resolvedCategory)) {
            categories.add("GENERAL");
        }
        List<Carrier> rawCarriers = carrierRepository.findByCategoryInAndActiveStatusTrue(categories);

        CityDataService.City originCityObj = cityDataService.findByPincode(origin);
        CityDataService.City destCityObj = cityDataService.findByPincode(destination);
        double distKm = Math.max(0.0, cityDataService.calculateDistance(originCityObj, destCityObj));
        double roundedDistKm = Math.round(distKm * 10.0) / 10.0;
        boolean isLocal = origin != null && destination != null
                && (origin.equals(destination) || (distKm >= 0 && distKm < 45.0));

        List<CarrierSimulation> simulations = new ArrayList<>();
        List<String> excludedWarnings = new ArrayList<>();

        for (Carrier c : rawCarriers) {
            CarrierSimulation sim = simulateCarrierMetrics(c, roundedDistKm, isLocal, fragileCargo, perishableCargo);
            boolean fastPerishableMode = perishableCargo && "FASTEST".equalsIgnoreCase(priority);
            boolean incompatibleFastPerishable = fastPerishableMode
                    && (!c.isColdChainCapable() || ("Rail".equalsIgnoreCase(c.getMode()) && sim.modeledDays > 3));

            if (incompatibleFastPerishable) {
                String unitLabel = sim.modeledDays == 1 ? "day" : "days";
                excludedWarnings.add(
                        c.getName() + " (" + c.getMode() + ", est. " + sim.modeledDays + " " + unitLabel + "): excluded under FASTEST perishable SLA due to "
                                + (!c.isColdChainCapable() ? "lack of active refrigeration" : "excessive rail transit duration (>72h)")
                );
                continue;
            }
            simulations.add(sim);
        }

        if (simulations.isEmpty() && !rawCarriers.isEmpty()) {
            excludedWarnings.clear();
            for (Carrier c : rawCarriers) {
                simulations.add(simulateCarrierMetrics(c, roundedDistKm, isLocal, fragileCargo, perishableCargo));
            }
        }

        CompletableFuture<String> weatherSummaryFuture = CompletableFuture.supplyAsync(() ->
                weatherService.buildWeatherSummary(origin, destination)
        );

        Map<String, Integer> cargoSuitability = cityDataService.getCargoModeSuitability(safeCargoType, resolvedCategory);

        Map<String, CompletableFuture<RouteEstimationOutcome>> profileFutures = new HashMap<>();
        for (CarrierSimulation sim : simulations) {
            String profileKey = sim.carrier.getMode() + ":" + sim.modeledDays;
            profileFutures.computeIfAbsent(profileKey, k -> CompletableFuture.supplyAsync(() -> {
                RouteEstimationOutcome outcome = routeEstimationService.estimateRouteWithProvenance(
                        origin, destination, sim.carrier.getMode(), sim.modeledDays
                );
                if (outcome == null) {
                    List<RouteStop> legacyStops = routeEstimationService.estimateRouteStops(
                            origin, destination, sim.carrier.getMode(), sim.modeledDays
                    );
                    outcome = new RouteEstimationOutcome(
                            legacyStops != null ? legacyStops : List.of(),
                            "Deterministic Corridor Estimator",
                            OffsetDateTime.now(IST_ZONE).toString()
                    );
                }
                return outcome;
            }));
        }

        CompletableFuture.allOf(profileFutures.values().toArray(new CompletableFuture[0])).join();
        String weatherSummary = weatherSummaryFuture.join();

        Map<Long, RouteEstimationOutcome> carrierRouteMap = new HashMap<>();
        for (CarrierSimulation sim : simulations) {
            String profileKey = sim.carrier.getMode() + ":" + sim.modeledDays;
            carrierRouteMap.put(sim.carrier.getId(), profileFutures.get(profileKey).join());
        }

        Map<String, DayWeather> sharedDedupCache = new ConcurrentHashMap<>();
        List<RankedCarrier> rankedList = new ArrayList<>();

        double totalCost = 0;
        double totalSpeed = 0;
        for (CarrierSimulation sim : simulations) {
            totalCost += sim.modeledCostPerKg;
            totalSpeed += sim.modeledDays;
        }
        double avgCost = simulations.isEmpty() ? 50 : totalCost / simulations.size();
        double avgSpeed = simulations.isEmpty() ? 4 : totalSpeed / simulations.size();

        OffsetDateTime nowIst = OffsetDateTime.now(IST_ZONE);
        String defaultFetchedIso = nowIst.toString();
        String defaultDisplayTime = nowIst.format(DISPLAY_FMT);

        for (CarrierSimulation sim : simulations) {
            Carrier c = sim.carrier;
            RankedCarrier rc = new RankedCarrier();
            rc.setId(c.getId());
            rc.setName(c.getName());
            rc.setMode(c.getMode());
            rc.setEstimatedDays(sim.modeledDays);
            rc.setCostPerKg(sim.modeledCostPerKg);
            rc.setBaseRatePerKg(c.getCostPerKg());
            rc.setWebsite(c.getWebsite());
            rc.setReliabilityScore(c.getReliabilityScore());
            rc.setActiveStatus(c.isActiveStatus());
            rc.setCategory(c.getCategory());
            rc.setColdChainCapable(c.isColdChainCapable());
            rc.setSimulatedMetrics(true);
            rc.setCorridorDistanceKm(roundedDistKm);
            rc.setEtaFormula(sim.etaFormula);
            rc.setTariffFormula(sim.tariffFormula);

            RouteEstimationOutcome routeOutcome = carrierRouteMap.get(c.getId());
            List<RouteStop> stops = routeOutcome != null ? routeOutcome.stops() : List.of();
            rc.setWaypointSource(routeOutcome != null ? routeOutcome.source() : "Deterministic Corridor");

            List<DayWeather> dayWeathers = weatherService.batchFetchForecasts(stops, sharedDedupCache);
            rc.setTimeline(new JourneyTimeline(dayWeathers));

            String carrierTelemetryTs = dayWeathers.stream()
                    .map(DayWeather::getDisplayTimestamp)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse(defaultDisplayTime);
            rc.setTelemetryTimestamp(carrierTelemetryTs);

            ScoreAuditResult scoreAudit = ScoringEngine.evaluateWithBreakdown(
                    c,
                    sim.modeledCostPerKg,
                    sim.modeledDays,
                    priority,
                    fragileCargo,
                    perishableCargo,
                    dayWeathers,
                    avgCost,
                    avgSpeed,
                    cargoSuitability
            );

            double score = scoreAudit.finalScore();
            String breakdown = scoreAudit.breakdown();
            if (isLocal) {
                if ("Road".equalsIgnoreCase(c.getMode())) {
                    score = Math.max(0, Math.min(100, Math.round((score + 40.0) * 100.0) / 100.0));
                    breakdown += String.format(Locale.US, " + LocalRoadBoost(+40.00) = %.2f/100", score);
                } else if ("Air".equalsIgnoreCase(c.getMode()) || "Rail".equalsIgnoreCase(c.getMode())) {
                    score = Math.max(0, Math.min(100, Math.round((score - 50.0) * 100.0) / 100.0));
                    breakdown += String.format(Locale.US, " + MetroLongHaulPenalty(-50.00) = %.2f/100", score);
                }
            }

            score = Math.max(0, Math.min(100, Math.round(score * 100.0) / 100.0));
            int riskScore = (int) Math.max(0, 100 - score);
            if (scoreAudit.riskPenalty() == 0.0) {
                String zeroPenaltyLabel = riskScore <= 30
                        ? "RiskPenalty(0.00, VRI \u2264 30)"
                        : "RiskPenalty(0.00, no hazard triggers)";
                breakdown = breakdown.replace("RiskPenalty(0.00)", zeroPenaltyLabel);
            } else {
                breakdown = breakdown.replaceFirst(
                        "RiskPenalty\\(([\\d.]+)\\)",
                        "RiskPenalty($1, cargo/weather hazard)"
                );
            }

            rc.setScore(score);
            rc.setRiskScore(riskScore);
            rc.setGrade(ScoringEngine.assignGrade(score));
            rc.setScoreBreakdown(breakdown);

            boolean coldCompatible = !perishableCargo || (c.isColdChainCapable() && (sim.modeledDays <= 4 || !"Rail".equalsIgnoreCase(c.getMode())));
            rc.setColdChainCompatible(coldCompatible);
            if (!coldCompatible) {
                String warnMsg = !c.isColdChainCapable()
                        ? "COLD-CHAIN SPOILAGE RISK: Non-refrigerated transit exposes perishable cargo over " + sim.modeledDays + " days"
                        : "EXTENDED COLD TRANSIT WARNING: " + sim.modeledDays + "-day rail haul risks thermal drift";
                rc.setComplianceWarning(warnMsg);
            }

            populateCarrierInsight(rc, dayWeathers, avgCost, avgSpeed, fragileCargo, perishableCargo);

            int confidence = calculateConfidence(rc.getScore(), rc.getRiskScore(), weatherSummary, rc);
            rc.setConfidenceScore(confidence);

            rankedList.add(rc);
        }

        if ("CHEAPEST".equalsIgnoreCase(priority)) {
            rankedList.sort((a, b) -> {
                int costComp = Double.compare(a.getCostPerKg(), b.getCostPerKg());
                if (costComp != 0) return costComp;
                return Double.compare(b.getScore(), a.getScore());
            });
        } else if ("FASTEST".equalsIgnoreCase(priority)) {
            rankedList.sort((a, b) -> {
                int daysComp = Integer.compare(a.getEstimatedDays(), b.getEstimatedDays());
                if (daysComp != 0) return daysComp;
                return Double.compare(b.getScore(), a.getScore());
            });
        } else {
            rankedList.sort((a, b) -> Double.compare(b.getScore(), a.getScore()));
        }

        String originLabel = originCityObj != null ? originCityObj.city() + " (" + origin + ")" : origin;
        String destLabel = destCityObj != null ? destCityObj.city() + " (" + destination + ")" : destination;

        CompletableFuture<String> routeInsightFuture = CompletableFuture.supplyAsync(() ->
                geminiService.analyzeRouteWithWeather(originLabel, destLabel, safeCargoType, weatherSummary)
        );

        CompletableFuture<Void> topCarrierInsightFuture = CompletableFuture.runAsync(() -> {
            if (!rankedList.isEmpty()) {
                RankedCarrier rc = rankedList.get(0);
                String safeWeather = (weatherSummary == null) ? "unavailable" : weatherSummary;

                String prompt = """
                You are a logistics AI.
                Analyze ONE top carrier and return JSON only.
                RULES: Return ONLY valid JSON, no markdown, no extra text.
                FORMAT:
                {
                "insight": "1 short sentence explaining suitability based on distance %.1f km, %d days ETA, ₹%.2f/kg simulated tariff, and live weather",
                "reasons": ["reason 1", "reason 2", "reason 3"],
                "explanation": "1 short sentence summarizing ranking trade-off"
                }
                INPUT:
                Carrier: %s
                Mode: %s
                Estimated Transit: %d days
                Simulated Cost: %.2f
                Cargo: %s
                Cold Chain Capable: %s
                Weather: %s
                """.formatted(
                        roundedDistKm, rc.getEstimatedDays(), rc.getCostPerKg(),
                        rc.getName(), rc.getMode(), rc.getEstimatedDays(), rc.getCostPerKg(),
                        safeCargoType, rc.isColdChainCapable(), safeWeather
                );

                String aiResponseRaw = geminiService.callGemini(prompt);

                try {
                    if (aiResponseRaw != null && !aiResponseRaw.trim().isEmpty()) {
                        String cleanJson = JsonUtil.extractJson(aiResponseRaw);
                        Map<?, ?> map = mapper.readValue(cleanJson, Map.class);

                        if (map.containsKey("insight")) rc.setAiInsight(map.get("insight").toString());
                        if (map.containsKey("explanation")) rc.setExplanation(map.get("explanation").toString());
                        if (map.containsKey("reasons") && map.get("reasons") instanceof List<?>) {
                            List<String> parsedReasons = ((List<?>) map.get("reasons")).stream()
                                    .filter(Objects::nonNull).map(Object::toString).limit(3).collect(Collectors.toList());
                            if (!parsedReasons.isEmpty()) rc.setAiReasons(parsedReasons);
                        }
                    }
                } catch (Exception ignored) {
                }
            }
        });

        CompletableFuture.allOf(routeInsightFuture, topCarrierInsightFuture).join();

        lastRouteInsight = routeInsightFuture.join();
        lastCorridorDistanceKm = roundedDistKm;
        lastFilteredOutWarnings = excludedWarnings;
        lastTelemetryFetchedAt = defaultFetchedIso;
        lastTelemetryDisplayTime = defaultDisplayTime;

        if (!rankedList.isEmpty()) {
            RankedCarrier top = rankedList.get(0);
            lastWaypointSource = top.getWaypointSource();
            List<DayWeather> topDays = top.getTimeline() != null ? top.getTimeline().getDays() : List.of();
            boolean anyLiveWeather = topDays.stream().anyMatch(d -> d.isForecastAvailable() && WeatherService.SOURCE_OPENWEATHER.equals(d.getSource()));
            lastWeatherSource = anyLiveWeather ? WeatherService.SOURCE_OPENWEATHER : WeatherService.SOURCE_UNAVAILABLE;
            topDays.stream().map(DayWeather::getFetchedAt).filter(Objects::nonNull).findFirst().ifPresent(ts -> lastTelemetryFetchedAt = ts);
            topDays.stream().map(DayWeather::getDisplayTimestamp).filter(Objects::nonNull).findFirst().ifPresent(ts -> lastTelemetryDisplayTime = ts);
        } else {
            lastWaypointSource = "None";
            lastWeatherSource = WeatherService.SOURCE_UNAVAILABLE;
        }

        return rankedList;
    }

    private CarrierSimulation simulateCarrierMetrics(Carrier c, double distKm, boolean isLocal, boolean fragile, boolean perishable) {
        int days;
        String etaFormula;

        if (isLocal || distKm <= 0) {
            days = "Road".equalsIgnoreCase(c.getMode()) ? 1 : Math.max(2, Math.min(c.getEstimatedDays(), 3));
            etaFormula = String.format(Locale.US, "Model Estimate: %s transit over %.1f km = %d %s (Simulated)", c.getMode(), distKm, days, days == 1 ? "day" : "days");
        } else if ("Air".equalsIgnoreCase(c.getMode())) {
            int rawDays = (int) Math.ceil(distKm / 950.0);
            days = Math.max(1, Math.min(4, Math.max(rawDays, Math.min(2, c.getEstimatedDays()))));
            etaFormula = String.format(Locale.US, "Model Estimate: ceil(%.1f km / 950 km/day air corridor) = %d %s (Simulated)", distKm, days, days == 1 ? "day" : "days");
        } else if ("Rail".equalsIgnoreCase(c.getMode())) {
            int yardDays = c.getEstimatedDays() >= 7 ? 3 : 2;
            days = Math.max(2, (int) Math.round(distKm / 340.0) + yardDays);
            etaFormula = String.format(Locale.US, "Model Estimate: round(%.1f km / 340 km/day rail) + %dd yard turnaround = %d days (Simulated)", distKm, yardDays, days);
        } else if ("Multi".equalsIgnoreCase(c.getMode())) {
            days = Math.max(1, (int) Math.round(distKm / 390.0) + 1);
            etaFormula = String.format(Locale.US, "Model Estimate: round(%.1f km / 390 km/day multimodal) + 1d hub transfer = %d %s (Simulated)", distKm, days, days == 1 ? "day" : "days");
        } else {
            double speed = c.getEstimatedDays() <= 3 ? 475.0 : 410.0;
            int buffer = distKm >= 250.0 ? 1 : 0;
            days = Math.max(1, (int) Math.round(distKm / speed) + buffer);
            etaFormula = String.format(Locale.US, "Model Estimate: round(%.1f km / %.0f km/day road) + %dd dispatch = %d %s (Simulated)", distKm, speed, buffer, days, days == 1 ? "day" : "days");
        }

        double ratePerKm = switch (c.getMode().toLowerCase(Locale.ROOT)) {
            case "air" -> 0.045;
            case "rail" -> 0.010;
            case "multi" -> 0.015;
            default -> 0.018;
        };

        double baseRate = Math.round(c.getCostPerKg() * 100.0) / 100.0;
        double distanceCharge = Math.round((distKm * ratePerKm) * 100.0) / 100.0;
        double subtotal = Math.round((baseRate + distanceCharge) * 100.0) / 100.0;
        double coldMult = (perishable && c.isColdChainCapable()) ? 0.15 : 0.0;
        double fragileMult = fragile ? 0.08 : 0.0;
        double surcharge = Math.round((subtotal * (coldMult + fragileMult)) * 100.0) / 100.0;
        double totalCost = Math.round((subtotal + surcharge) * 100.0) / 100.0;

        String surchargeDesc = surcharge > 0
                ? String.format(Locale.US, " + ₹%.2f handling surcharge", surcharge)
                : "";
        String tariffFormula = String.format(
                Locale.US,
                "Model Estimate: Base ₹%.2f/kg + (%.1f km × ₹%.3f/km = ₹%.2f)%s = ₹%.2f/kg (Simulated)",
                baseRate, distKm, ratePerKm, distanceCharge, surchargeDesc, totalCost
        );

        return new CarrierSimulation(c, days, totalCost, etaFormula, tariffFormula);
    }

    public String getLastRouteInsight() { return lastRouteInsight; }
    public double getLastCorridorDistanceKm() { return lastCorridorDistanceKm; }
    public String getLastWeatherSource() { return lastWeatherSource; }
    public String getLastTelemetryFetchedAt() { return lastTelemetryFetchedAt; }
    public String getLastTelemetryDisplayTime() { return lastTelemetryDisplayTime; }
    public String getLastWaypointSource() { return lastWaypointSource; }
    public List<String> getLastFilteredOutWarnings() { return lastFilteredOutWarnings; }

    private void populateCarrierInsight(RankedCarrier rc, List<DayWeather> timeline, double avgCost, double avgSpeed,
                                        boolean fragileCargo, boolean perishableCargo) {
        List<String> reasons = new ArrayList<>();
        String weatherWarning = null;

        if (timeline != null && !timeline.isEmpty()) {
            for (DayWeather dw : timeline) {
                if (!dw.isForecastAvailable()) continue;
                String cond = dw.getCondition() != null ? dw.getCondition().toLowerCase() : "";
                if (cond.contains("storm") || cond.contains("rain") || cond.contains("drizzle")) {
                    weatherWarning = dw.getCondition() + " expected near " + dw.getCity() + " (Day " + dw.getDay() + ")";
                    break;
                }
                if (perishableCargo && dw.getTemperature() != null && dw.getTemperature() > 35.0) {
                    weatherWarning = "High ambient heat (" + dw.getTemperature() + "°C) at " + dw.getCity() + " (Day " + dw.getDay() + ")";
                    break;
                }
            }
        }

        if (rc.getCostPerKg() <= avgCost * 0.85) {
            reasons.add("Model-simulated tariff below corridor average");
        } else if (rc.getCostPerKg() > avgCost * 1.25) {
            reasons.add("Priority express handling class");
        } else {
            reasons.add("Balanced simulated market rate");
        }

        String dayWord = rc.getEstimatedDays() == 1 ? "day" : "days";
        if (rc.getEstimatedDays() <= Math.max(1, (int) Math.floor(avgSpeed))) {
            reasons.add("Fast simulated transit (" + rc.getEstimatedDays() + " " + dayWord + ")");
        } else {
            reasons.add("Scheduled " + rc.getEstimatedDays() + "-" + dayWord + " surface schedule");
        }

        if (rc.getComplianceWarning() != null) {
            reasons.add(rc.getComplianceWarning());
        } else if (fragileCargo && "Air".equalsIgnoreCase(rc.getMode())) {
            reasons.add("Air transit minimizes road vibration shock");
        } else if (weatherWarning != null) {
            reasons.add(weatherWarning);
        } else {
            reasons.add(String.format(Locale.US, "%.0f%% seeded historical reliability", rc.getReliabilityScore()));
        }

        String insight;
        if (rc.getComplianceWarning() != null) {
            insight = rc.getName() + " (" + rc.getMode() + ") requires caution: " + rc.getComplianceWarning() + ".";
        } else if (weatherWarning != null) {
            insight = rc.getName() + " (" + rc.getMode() + ") estimated at " + rc.getEstimatedDays() + " " + dayWord + "; watch " + weatherWarning + ".";
        } else {
            insight = rc.getName() + " provides " + rc.getMode().toLowerCase(Locale.ROOT) + " transit in an estimated " + rc.getEstimatedDays() + " " + dayWord + " with Grade " + rc.getGrade() + " simulated safety.";
        }

        rc.setAiInsight(insight);
        rc.setAiReasons(reasons);
        rc.setExplanation(rc.getScoreBreakdown());
    }

    private int calculateConfidence(double score, int riskScore, String weatherSummary, RankedCarrier rc) {
        int base = (int) score;
        if (riskScore > 50) base -= 10;
        if (riskScore > 70) base -= 15;
        if (rc.getEstimatedDays() <= 2) base += 5;
        if (rc.getCostPerKg() > 100) base -= 5;
        if (weatherSummary != null) {
            String weather = weatherSummary.toLowerCase();
            if (weather.contains("storm") || weather.contains("rain")) base -= 10;
            if (weather.contains("clear")) base += 5;
        }
        return Math.max(0, Math.min(100, base));
    }

    private record CarrierSimulation(
            Carrier carrier,
            int modeledDays,
            double modeledCostPerKg,
            String etaFormula,
            String tariffFormula
    ) {}
}
