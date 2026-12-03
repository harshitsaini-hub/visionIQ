package com.visioniq.service;

import com.visioniq.repository.LocationRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.PreparedStatement;
import java.util.List;
import java.util.Locale;

/**
 * Seeds the H2 `locations` SQL table once at startup from the classpath
 * All-India postal directory loaded by CityDataService using JDBC batch inserts.
 */
@Component
public class LocationDatabaseInitializer implements ApplicationRunner {

    private static final String INSERT_SQL =
            "INSERT INTO locations (pincode, city, city_lower, district, state, lat, lng, major_hub, primary_pin) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";

    private final LocationRepository locationRepository;
    private final CityDataService cityDataService;
    private final JdbcTemplate jdbcTemplate;

    public LocationDatabaseInitializer(LocationRepository locationRepository,
                                       CityDataService cityDataService,
                                       JdbcTemplate jdbcTemplate) {
        this.locationRepository = locationRepository;
        this.cityDataService = cityDataService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (locationRepository.count() > 0) {
            return;
        }
        List<CityDataService.City> allLocations = cityDataService.getAllLocations();
        if (allLocations.isEmpty()) {
            return;
        }

        long startNs = System.nanoTime();
        jdbcTemplate.batchUpdate(
                INSERT_SQL,
                allLocations,
                1000,
                (PreparedStatement ps, CityDataService.City loc) -> {
                    ps.setString(1, loc.pincode());
                    ps.setString(2, loc.city());
                    ps.setString(3, loc.city().toLowerCase(Locale.ROOT));
                    ps.setString(4, loc.district());
                    ps.setString(5, loc.state());
                    ps.setDouble(6, loc.lat());
                    ps.setDouble(7, loc.lng());
                    ps.setBoolean(8, loc.majorHub());
                    ps.setBoolean(9, loc.primaryPin());
                }
        );
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000;
        System.out.println("Seeded " + allLocations.size() + " Indian locations into H2 `locations` table in " + elapsedMs + " ms");
    }
}
