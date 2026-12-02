package com.visioniq.service;

import com.visioniq.model.DayWeather;
import com.visioniq.model.RouteStop;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class WeatherService {

    private static final String FORECAST_URL = "https://api.openweathermap.org/data/2.5/forecast";
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DISPLAY_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'IST'");
    private static final ZoneId IST_ZONE = ZoneId.of("Asia/Kolkata");

    public static final String SOURCE_OPENWEATHER = "OpenWeather API";
    public static final String SOURCE_HORIZON_EXCEEDED = "OpenWeather Range Exceeded (>5 days)";
    public static final String SOURCE_UNAVAILABLE = "Telemetry Unavailable (API Offline)";

    @Value("${visioniq.weather.api-key:}")
    private String weatherApiKey;

    @Value("${visioniq.weather.country-code:IN}")
    private String weatherCountryCode;

    private final RestTemplate restTemplate;
    private final CityDataService cityDataService;
    private final Map<String, String> locationNameCache = new ConcurrentHashMap<>();

    public WeatherService(CityDataService cityDataService) {
        this.cityDataService = cityDataService;
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(4000);
        factory.setReadTimeout(6000);
        this.restTemplate = new RestTemplate(factory);
    }

    public String buildWeatherSummary(String originPincode, String destPincode) {
        String originWeather = getCurrentWeather(originPincode);
        String destWeather = getCurrentWeather(destPincode);
        return "Origin weather: " + originWeather + "; Destination weather: " + destWeather;
    }

    private String getCurrentWeather(String locationCode) {
        if (weatherApiKey == null || weatherApiKey.isBlank() || locationCode == null || locationCode.isBlank()) {
            return "Telemetry unavailable (API key unconfigured)";
        }
        try {
            String cc = resolveCountryCode();
            String url = "https://api.openweathermap.org/data/2.5/weather?zip=" + locationCode + "," + cc
                    + "&appid=" + weatherApiKey + "&units=metric";

            @SuppressWarnings("unchecked")
            Map<String, Object> resp = restTemplate.getForObject(url, Map.class);
            if (resp != null && resp.containsKey("main") && resp.containsKey("weather")) {
                return parseWeatherMap(resp);
            }
        } catch (Exception ignored) {
        }

        CityDataService.City info = cityDataService.findByPincode(locationCode);
        String resolvedCity = info != null ? info.city() : "Delhi";
        try {
            String cc = resolveCountryCode();
            String url = "https://api.openweathermap.org/data/2.5/weather?q=" + resolvedCity + "," + cc
                    + "&appid=" + weatherApiKey + "&units=metric";

            @SuppressWarnings("unchecked")
            Map<String, Object> resp = restTemplate.getForObject(url, Map.class);
            if (resp != null && resp.containsKey("main") && resp.containsKey("weather")) {
                return parseWeatherMap(resp);
            }
        } catch (Exception e) {
            System.out.println("[WARN] Weather fetch failed for " + locationCode + " / " + resolvedCity);
        }

        return "Live weather telemetry unavailable";
    }

    @SuppressWarnings("unchecked")
    private String parseWeatherMap(Map<String, Object> resp) {
        Map<String, Object> main = (Map<String, Object>) resp.get("main");
        List<Map<String, Object>> weatherList = (List<Map<String, Object>>) resp.get("weather");
        if (main == null || weatherList == null || weatherList.isEmpty()) return "Live weather telemetry unavailable";

        double temp = main.get("temp") instanceof Number ? ((Number) main.get("temp")).doubleValue() : 0.0;
        double roundedTemp = Math.round(temp * 10.0) / 10.0;
        return weatherList.get(0).get("description") + ", " + roundedTemp + "°C (OpenWeather API)";
    }

    public List<DayWeather> batchFetchForecasts(List<RouteStop> stops, Map<String, DayWeather> deduped) {
        List<DayWeather> result = new ArrayList<>();
        LocalDate today = LocalDate.now(IST_ZONE);
        OffsetDateTime nowIst = OffsetDateTime.now(IST_ZONE);
        String nowIso = nowIst.toString();
        String nowDisplay = nowIst.format(DISPLAY_FMT);

        Map<String, List<Map<String, Object>>> forecastCache = new ConcurrentHashMap<>();

        for (RouteStop stop : stops) {
            int stopDay = stop.getDay();
            String displayCity = cleanCityName(stop.getCity(), stop.getPincode());

            CityDataService.City cityInfo = cityDataService.findByCityName(displayCity);
            if (cityInfo == null) cityInfo = cityDataService.findByPincode(stop.getPincode());

            String distinctPincode = (stop.getPincode() != null && !stop.getPincode().isBlank())
                    ? stop.getPincode().trim()
                    : (cityInfo != null ? cityInfo.pincode() : "110001");

            String cacheKey = distinctPincode + ":" + stopDay;

            if (deduped.containsKey(cacheKey)) {
                DayWeather cached = deduped.get(cacheKey);
                DayWeather dw = new DayWeather();
                dw.setDay(stopDay);
                dw.setDate(cached.getDate());
                dw.setCity(displayCity);
                dw.setPincode(distinctPincode);
                dw.setCondition(cached.getCondition());
                dw.setTemperature(cached.getTemperature());
                dw.setHumidity(cached.getHumidity());
                dw.setAdvisory(cached.getAdvisory());
                dw.setForecastAvailable(cached.isForecastAvailable());
                dw.setSource(cached.getSource() != null ? cached.getSource() : SOURCE_OPENWEATHER);
                dw.setFetchedAt(cached.getFetchedAt() != null ? cached.getFetchedAt() : nowIso);
                dw.setDisplayTimestamp(cached.getDisplayTimestamp() != null ? cached.getDisplayTimestamp() : nowDisplay);
                result.add(dw);
                continue;
            }

            LocalDate targetDate = today.plusDays(stopDay);
            DayWeather dw = new DayWeather();
            dw.setDay(stopDay);
            dw.setDate(targetDate.format(DATE_FMT));
            dw.setCity(displayCity);
            dw.setPincode(distinctPincode);
            dw.setFetchedAt(nowIso);
            dw.setDisplayTimestamp(nowDisplay);

            if (stopDay > 5) {
                dw.setForecastAvailable(false);
                dw.setSource(SOURCE_HORIZON_EXCEEDED);
                dw.setCondition("Forecast unavailable");
                dw.setAdvisory("Weather forecast is only available up to 5 days ahead.");
                result.add(dw);
                deduped.put(cacheKey, dw);
                continue;
            }

            String locationKey = distinctPincode;
            if (!forecastCache.containsKey(locationKey)) {
                List<Map<String, Object>> forecast = fetchForecastByPincode(distinctPincode);
                if (forecast == null) {
                    forecast = fetchForecastByCity(displayCity);
                }
                if (forecast != null) {
                    forecastCache.put(locationKey, forecast);
                }
            }

            List<Map<String, Object>> forecastList = forecastCache.get(locationKey);

            if (forecastList == null || forecastList.isEmpty()) {
                CityDataService.City fallbackInfo = cityDataService.findByPincode(distinctPincode);
                String resolvedCity = fallbackInfo != null ? fallbackInfo.city() : displayCity;
                forecastList = fetchForecastByCity(resolvedCity);
                if (forecastList != null) {
                    forecastCache.put(locationKey, forecastList);
                    dw.setCity(resolvedCity);
                }
            }

            if (forecastList == null || forecastList.isEmpty()) {
                dw.setForecastAvailable(false);
                dw.setSource(SOURCE_UNAVAILABLE);
                dw.setCondition("Live feed unavailable");
                dw.setTemperature(null);
                dw.setHumidity(null);
                dw.setAdvisory("OpenWeather API feed unavailable for this location; verify corridor conditions manually before dispatch.");
                result.add(dw);
                deduped.put(cacheKey, dw);
                continue;
            }

            String targetStr = targetDate.format(DATE_FMT);
            Map<String, Object> bestMatch = null;
            for (Map<String, Object> entry : forecastList) {
                String dtTxt = (String) entry.get("dt_txt");
                if (dtTxt != null && dtTxt.startsWith(targetStr)) {
                    if (dtTxt.contains("12:00:00")) {
                        bestMatch = entry;
                        break;
                    }
                    if (bestMatch == null) {
                        bestMatch = entry;
                    }
                }
            }

            if (bestMatch != null) {
                fillDayWeather(dw, bestMatch, nowIso, nowDisplay);
            } else {
                fillDayWeather(dw, forecastList.get(0), nowIso, nowDisplay);
            }

            result.add(dw);
            deduped.put(cacheKey, dw);
        }

        return result;
    }

    private String cleanCityName(String city, String pincode) {
        if (city == null || city.isBlank() || city.toLowerCase().contains("transit hub") || city.toLowerCase().contains("origin") || city.toLowerCase().contains("destination")) {
            CityDataService.City info = cityDataService.findByPincode(pincode);
            return info != null ? info.city() : "Delhi";
        }
        return city.replaceAll("\\(.*?\\)", "").trim();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> fetchForecastByPincode(String pincode) {
        if (weatherApiKey == null || weatherApiKey.isBlank() || pincode == null || pincode.isBlank()) return null;
        try {
            String cc = resolveCountryCode();
            String url = FORECAST_URL + "?zip=" + pincode + "," + cc
                    + "&appid=" + weatherApiKey + "&units=metric";

            Map<String, Object> resp = restTemplate.getForObject(url, Map.class);
            if (resp == null || !resp.containsKey("list")) return null;

            if (resp.containsKey("city") && resp.get("city") instanceof Map<?, ?> cityMap) {
                Object nameObj = cityMap.get("name");
                if (nameObj != null && !nameObj.toString().isBlank() && !nameObj.toString().equalsIgnoreCase("Globe")) {
                    locationNameCache.put(pincode, nameObj.toString().trim());
                }
            }

            return (List<Map<String, Object>>) resp.get("list");
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> fetchForecastByCity(String cityName) {
        if (weatherApiKey == null || weatherApiKey.isBlank() || cityName == null || cityName.isBlank()) return null;
        try {
            String cleanCity = cityName.replaceAll("\\(.*?\\)", "").trim();
            String cc = resolveCountryCode();
            String url = FORECAST_URL + "?q=" + cleanCity + "," + cc
                    + "&appid=" + weatherApiKey + "&units=metric";

            Map<String, Object> resp = restTemplate.getForObject(url, Map.class);
            if (resp == null || !resp.containsKey("list")) return null;
            return (List<Map<String, Object>>) resp.get("list");
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private void fillDayWeather(DayWeather dw, Map<String, Object> entry, String fetchedAtIso, String displayTs) {
        try {
            Map<String, Object> main = (Map<String, Object>) entry.get("main");
            List<Map<String, Object>> weatherList = (List<Map<String, Object>>) entry.get("weather");

            if (main == null || weatherList == null || weatherList.isEmpty()) {
                dw.setForecastAvailable(false);
                dw.setSource(SOURCE_UNAVAILABLE);
                dw.setCondition("Telemetry parse incomplete");
                return;
            }

            Object temp = main.get("temp");
            if (temp instanceof Number) {
                double rawTemp = ((Number) temp).doubleValue();
                dw.setTemperature(Math.round(rawTemp * 10.0) / 10.0);
            }
            Object hum = main.get("humidity");
            if (hum instanceof Number) dw.setHumidity(((Number) hum).intValue());

            dw.setCondition(String.valueOf(weatherList.get(0).get("description")));
            dw.setForecastAvailable(true);
            dw.setSource(SOURCE_OPENWEATHER);
            dw.setFetchedAt(fetchedAtIso);
            dw.setDisplayTimestamp(displayTs);
            dw.setAdvisory(generateAdvisory(dw));
        } catch (Exception e) {
            dw.setForecastAvailable(false);
            dw.setSource(SOURCE_UNAVAILABLE);
            dw.setCondition("Live feed unavailable");
            dw.setAdvisory("OpenWeather payload could not be parsed cleanly.");
        }
    }

    private String resolveCountryCode() {
        return (weatherCountryCode == null || weatherCountryCode.isBlank()) ? "IN" : weatherCountryCode.trim().toUpperCase(Locale.ROOT);
    }

    private String generateAdvisory(DayWeather dw) {
        if (dw.getCondition() == null) return "No special precautions needed.";
        String cond = dw.getCondition().toLowerCase();
        Double temp = dw.getTemperature();
        Integer hum = dw.getHumidity();

        List<String> advisories = new ArrayList<>();

        if (cond.contains("rain") || cond.contains("drizzle") || cond.contains("thunderstorm")) {
            advisories.add("Rain expected — ensure waterproof packaging");
        }
        if (cond.contains("storm") || cond.contains("thunderstorm")) {
            advisories.add("Severe weather may cause delays");
        }
        if (temp != null && temp > 38) {
            advisories.add("Extreme heat — avoid heat-sensitive cargo exposure");
        }
        if (temp != null && temp < 5) {
            advisories.add("Cold conditions — protect freeze-sensitive goods");
        }
        if (hum != null && hum > 85) {
            advisories.add("High humidity — use moisture-resistant packaging");
        }

        return advisories.isEmpty() ? "Clear conditions — no special precautions needed" : String.join(". ", advisories);
    }
}
