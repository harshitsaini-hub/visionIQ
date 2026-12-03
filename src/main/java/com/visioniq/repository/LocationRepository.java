package com.visioniq.repository;

import com.visioniq.model.Location;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface LocationRepository extends JpaRepository<Location, Long> {

    Optional<Location> findByPincode(String pincode);

    Page<Location> findByCityLowerStartingWithOrderByMajorHubDescPrimaryPinDescCityAscPincodeAsc(
            String cityLowerPrefix, Pageable pageable);

    long countByCityLowerStartingWith(String cityLowerPrefix);

    Page<Location> findByPincodeStartingWithOrderByMajorHubDescPrimaryPinDescPincodeAscCityAsc(
            String pincodePrefix, Pageable pageable);

    long countByPincodeStartingWith(String pincodePrefix);

    long countByMajorHubTrue();
}
