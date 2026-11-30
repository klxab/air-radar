package com.airradar.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

@JsonIgnoreProperties(ignoreUnknown = true)
public class Aircraft {

    @JsonProperty("hex")
    private String icao24;

    @JsonProperty("flight")
    private String callsign;

    @JsonProperty("lat")
    private Double latitude;

    @JsonProperty("lon")
    private Double longitude;

    @JsonProperty("alt_baro")
    private JsonNode altitude;

    @JsonProperty("gs")
    private Double groundSpeed;

    @JsonProperty("track")
    private Double heading;

    @JsonProperty("r")
    private String registration;

    @JsonProperty("t")
    private String aircraftType;

    public Aircraft() {
    }

    public String getIcao24() {
        return icao24;
    }

    public String getCallsign() {
        return callsign == null ? "" : callsign.trim();
    }

    public Double getLatitude() {
        return latitude;
    }

    public Double getLongitude() {
        return longitude;
    }

    public JsonNode getAltitude() {
        return altitude;
    }

    public Double getGroundSpeed() {
        return groundSpeed;
    }

    public Double getHeading() {
        return heading;
    }

    public String getRegistration() {
        return registration;
    }

    public String getAircraftType() {
        return aircraftType;
    }
}
