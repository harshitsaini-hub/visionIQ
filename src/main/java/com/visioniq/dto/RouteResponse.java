package com.visioniq.dto;

import com.visioniq.model.RankedCarrier;
import java.util.List;

public class RouteResponse {

    private String origin;
    private String originCity;
    private String originSource;
    private String destination;
    private String destinationCity;
    private String destinationSource;
    private String cargoType;
    private String routeInsight;
    private String timestamp;
    private String status;
    private double corridorDistanceKm;
    private String weatherSource;
    private String telemetryFetchedAt;
    private String telemetryDisplayTime;
    private String waypointSource;
    private String pricingModelNote;
    private List<String> filteredOutWarnings;
    private List<RankedCarrier> carriers;

    public String getOrigin() { return origin; }
    public void setOrigin(String origin) { this.origin = origin; }

    public String getOriginCity() { return originCity; }
    public void setOriginCity(String originCity) { this.originCity = originCity; }

    public String getOriginSource() { return originSource; }
    public void setOriginSource(String originSource) { this.originSource = originSource; }

    public String getDestination() { return destination; }
    public void setDestination(String destination) { this.destination = destination; }

    public String getDestinationCity() { return destinationCity; }
    public void setDestinationCity(String destinationCity) { this.destinationCity = destinationCity; }

    public String getDestinationSource() { return destinationSource; }
    public void setDestinationSource(String destinationSource) { this.destinationSource = destinationSource; }

    public String getCargoType() { return cargoType; }
    public void setCargoType(String cargoType) { this.cargoType = cargoType; }

    public String getRouteInsight() { return routeInsight; }
    public void setRouteInsight(String routeInsight) { this.routeInsight = routeInsight; }

    public String getTimestamp() { return timestamp; }
    public void setTimestamp(String timestamp) { this.timestamp = timestamp; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public double getCorridorDistanceKm() { return corridorDistanceKm; }
    public void setCorridorDistanceKm(double corridorDistanceKm) { this.corridorDistanceKm = corridorDistanceKm; }

    public String getWeatherSource() { return weatherSource; }
    public void setWeatherSource(String weatherSource) { this.weatherSource = weatherSource; }

    public String getTelemetryFetchedAt() { return telemetryFetchedAt; }
    public void setTelemetryFetchedAt(String telemetryFetchedAt) { this.telemetryFetchedAt = telemetryFetchedAt; }

    public String getTelemetryDisplayTime() { return telemetryDisplayTime; }
    public void setTelemetryDisplayTime(String telemetryDisplayTime) { this.telemetryDisplayTime = telemetryDisplayTime; }

    public String getWaypointSource() { return waypointSource; }
    public void setWaypointSource(String waypointSource) { this.waypointSource = waypointSource; }

    public String getPricingModelNote() { return pricingModelNote; }
    public void setPricingModelNote(String pricingModelNote) { this.pricingModelNote = pricingModelNote; }

    public List<String> getFilteredOutWarnings() { return filteredOutWarnings; }
    public void setFilteredOutWarnings(List<String> filteredOutWarnings) { this.filteredOutWarnings = filteredOutWarnings; }

    public List<RankedCarrier> getCarriers() { return carriers; }
    public void setCarriers(List<RankedCarrier> carriers) { this.carriers = carriers; }
}
