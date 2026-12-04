package com.visioniq.service;

import com.visioniq.model.RouteStop;
import com.visioniq.util.JsonUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
public class RouteEstimationService {

    public record RouteEstimationOutcome(List<RouteStop> stops, String source, String fetchedAt) {}

    private static final ZoneId IST_ZONE = ZoneId.of("Asia/Kolkata");
    private final GeminiService geminiService;
    private final CityDataService cityDataService;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<String, RouteEstimationOutcome> estimationCache = new ConcurrentHashMap<>();

    public RouteEstimationService(GeminiService geminiService, CityDataService cityDataService) {
        this.geminiService = geminiService;
        this.cityDataService = cityDataService;
    }

    public List<RouteStop> estimateRouteStops(String originPincode, String destPincode, String mode, int estimatedDays) {
        return estimateRouteWithProvenance(originPincode, destPincode, mode, estimatedDays).stops();
    }

    @SuppressWarnings("null")
    public RouteEstimationOutcome estimateRouteWithProvenance(String originPincode, String destPincode, String mode, int estimatedDays) {
        String safeOrigin = (originPincode == null) ? "110001" : originPincode.trim();
        String safeDest = (destPincode == null) ? "400001" : destPincode.trim();
        String safeMode = (mode == null) ? "Road" : mode.trim();
        String timestamp = OffsetDateTime.now(IST_ZONE).toString();

        CityDataService.City originInfo = cityDataService.findByPincode(safeOrigin);
        CityDataService.City destInfo = cityDataService.findByPincode(safeDest);

        String originCityName = originInfo != null ? originInfo.city() : "Origin";
        String destCityName = destInfo != null ? destInfo.city() : "Destination";

        if (estimatedDays <= 0) {
            return new RouteEstimationOutcome(
                    List.of(new RouteStop(0, originCityName, safeOrigin)),
                    "Direct Local Dispatch",
                    timestamp
            );
        }

        String cacheKey = safeOrigin + ":" + safeDest + ":" + safeMode + ":" + estimatedDays;
        if (estimationCache.containsKey(cacheKey)) {
            return estimationCache.get(cacheKey);
        }

        List<RouteStop> stops = new ArrayList<>();

        double straightDistKm = cityDataService.calculateDistance(originInfo, destInfo);
        if (safeOrigin.equals(safeDest) || (straightDistKm >= 0 && straightDistKm < 45.0)) {
            int metroEndDay = Math.max(1, estimatedDays);
            stops.add(new RouteStop(0, originCityName, safeOrigin));
            stops.add(new RouteStop(metroEndDay, destCityName, safeDest));
            RouteEstimationOutcome localOutcome = new RouteEstimationOutcome(
                    stops,
                    "Direct Metro Dispatch (<45 km Haversine)",
                    timestamp
            );
            estimationCache.put(cacheKey, localOutcome);
            return localOutcome;
        }

        List<CityDataService.City> candidateHubs = cityDataService.findCandidateHubs(safeOrigin, safeDest, 6, safeMode);

        String candidateStr = candidateHubs.isEmpty()
                ? "Direct Origin-to-Destination Corridor"
                : candidateHubs.stream()
                        .map(c -> c.city() + " (Pincode: " + c.pincode() + ")")
                        .collect(Collectors.joining(", "));

        boolean isAirMode = "air".equalsIgnoreCase(safeMode);
        String modeGuidance = switch (safeMode.toLowerCase()) {
            case "air" -> "Aviation air-cargo corridor. Intermediate transit stops MUST ONLY be cities with operational major commercial/cargo airports (e.g., Delhi, Mumbai, Bengaluru, Chennai, Hyderabad, Kolkata, Ahmedabad, Pune, Jaipur, Lucknow, Nagpur, Bhopal, Indore, Chandigarh, Patna, Bhubaneswar, Guwahati, Kochi, Visakhapatnam). NEVER pick non-airport cities (such as Haridwar, Susner, Mathura, Jhansi, Sagar, or Satna) for air transshipment.";
            case "rail" -> "Indian Railways freight corridor / Dedicated Freight Corridor (DFC) & CONCOR ICDs. Intermediate stops MUST be realistic major railway junctions and freight yards along the rail path connecting origin and destination PINs.";
            case "multi" -> "Multimodal Freight Corridor linking major highway logistics parks, dry ports, and rail/air gateways between origin and destination PINs.";
            default -> "Major Indian National Highway logistics corridors (NH-44, NH-48, NH-27, NH-16, Golden Quadrilateral) and regional industrial freight parks.";
        };

        String modeStrictRule = isAirMode
                ? "6. AIR TRANSIT REALISM: Every intermediate city (Day 1 to N-1) MUST possess a real operational commercial/cargo airport; prefer direct origin->destination or 1 major regional airport hub rather than adding non-airport towns."
                : "6. SURFACE/RAIL REALISM: Intermediate cities (Day 1 to N-1) MUST be realistic major freight junctions, logistics parks, or national highway hubs on the corridor—no tiny towns or backward detours.";

        String prompt = """
                You are an Indian logistics route predictor and freight corridor expert.
                Estimate realistic day-by-day transit stops for a shipment.
                Origin: %s (Pincode: %s)
                Destination: %s (Pincode: %s)
                Mode of Transport: %s (%s)
                Total Transit Days: %d

                Geographically validated corridor hubs between origin and destination: [%s].

                RULES:
                1. Return ONLY a valid JSON array of objects. No markdown, no commentary outside JSON.
                2. Each object must have:
                   - "day": integer (0 to %d)
                   - "city": string (Major City Name ONLY)
                   - "pincode": string (6-digit Indian pincode)
                3. Day 0 MUST be %s (Pincode: %s).
                4. Day %d MUST be %s (Pincode: %s).
                5. For intermediate days (Day 1 to %d), select and sequence logically from the validated corridor hubs in forward geographical order. Never pick cities off the route corridor.
                %s
                """.formatted(
                originCityName, safeOrigin, destCityName, safeDest, safeMode, modeGuidance, estimatedDays,
                candidateStr,
                estimatedDays,
                originCityName, safeOrigin,
                estimatedDays, destCityName, safeDest,
                Math.max(1, estimatedDays - 1),
                modeStrictRule
        );

        String aiResponseRaw = geminiService.callGemini(prompt);
        String providerLabel = geminiService.getActiveProviderLabel();
        String sourceLabel = ((providerLabel != null && !providerLabel.isBlank()) ? providerLabel : "AI") + " Corridor Sequencer";

        if (aiResponseRaw != null && !aiResponseRaw.isBlank()) {
            try {
                String cleanJson = JsonUtil.extractJson(aiResponseRaw);
                if (cleanJson != null && !cleanJson.isBlank()) {
                    JsonNode root = objectMapper.readTree(cleanJson);
                    JsonNode arrayNode = extractArrayNode(root);

                    if (arrayNode != null && arrayNode.isArray()) {
                        for (JsonNode item : arrayNode) {
                            int day = item.has("day") ? item.get("day").asInt(stops.size()) : stops.size();
                            day = Math.max(0, Math.min(estimatedDays, day));
                            String cityRaw = item.has("city") ? item.get("city").asText("Transit Hub") : "Transit Hub";
                            String cleanCity = cityRaw.replaceAll("\\(.*?\\)", "").trim();
                            String pincodeRaw = item.has("pincode") ? item.get("pincode").asText() : "";

                            CityDataService.City matchedCity = cityDataService.findByCityName(cleanCity);
                            boolean isIntermediate = day > 0 && day < estimatedDays;
                            if (isAirMode && isIntermediate && (matchedCity == null || !cityDataService.isHubEligibleForMode(matchedCity, "Air"))) {
                                continue;
                            }
                            String finalCity = matchedCity != null ? matchedCity.city() : cleanCity;
                            String pincode = (pincodeRaw != null && pincodeRaw.trim().matches("^[1-9][0-9]{5}$"))
                                    ? pincodeRaw.trim()
                                    : (matchedCity != null ? matchedCity.pincode() : safeOrigin);

                            stops.add(new RouteStop(day, finalCity, pincode));
                        }
                    }
                }
            } catch (Exception e) {
                System.out.println("[WARN] AI route estimation JSON parse failed: " + e.getMessage());
            }
        }

        if (!stops.isEmpty()) {
            stops.sort(Comparator.comparingInt(RouteStop::getDay));
            stops.set(0, new RouteStop(0, originCityName, safeOrigin));
            if (stops.size() >= 2) {
                RouteStop last = stops.get(stops.size() - 1);
                stops.set(stops.size() - 1, new RouteStop(Math.max(last.getDay(), estimatedDays), destCityName, safeDest));
            }
        }

        boolean allowDirectAir = isAirMode && candidateHubs.isEmpty();
        boolean needsFallback = stops.isEmpty() || stops.size() < 2 || (!allowDirectAir && estimatedDays >= 2 && stops.size() < 3);
        if (needsFallback) {
            stops = generateVectorPathStops(safeOrigin, safeDest, estimatedDays, safeMode);
            sourceLabel = "Deterministic Vector Projection (cities.json Haversine)";
        }

        stops = normalizeStopsToEta(stops, originCityName, safeOrigin, destCityName, safeDest, estimatedDays);
        RouteEstimationOutcome outcome = new RouteEstimationOutcome(stops, sourceLabel, timestamp);
        estimationCache.put(cacheKey, outcome);
        return outcome;
    }

