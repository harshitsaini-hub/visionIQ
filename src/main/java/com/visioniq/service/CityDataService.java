package com.visioniq.service;

import com.visioniq.exception.LocationValidationException;
import com.visioniq.util.CategoryResolver;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

@Service
public class CityDataService {

    public record City(
            String city,
            String pincode,
            String state,
            double lat,
            double lng,
            String district,
            boolean majorHub,
            boolean primaryPin
    ) {
        public City(String city, String pincode, String state, double lat, double lng) {
            this(city, pincode, state, lat, lng, city, true, true);
        }
    }

    private record RawHub(String city, String pincode, String state, double lat, double lng) {}

    public record ValidatedRoutePair(City origin, City destination) {}

    public record PrefixSearchResult(List<City> matches, long totalMatches) {}

    private static final Pattern PINCODE_PATTERN = Pattern.compile("^[1-9][0-9]{5}$");
    private static final Pattern CITY_NAME_PATTERN = Pattern.compile("^[A-Za-z][A-Za-z\\s.'&-]{1,80}$");
    private static final Pattern CITY_WITH_PIN_PATTERN = Pattern.compile("^([A-Za-z][A-Za-z0-9\\s.,'&/-]{1,80})\\s*\\(([1-9][0-9]{5})\\)$");

    private static final Map<String, List<String>> BROAD_REGIONS = Map.of(
            "ncr", List.of("Delhi (110001)", "Gurgaon (122001)", "Noida (201301)", "Ghaziabad (201001)", "Faridabad (121001)"),
            "kashmir", List.of("Srinagar (190001)", "Jammu (180001)"),
            "north india", List.of("Delhi (110001)", "Chandigarh (160017)", "Jaipur (302001)", "Lucknow (226001)"),
            "south india", List.of("Bengaluru (560001)", "Chennai (600001)", "Hyderabad (500001)", "Kochi (682001)"),
            "east india", List.of("Kolkata (700001)", "Patna (800001)", "Bhubaneswar (751001)", "Guwahati (781001)"),
            "west india", List.of("Mumbai (400001)", "Ahmedabad (380001)", "Pune (411001)", "Surat (395001)"),
            "central india", List.of("Bhopal (462001)", "Indore (452001)", "Nagpur (440001)", "Raipur (492001)")
    );

    private Map<String, City> cityDb = new HashMap<>();
    private Map<String, City> pincodeDb = new HashMap<>();
    private Map<String, List<City>> stateDb = new HashMap<>();
    private List<City> corridorHubs = new ArrayList<>();
    private List<City> allCities = new ArrayList<>();

