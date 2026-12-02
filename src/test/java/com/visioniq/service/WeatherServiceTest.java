package com.visioniq.service;

import com.visioniq.model.DayWeather;
import com.visioniq.model.RouteStop;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class WeatherServiceTest {

    private WeatherService weatherService;

    @BeforeEach
    void setUp() {
        CityDataService cityDataService = new CityDataService();
        cityDataService.init();
        weatherService = new WeatherService(cityDataService);
    }

    @Test
    @DisplayName("Should mark days > 5 as forecast unavailable gracefully")
    void testBeyond5DaysForecast() {
        List<RouteStop> stops = List.of(
                new RouteStop(0, "Delhi", "110001"),
                new RouteStop(6, "Kochi", "682011")
        );

        Map<String, DayWeather> dedupCache = new HashMap<>();
        List<DayWeather> result = weatherService.batchFetchForecasts(stops, dedupCache);

        assertEquals(2, result.size());

        DayWeather day6Weather = result.get(1);
        assertEquals(6, day6Weather.getDay());
        assertFalse(day6Weather.isForecastAvailable());
        assertEquals("Forecast unavailable", day6Weather.getCondition());
        assertTrue(day6Weather.getAdvisory().contains("5 days ahead"));
    }

    @Test
    @DisplayName("Should mark forecast unavailable and avoid fake temperature when API key is missing")
    void testMissingApiKeyDoesNotFabricateWeather() {
        List<RouteStop> stops = List.of(new RouteStop(0, "Delhi", "110001"));
        Map<String, DayWeather> dedupCache = new HashMap<>();

        List<DayWeather> result = weatherService.batchFetchForecasts(stops, dedupCache);

        assertEquals(1, result.size());
        DayWeather dw = result.get(0);
        assertFalse(dw.isForecastAvailable());
        assertNull(dw.getTemperature());
        assertEquals(WeatherService.SOURCE_UNAVAILABLE, dw.getSource());
        assertNotNull(dw.getFetchedAt());
    }

    @Test
    @DisplayName("Should reuse cached weather for duplicate (pincode, day) keys")
    void testWeatherDeduplication() {
        List<RouteStop> stops = List.of(
                new RouteStop(0, "Delhi", "110001"),
                new RouteStop(0, "Delhi Hub", "110001")
        );

        Map<String, DayWeather> dedupCache = new HashMap<>();

        DayWeather prefilled = new DayWeather();
        prefilled.setDay(0);
        prefilled.setDate("2026-07-21");
        prefilled.setCity("Delhi");
        prefilled.setPincode("110001");
        prefilled.setCondition("clear sky");
        prefilled.setTemperature(30.0);
        prefilled.setForecastAvailable(true);
        prefilled.setSource(WeatherService.SOURCE_OPENWEATHER);
        prefilled.setAdvisory("Clear conditions");
        dedupCache.put("110001:0", prefilled);

        List<DayWeather> result = weatherService.batchFetchForecasts(stops, dedupCache);

        assertEquals(2, result.size());
        assertEquals("clear sky", result.get(0).getCondition());
        assertEquals("clear sky", result.get(1).getCondition());
        assertEquals(30.0, result.get(0).getTemperature());
        assertEquals(WeatherService.SOURCE_OPENWEATHER, result.get(0).getSource());
    }
}