    private List<RouteStop> normalizeStopsToEta(
            List<RouteStop> rawStops,
            String originCity,
            String originPin,
            String destCity,
            String destPin,
            int estimatedDays) {
        if (estimatedDays <= 0) {
            return List.of(new RouteStop(0, originCity, originPin));
        }

        List<RouteStop> sorted = new ArrayList<>(rawStops);
        sorted.sort(Comparator.comparingInt(RouteStop::getDay));

        int maxIntermediate = Math.max(0, estimatedDays - 1);
        List<RouteStop> intermediates = new ArrayList<>();
        Set<String> seenCities = new HashSet<>();
        seenCities.add(originCity.toLowerCase());
        seenCities.add(destCity.toLowerCase());

        for (RouteStop stop : sorted) {
            if (intermediates.size() >= maxIntermediate) break;
            if (stop.getCity() == null || stop.getCity().isBlank()) continue;
            String key = stop.getCity().trim().toLowerCase();
            if (seenCities.contains(key)) continue;
            seenCities.add(key);
            intermediates.add(stop);
        }

        List<RouteStop> normalized = new ArrayList<>();
        normalized.add(new RouteStop(0, originCity, originPin));

        int prevDay = 0;
        for (int i = 0; i < intermediates.size(); i++) {
            int remainingNeeded = intermediates.size() - i;
            int maxAllowedDay = estimatedDays - remainingNeeded;
            int idealDay = (int) Math.round(((double) (i + 1) * estimatedDays) / (intermediates.size() + 1));
            int assignedDay = Math.max(prevDay + 1, Math.min(maxAllowedDay, idealDay));
            RouteStop mid = intermediates.get(i);
            normalized.add(new RouteStop(assignedDay, mid.getCity(), mid.getPincode()));
            prevDay = assignedDay;
        }

        normalized.add(new RouteStop(estimatedDays, destCity, destPin));
        return normalized;
    }

    private JsonNode extractArrayNode(JsonNode root) {
        if (root.isArray()) return root;
        if (!root.isObject()) return null;

        for (String key : List.of("stops", "route", "itinerary", "timeline", "transit_stops", "days", "transitStops")) {
            if (root.has(key) && root.get(key).isArray()) {
                return root.get(key);
            }
        }
        var fields = root.elements();
        while (fields.hasNext()) {
            JsonNode field = fields.next();
            if (field.isArray()) return field;
        }
        return null;
    }

    private List<RouteStop> generateVectorPathStops(String origin, String dest, int days, String mode) {
        List<RouteStop> fallback = new ArrayList<>();
        List<CityDataService.City> vectorPath = cityDataService.calculateVectorPath(origin, dest, days, mode);

        for (int d = 0; d < vectorPath.size(); d++) {
            CityDataService.City info = vectorPath.get(d);
            fallback.add(new RouteStop(d, info.city(), info.pincode()));
        }

        return fallback;
    }
}