    @SuppressWarnings("null")
    @PostConstruct
    public void init() {
        try {
            ObjectMapper mapper = new ObjectMapper();
            InputStream hubsStream = getClass().getResourceAsStream("/cities.json");
            if (hubsStream == null) {
                hubsStream = new ClassPathResource("cities.json").getInputStream();
            }
            List<RawHub> rawHubs = mapper.readValue(hubsStream, new TypeReference<List<RawHub>>() {});
            this.corridorHubs = rawHubs.stream()
                    .map(h -> new City(h.city(), h.pincode(), h.state(), h.lat(), h.lng(), h.city(), true, true))
                    .toList();

            List<City> loaded = loadAllIndiaDirectory();
            if (loaded.isEmpty()) {
                loaded = new ArrayList<>(this.corridorHubs);
            }

            this.allCities = Collections.unmodifiableList(loaded);
            this.cityDb = loaded.stream()
                    .collect(Collectors.toMap(c -> c.city().toLowerCase(Locale.ROOT), Function.identity(), (a, b) -> a));
            this.pincodeDb = loaded.stream()
                    .collect(Collectors.toMap(City::pincode, Function.identity(), (a, b) -> a));

            Map<String, List<City>> states = new HashMap<>();
            for (City c : loaded) {
                if (c.state() != null && !c.state().isBlank()) {
                    states.computeIfAbsent(c.state().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(c);
                }
            }
            this.stateDb = states;
            System.out.println("Loaded " + loaded.size() + " Indian locations (" + this.corridorHubs.size() + " major hubs) into CityDataService");
        } catch (Exception e) {
            System.err.println("Failed to load Indian location registries: " + e.getMessage());
        }
    }

    private List<City> loadAllIndiaDirectory() {
        List<City> rows = new ArrayList<>();
        try (InputStream raw = getClass().getResourceAsStream("/locations.tsv.gz")) {
            InputStream stream = raw != null ? raw : new ClassPathResource("locations.tsv.gz").getInputStream();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(new GZIPInputStream(stream), StandardCharsets.UTF_8))) {
                String line = br.readLine(); // skip header
                while ((line = br.readLine()) != null) {
                    if (line.isBlank()) continue;
                    String[] cols = line.split("\t", -1);
                    if (cols.length < 8) continue;
                    String pin = cols[0].trim();
                    String city = cols[1].trim();
                    String district = cols[2].trim();
                    String state = cols[3].trim();
                    double lat = Double.parseDouble(cols[4]);
                    double lng = Double.parseDouble(cols[5]);
                    boolean majorHub = "1".equals(cols[6].trim());
                    boolean primaryPin = "1".equals(cols[7].trim());
                    rows.add(new City(city, pin, state, lat, lng, district, majorHub, primaryPin));
                }
            }
        } catch (Exception e) {
            System.out.println("[WARN] Fallback to cities.json hubs only: " + e.getMessage());
        }
        return rows;
    }

    public List<City> getAllLocations() {
        return allCities;
    }

    public int getCorridorHubsCount() {
        return corridorHubs.size();
    }

    public int getStatesCount() {
        return stateDb.size();
    }

    public PrefixSearchResult searchPrefix(String rawQuery, int limit) {
        if (rawQuery == null || rawQuery.isBlank() || limit <= 0) {
            return new PrefixSearchResult(List.of(), 0);
        }
        String cleaned = rawQuery.trim();
        boolean digitQuery = cleaned.chars().allMatch(Character::isDigit);
        String prefix = cleaned.toLowerCase(Locale.ROOT);

        List<City> matches = new ArrayList<>(Math.min(limit, 50));
        long count = 0;
        for (City c : allCities) {
            boolean hit = digitQuery
                    ? c.pincode().startsWith(prefix)
                    : c.city().toLowerCase(Locale.ROOT).startsWith(prefix);
            if (hit) {
                count++;
                if (matches.size() < limit) {
                    matches.add(c);
                }
            }
        }
        return new PrefixSearchResult(matches, count);
    }

    public ValidatedRoutePair validateRouteEndpoints(String rawOrigin, String rawDestination) {
        City originCity = resolveStrictLocation(rawOrigin, "origin");
        City destCity = resolveStrictLocation(rawDestination, "destination");

        boolean samePin = originCity.pincode().equals(destCity.pincode());
        boolean samePlace = originCity.city().equalsIgnoreCase(destCity.city())
                && originCity.district().equalsIgnoreCase(destCity.district())
                && originCity.state().equalsIgnoreCase(destCity.state());

        if (samePin || samePlace) {
            throw new LocationValidationException(
                    HttpStatus.BAD_REQUEST,
                    "SAME_ORIGIN_DESTINATION",
                    "destination",
                    "Origin (" + originCity.city() + " " + originCity.pincode() + ") and Destination ("
                            + destCity.city() + " " + destCity.pincode() + ") resolve to the same logistics hub. Please choose two distinct locations.",
                    List.of()
            );
        }

        return new ValidatedRoutePair(originCity, destCity);
    }

    public City resolveStrictLocation(String rawInput, String fieldName) {
        String fieldLabel = "origin".equalsIgnoreCase(fieldName) ? "Source" : "Destination";
        if (rawInput == null || rawInput.trim().isEmpty()) {
            throw new LocationValidationException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_FORMAT",
                    fieldName,
                    fieldLabel + " location cannot be blank.",
                    List.of()
            );
        }

        String trimmed = rawInput.trim();
        Matcher cityPinMatcher = CITY_WITH_PIN_PATTERN.matcher(trimmed);
        if (cityPinMatcher.matches()) {
            String cityPart = cityPinMatcher.group(1).trim();
            String pinPart = cityPinMatcher.group(2).trim();
            City byPin = pincodeDb.get(pinPart);
            if (byPin != null && byPin.city().equalsIgnoreCase(cityPart)) {
                return byPin;
            }
            City byName = cityDb.get(cityPart.toLowerCase(Locale.ROOT));
            if (byName != null && byName.pincode().equals(pinPart)) {
                return byName;
            }
            throw new LocationValidationException(
                    HttpStatus.BAD_REQUEST,
                    "UNKNOWN_LOCATION_ERROR",
                    fieldName,
                    "Unrecognized " + fieldLabel + " entry '" + trimmed + "': city and PIN code do not match our supported Indian logistics directory.",
                    List.of()
            );
        }

        if (PINCODE_PATTERN.matcher(trimmed).matches()) {
            City byPin = pincodeDb.get(trimmed);
            if (byPin != null) {
                return byPin;
            }
            throw new LocationValidationException(
                    HttpStatus.BAD_REQUEST,
                    "UNKNOWN_LOCATION_ERROR",
                    fieldName,
                    "PIN code '" + trimmed + "' is unrecognized or outside our supported Indian PIN directory.",
                    List.of()
            );
        }

        if (!CITY_NAME_PATTERN.matcher(trimmed).matches()) {
            throw new LocationValidationException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_FORMAT",
                    fieldName,
                    "Invalid " + fieldLabel + " format '" + trimmed + "': enter a valid city name (letters/spaces only) or a 6-digit Indian PIN code.",
                    List.of()
            );
        }

        String lower = trimmed.toLowerCase(Locale.ROOT);

        if (cityDb.containsKey(lower)) {
            return cityDb.get(lower);
        }

        if (stateDb.containsKey(lower)) {
            List<String> hubs = stateDb.get(lower).stream()
                    .limit(4)
                    .map(c -> c.city() + " (" + c.pincode() + ")")
                    .toList();
            String sampleStr = String.join(", ", hubs);
            throw new LocationValidationException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "AMBIGUOUS_STATE_WARNING",
                    fieldName,
                    "Ambiguous " + fieldLabel + ": '" + trimmed + "' is a state or broad region. Please specify an exact city hub or PIN code (e.g., " + sampleStr + ").",
                    hubs
            );
        }

        if (BROAD_REGIONS.containsKey(lower)) {
            List<String> hubs = BROAD_REGIONS.get(lower);
            throw new LocationValidationException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "AMBIGUOUS_STATE_WARNING",
                    fieldName,
                    "Ambiguous " + fieldLabel + ": '" + trimmed + "' is a broad region. Please specify a city hub or PIN code (e.g., " + String.join(", ", hubs) + ").",
                    hubs
            );
        }

        throw new LocationValidationException(
                HttpStatus.BAD_REQUEST,
                "UNKNOWN_LOCATION_ERROR",
                fieldName,
                "Unrecognized " + fieldLabel + " location '" + trimmed + "': not found in our supported Indian hub/city/PIN directory.",
                List.of()
        );
    }

    public City findByCityName(String cityName) {
        if (cityName == null || cityName.isBlank()) return null;
        String clean = cityName.replaceAll("\\(.*?\\)", "").trim().toLowerCase(Locale.ROOT);
        if (cityDb.containsKey(clean)) return cityDb.get(clean);
        for (City hub : corridorHubs) {
            String hubKey = hub.city().toLowerCase(Locale.ROOT);
            if (hubKey.contains(clean) || clean.contains(hubKey)) {
                return hub;
            }
        }
        for (Map.Entry<String, City> entry : cityDb.entrySet()) {
            if (entry.getKey().contains(clean) || clean.contains(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    public City findByPincode(String pincode) {
        if (pincode == null || pincode.isBlank()) return null;
        String clean = pincode.trim();
        if (pincodeDb.containsKey(clean)) return pincodeDb.get(clean);
        if (clean.length() >= 2) {
            String prefix = clean.substring(0, 2);
            for (City c : corridorHubs) {
                if (c.pincode().startsWith(prefix)) return c;
            }
        }
        return pincodeDb.getOrDefault("110001", new City("Delhi", "110001", "Delhi", 28.6139, 77.2090));
    }

    public String getPincode(String cityName) {
        City c = findByCityName(cityName);
        return c != null ? c.pincode() : "110001";
    }

    public Map<String, Integer> getCargoModeSuitability(String cargoType) {
        return getCargoModeSuitability(cargoType, null);
    }

    public Map<String, Integer> getCargoModeSuitability(String cargoType, String resolvedCategory) {
        String category = (resolvedCategory != null && !resolvedCategory.isBlank())
                ? resolvedCategory
                : CategoryResolver.resolve(cargoType);
        if (category == null) category = "GENERAL";

        return switch (category) {
            case "E_COMMERCE"  -> Map.of("Air", 90, "Road", 75, "Rail", 55);
            case "COLD_CHAIN"  -> Map.of("Air", 85, "Road", 90, "Rail", 45);
            case "B2B_FREIGHT" -> Map.of("Air", 30, "Road", 90, "Rail", 85);
            case "HOUSEHOLD"   -> Map.of("Air", 20, "Road", 95, "Rail", 50);
            default            -> Map.of("Air", 70, "Road", 80, "Rail", 75);
        };
    }

    public double calculateDistance(City c1, City c2) {
        if (c1 == null || c2 == null) return -1.0;

        double lat1 = Math.toRadians(c1.lat());
        double lon1 = Math.toRadians(c1.lng());
        double lat2 = Math.toRadians(c2.lat());
        double lon2 = Math.toRadians(c2.lng());

        double dlon = lon2 - lon1;
        double dlat = lat2 - lat1;

        double a = Math.pow(Math.sin(dlat / 2), 2)
                 + Math.cos(lat1) * Math.cos(lat2)
                 * Math.pow(Math.sin(dlon / 2), 2);

        double c = 2 * Math.asin(Math.sqrt(a));
        double earthRadiusKm = 6371.0;
        return c * earthRadiusKm;
    }

    private static final Set<String> MAJOR_AIRPORT_HUBS = Set.of(
            "delhi", "mumbai", "bengaluru", "chennai", "hyderabad", "kolkata",
            "ahmedabad", "pune", "jaipur", "lucknow", "kochi", "guwahati",
            "chandigarh", "bhopal", "indore", "nagpur", "patna", "bhubaneswar",
            "visakhapatnam", "coimbatore", "surat", "vadodara", "varanasi",
            "ranchi", "raipur", "amritsar", "srinagar", "jammu", "dehradun",
            "madurai", "tiruchirappalli", "mangaluru", "trivandrum", "kozhikode",
            "vijayawada", "tirupati", "udaipur", "jodhpur", "rajkot", "agra",
            "kanpur", "prayagraj", "gorakhpur", "gwalior", "jabalpur", "nashik",
            "chhatrapati sambhajinagar", "panaji", "siliguri", "imphal",
            "agartala", "hubballi", "belagavi", "gaya", "bilaspur", "mysuru"
    );

    private static final Set<String> NON_TRUNK_RAIL_TOWNS = Set.of(
            "susner", "shimla", "shillong", "aizawl", "kohima", "gangtok", "itanagar"
    );

    private record CorridorCandidate(City city, double proj, double deviationKm) {}

    public boolean isHubEligibleForMode(City c, String mode) {
        if (c == null || c.city() == null) return false;
        String cityLower = c.city().toLowerCase(Locale.ROOT);
        if (mode == null || mode.isBlank()) return true;
        String m = mode.trim().toLowerCase(Locale.ROOT);
        if ("air".equals(m)) {
            return MAJOR_AIRPORT_HUBS.contains(cityLower);
        }
        if ("rail".equals(m)) {
            return !NON_TRUNK_RAIL_TOWNS.contains(cityLower);
        }
        // Road & Multimodal: avoid small micro-town anomalies in intermediate hub picks
        return !"susner".equals(cityLower);
    }

    public List<City> findCandidateHubs(String originPincode, String destPincode, int maxCandidates) {
        return findCandidateHubs(originPincode, destPincode, maxCandidates, "Road");
    }

    public List<City> findCandidateHubs(String originPincode, String destPincode, int maxCandidates, String mode) {
        City origin = findByPincode(originPincode);
        City dest = findByPincode(destPincode);

        if (origin == null) origin = findByPincode("110001");
        if (dest == null) dest = findByPincode("400001");

        double totalDistKm = calculateDistance(origin, dest);
        if (totalDistKm < 40.0 || maxCandidates <= 0) {
            return List.of();
        }

        double padDeg = Math.max(0.8, Math.min(2.0, totalDistKm / 900.0));
        double minLat = Math.min(origin.lat(), dest.lat()) - padDeg;
        double maxLat = Math.max(origin.lat(), dest.lat()) + padDeg;
        double minLng = Math.min(origin.lng(), dest.lng()) - padDeg;
        double maxLng = Math.max(origin.lng(), dest.lng()) + padDeg;

        Set<String> exclude = Set.of(origin.city().toLowerCase(Locale.ROOT), dest.city().toLowerCase(Locale.ROOT));

        double startLat = origin.lat(), startLng = origin.lng();
        double deltaLat = dest.lat() - startLat, deltaLng = dest.lng() - startLng;
        double lineLenSq = deltaLat * deltaLat + deltaLng * deltaLng;

        double maxDevKm = Math.max(130.0, totalDistKm * 0.28);
        List<CorridorCandidate> corridor = collectCorridorCandidates(
                minLat, maxLat, minLng, maxLng, exclude, startLat, startLng, deltaLat, deltaLng, lineLenSq, maxDevKm, mode);

        if (corridor.size() < Math.min(2, maxCandidates)) {
            corridor = collectCorridorCandidates(
                    minLat - 0.8, maxLat + 0.8, minLng - 0.8, maxLng + 0.8, exclude,
                    startLat, startLng, deltaLat, deltaLng, lineLenSq, Math.max(220.0, totalDistKm * 0.45), mode);
        }

        corridor.sort(Comparator.comparingDouble(CorridorCandidate::proj));

        if (corridor.size() <= maxCandidates) {
            return corridor.stream().map(CorridorCandidate::city).collect(Collectors.toList());
        }

        List<CorridorCandidate> selected = new ArrayList<>();
        Set<String> usedCities = new HashSet<>();

        for (int i = 0; i < maxCandidates; i++) {
            double targetProj = 0.08 + ((double) i + 0.5) / (double) maxCandidates * 0.84;
            CorridorCandidate best = null;
            double bestCost = Double.MAX_VALUE;

            for (CorridorCandidate cand : corridor) {
                if (usedCities.contains(cand.city().city().toLowerCase(Locale.ROOT))) continue;
                double projDiff = Math.abs(cand.proj() - targetProj);
                double devFactor = cand.deviationKm() / Math.max(100.0, totalDistKm * 2.5);
                double score = projDiff + devFactor;
                if (score < bestCost) {
                    bestCost = score;
                    best = cand;
                }
            }

            if (best != null) {
                usedCities.add(best.city().city().toLowerCase(Locale.ROOT));
                selected.add(best);
            }
        }

        selected.sort(Comparator.comparingDouble(CorridorCandidate::proj));
        return selected.stream().map(CorridorCandidate::city).collect(Collectors.toList());
    }

    private List<CorridorCandidate> collectCorridorCandidates(
            double minLat, double maxLat, double minLng, double maxLng, Set<String> exclude,
            double startLat, double startLng, double deltaLat, double deltaLng, double lineLenSq, double maxDevKm, String mode) {
        List<CorridorCandidate> corridor = new ArrayList<>();
        for (City c : corridorHubs) {
            if (exclude.contains(c.city().toLowerCase(Locale.ROOT))) continue;
            if (!isHubEligibleForMode(c, mode)) continue;
            if (c.lat() < minLat || c.lat() > maxLat || c.lng() < minLng || c.lng() > maxLng) continue;

            double proj = lineLenSq == 0 ? 0.5
                    : ((c.lat() - startLat) * deltaLat + (c.lng() - startLng) * deltaLng) / lineLenSq;
            if (proj <= 0.05 || proj >= 0.95) continue;

            double projLat = startLat + proj * deltaLat;
            double projLng = startLng + proj * deltaLng;
            double devKm = calculateDistance(c, new City("Proj", "000000", "IN", projLat, projLng));

            if (devKm <= maxDevKm) {
                corridor.add(new CorridorCandidate(c, proj, devKm));
            }
        }
        return corridor;
    }

    public List<City> calculateVectorPath(String originPincode, String destPincode, int totalDays) {
        return calculateVectorPath(originPincode, destPincode, totalDays, "Road");
    }

    public List<City> calculateVectorPath(String originPincode, String destPincode, int totalDays, String mode) {
        List<City> path = new ArrayList<>();
        City originCity = findByPincode(originPincode);
        City destCity = findByPincode(destPincode);

        if (originCity == null) originCity = findByPincode("110001");
        if (destCity == null) destCity = findByPincode("400001");

        path.add(originCity);

        double totalDistKm = calculateDistance(originCity, destCity);
        if (totalDays <= 1 || originCity.city().equalsIgnoreCase(destCity.city())) {
            path.add(destCity);
            return path;
        }

        int intermediateSteps = totalDays - 1;
        Set<String> chosenCities = new HashSet<>();
        chosenCities.add(originCity.city().toLowerCase(Locale.ROOT));
        chosenCities.add(destCity.city().toLowerCase(Locale.ROOT));

        double startLat = originCity.lat();
        double startLng = originCity.lng();
        double endLat = destCity.lat();
        double endLng = destCity.lng();
        double deltaLat = endLat - startLat;
        double deltaLng = endLng - startLng;
        double lineLenSq = deltaLat * deltaLat + deltaLng * deltaLng;
        double maxCorridorDevKm = Math.max(140.0, totalDistKm * 0.30);
        double prevProj = 0.02;

        for (int step = 1; step <= intermediateSteps; step++) {
            double fraction = (double) step / (double) totalDays;
            double targetLat = startLat + fraction * deltaLat;
            double targetLng = startLng + fraction * deltaLng;

            City targetPoint = new City("Target", "000000", "State", targetLat, targetLng);
            City bestCorridorMatch = null;
            double bestCorridorDist = Double.MAX_VALUE;
            double bestCorridorProj = prevProj;

            City fallbackMatch = null;
            double fallbackDist = Double.MAX_VALUE;

            for (City candidate : corridorHubs) {
                if (chosenCities.contains(candidate.city().toLowerCase(Locale.ROOT))) continue;
                if (!isHubEligibleForMode(candidate, mode)) continue;

                double distToTarget = calculateDistance(targetPoint, candidate);
                if (distToTarget < fallbackDist) {
                    fallbackDist = distToTarget;
                    fallbackMatch = candidate;
                }

                double proj = lineLenSq == 0 ? fraction
                        : ((candidate.lat() - startLat) * deltaLat + (candidate.lng() - startLng) * deltaLng) / lineLenSq;
                if (proj <= prevProj || proj >= 0.96) continue;

                double projLat = startLat + proj * deltaLat;
                double projLng = startLng + proj * deltaLng;
                double corridorDev = calculateDistance(candidate, new City("Proj", "000000", "IN", projLat, projLng));

                if (corridorDev <= maxCorridorDevKm && distToTarget < bestCorridorDist) {
                    bestCorridorDist = distToTarget;
                    bestCorridorMatch = candidate;
                    bestCorridorProj = proj;
                }
            }

            City chosen = bestCorridorMatch != null ? bestCorridorMatch : fallbackMatch;
            if (chosen != null) {
                chosenCities.add(chosen.city().toLowerCase(Locale.ROOT));
                if (bestCorridorMatch != null) prevProj = bestCorridorProj;
                path.add(chosen);
            } else {
                path.add(destCity);
            }
        }

        path.add(destCity);
        return path;
    }
}
