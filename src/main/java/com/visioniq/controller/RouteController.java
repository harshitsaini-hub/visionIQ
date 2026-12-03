package com.visioniq.controller;

import com.visioniq.dto.RouteRequest;
import com.visioniq.dto.RouteResponse;
import com.visioniq.model.RankedCarrier;
import com.visioniq.service.CarrierService;
import com.visioniq.service.CityDataService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

@Tag(name = "Route API", description = "Analyze logistics routes")
@RestController
@RequestMapping("/api/route")
@CrossOrigin(origins = "*")
public class RouteController {

    private final CarrierService carrierService;
    private final CityDataService cityDataService;

    public RouteController(CarrierService carrierService, CityDataService cityDataService) {
        this.carrierService = carrierService;
        this.cityDataService = cityDataService;
    }

    @Operation(summary = "Analyze route and get ranked carriers")
    @PostMapping("/analyze")
    public RouteResponse analyzeRoute(@Valid @RequestBody RouteRequest request) {

        CityDataService.ValidatedRoutePair validatedEndpoints =
                cityDataService.validateRouteEndpoints(request.getOrigin(), request.getDestination());

        String resolvedOriginPin = validatedEndpoints.origin().pincode();
        String resolvedDestPin = validatedEndpoints.destination().pincode();
        String effectiveCargoType = request.getEffectiveCargoType();

        List<RankedCarrier> ranked = carrierService.getRankedCarriers(
                resolvedOriginPin,
                resolvedDestPin,
                effectiveCargoType,
                request.getPriority(),
                request.isFragile() != null && request.isFragile(),
                request.isPerishable() != null && request.isPerishable()
        );

        RouteResponse response = new RouteResponse();
        response.setOrigin(resolvedOriginPin);
        response.setOriginCity(validatedEndpoints.origin().city());
        response.setOriginSource(validatedEndpoints.origin().majorHub()
                ? "All-India Location DB (Major Freight Hub)"
                : "All-India Location DB (" + validatedEndpoints.origin().district() + ", " + validatedEndpoints.origin().state() + ")");
        response.setDestination(resolvedDestPin);
        response.setDestinationCity(validatedEndpoints.destination().city());
        response.setDestinationSource(validatedEndpoints.destination().majorHub()
                ? "All-India Location DB (Major Freight Hub)"
                : "All-India Location DB (" + validatedEndpoints.destination().district() + ", " + validatedEndpoints.destination().state() + ")");
        response.setCargoType(effectiveCargoType);
        response.setRouteInsight(carrierService.getLastRouteInsight());
        response.setStatus("SUCCESS");
        response.setTimestamp(OffsetDateTime.now(ZoneId.of("Asia/Kolkata")).toString());
        response.setCorridorDistanceKm(carrierService.getLastCorridorDistanceKm());
        response.setWeatherSource(carrierService.getLastWeatherSource());
        response.setTelemetryFetchedAt(carrierService.getLastTelemetryFetchedAt());
        response.setTelemetryDisplayTime(carrierService.getLastTelemetryDisplayTime());
        response.setWaypointSource(carrierService.getLastWaypointSource());
        response.setPricingModelNote("Tariffs, ETAs, reliability indexes, and grades are deterministic model estimates derived from Haversine corridor distance and seeded mode slabs — not live carrier quotes.");
        response.setFilteredOutWarnings(carrierService.getLastFilteredOutWarnings());
        response.setCarriers(ranked);

        return response;
    }
}
