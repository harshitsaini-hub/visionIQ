package com.visioniq.model;

import jakarta.persistence.*;

@Entity
@Table(
        name = "locations",
        indexes = {
                @Index(name = "idx_locations_pincode", columnList = "pincode", unique = true),
                @Index(name = "idx_locations_city_lower", columnList = "city_lower"),
                @Index(name = "idx_locations_rank", columnList = "major_hub, primary_pin, city_lower")
        }
)
public class Location {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "pincode", nullable = false, unique = true, length = 6)
    private String pincode;

    @Column(name = "city", nullable = false, length = 100)
    private String city;

    @Column(name = "city_lower", nullable = false, length = 100)
    private String cityLower;

    @Column(name = "district", nullable = false, length = 100)
    private String district;

    @Column(name = "state", nullable = false, length = 100)
    private String state;

    @Column(name = "lat", nullable = false)
    private double lat;

    @Column(name = "lng", nullable = false)
    private double lng;

    @Column(name = "major_hub", nullable = false)
    private boolean majorHub;

    @Column(name = "primary_pin", nullable = false)
    private boolean primaryPin;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getPincode() { return pincode; }
    public void setPincode(String pincode) { this.pincode = pincode; }

    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }

    public String getCityLower() { return cityLower; }
    public void setCityLower(String cityLower) { this.cityLower = cityLower; }

    public String getDistrict() { return district; }
    public void setDistrict(String district) { this.district = district; }

    public String getState() { return state; }
    public void setState(String state) { this.state = state; }

    public double getLat() { return lat; }
    public void setLat(double lat) { this.lat = lat; }

    public double getLng() { return lng; }
    public void setLng(double lng) { this.lng = lng; }

    public boolean isMajorHub() { return majorHub; }
    public void setMajorHub(boolean majorHub) { this.majorHub = majorHub; }

    public boolean isPrimaryPin() { return primaryPin; }
    public void setPrimaryPin(boolean primaryPin) { this.primaryPin = primaryPin; }
}
