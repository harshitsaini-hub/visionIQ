package com.visioniq.controller;

import com.visioniq.model.Location;
import com.visioniq.repository.LocationRepository;
import com.visioniq.service.CityDataService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Locale;
import java.util.Map;

@Tag(name = "Location Directory API", description = "Real-time prefix search and resolution across All-India cities and PIN codes")
@RestController
@RequestMapping("/api/locations")
@CrossOrigin(origins = "*")
public class LocationController {

    private final LocationRepository locationRepository;
    private final CityDataService cityDataService;

    public LocationController(LocationRepository locationRepository, CityDataService cityDataService) {
        this.locationRepository = locationRepository;
        this.cityDataService = cityDataService;
    }

    public record LocationItem(
            String city,
            String pincode,
            String district,
            String state,
            boolean majorHub,
            boolean primaryPin,
            double lat,
            double lng
    ) {}

    public record LocationSearchResponse(
            String query,
            long totalMatches,
            long totalCatalogCount,
            int statesCount,
            List<LocationItem> results
    ) {}

    @Operation(summary = "Real-time strict prefix search by city/locality name or PIN code prefix")
    @GetMapping("/search")
    public LocationSearchResponse searchLocations(
            @RequestParam(name = "q", defaultValue = "") String query,
            @RequestParam(name = "limit", defaultValue = "50") int limit) {

        int safeLimit = Math.max(1, Math.min(100, limit));
        String cleaned = normalizeSearchQuery(query);
        int statesCount = cityDataService.getStatesCount();

        if (cleaned.isEmpty()) {
            long totalCatalog = locationRepository.count();
            if (totalCatalog <= 0) totalCatalog = cityDataService.getAllLocations().size();
            return new LocationSearchResponse("", 0, totalCatalog, statesCount, List.of());
        }

        boolean digitQuery = cleaned.chars().allMatch(Character::isDigit);
        String prefix = cleaned.toLowerCase(Locale.ROOT);

        long totalCatalog = locationRepository.count();
        if (totalCatalog > 0) {
            Page<Location> page;
            long totalMatches;
            if (digitQuery) {
                page = locationRepository.findByPincodeStartingWithOrderByMajorHubDescPrimaryPinDescPincodeAscCityAsc(
                        prefix, PageRequest.of(0, safeLimit));
                totalMatches = locationRepository.countByPincodeStartingWith(prefix);
            } else {
                page = locationRepository.findByCityLowerStartingWithOrderByMajorHubDescPrimaryPinDescCityAscPincodeAsc(
                        prefix, PageRequest.of(0, safeLimit));
                totalMatches = locationRepository.countByCityLowerStartingWith(prefix);
            }

            List<LocationItem> items = page.getContent().stream()
                    .map(l -> new LocationItem(
                            l.getCity(),
                            l.getPincode(),
                            l.getDistrict(),
                            l.getState(),
                            l.isMajorHub(),
                            l.isPrimaryPin(),
                            l.getLat(),
                            l.getLng()
                    ))
                    .toList();

            return new LocationSearchResponse(cleaned, totalMatches, totalCatalog, statesCount, items);
        }

        CityDataService.PrefixSearchResult fallback = cityDataService.searchPrefix(cleaned, safeLimit);
        List<LocationItem> items = fallback.matches().stream()
                .map(c -> new LocationItem(c.city(), c.pincode(), c.district(), c.state(), c.majorHub(), c.primaryPin(), c.lat(), c.lng()))
                .toList();
        return new LocationSearchResponse(cleaned, fallback.totalMatches(), cityDataService.getAllLocations().size(), statesCount, items);
    }

    @Operation(summary = "Resolve and validate a city name, City (PIN), or 6-digit PIN code")
    @GetMapping("/resolve")
    public LocationItem resolveLocation(
            @RequestParam(name = "q", defaultValue = "") String query,
            @RequestParam(name = "field", defaultValue = "origin") String field) {
        CityDataService.City resolved = cityDataService.resolveStrictLocation(query, field);
        return new LocationItem(
                resolved.city(),
                resolved.pincode(),
                resolved.district(),
                resolved.state(),
                resolved.majorHub(),
                resolved.primaryPin(),
                resolved.lat(),
                resolved.lng()
        );
    }

    @Operation(summary = "Get total counts of indexed Indian PIN codes, major hubs, and states/UTs")
    @GetMapping("/stats")
    public Map<String, Object> getLocationStats() {
        long dbCount = locationRepository.count();
        long majorHubs = dbCount > 0 ? locationRepository.countByMajorHubTrue() : cityDataService.getCorridorHubsCount();
        long totalLocations = dbCount > 0 ? dbCount : cityDataService.getAllLocations().size();
        return Map.of(
                "totalLocations", totalLocations,
                "majorHubs", majorHubs,
                "statesCount", cityDataService.getStatesCount()
        );
    }

    private String normalizeSearchQuery(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        int parenIdx = trimmed.indexOf(" (");
        if (parenIdx > 0 && !trimmed.endsWith(")")) {
            trimmed = trimmed.substring(0, parenIdx).trim();
        }
        return trimmed;
    }
}
