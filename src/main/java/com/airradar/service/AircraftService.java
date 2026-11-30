package com.airradar.service;

import com.airradar.model.Aircraft;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

public class AircraftService {

    private static final String API_URL = "https://api.adsb.lol/v2";

    private static final Path CACHE_FILE = Paths.get(
            System.getProperty("user.home"),
            ".air-radar",
            "aircraft-cache.json"
    );

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public AircraftService() {

        httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(30))
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        objectMapper = new ObjectMapper();
    }

    public CompletableFuture<List<Aircraft>> fetchAircraft(
            double latitude,
            double longitude,
            int radius) {

        if (latitude < -90 || latitude > 90) {
            throw new IllegalArgumentException("Invalid latitude");
        }

        if (longitude < -180 || longitude > 180) {
            throw new IllegalArgumentException("Invalid longitude");
        }

        if (radius < 1 || radius > 250) {
            throw new IllegalArgumentException(
                    "Radius must be between 1 and 250 nautical miles"
            );
        }

        String url = API_URL + "/lat/" + latitude
                + "/lon/" + longitude
                + "/dist/" + radius;

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(45))
                .header("Accept", "application/json")
                .header("User-Agent", "AIR-RADAR/1.0")
                .GET()
                .build();

        CompletableFuture<HttpResponse<String>> requestFuture =
                httpClient.sendAsync(
                        request,
                        HttpResponse.BodyHandlers.ofString()
                );

        return requestFuture.thenApply(response -> {

            int statusCode = response.statusCode();

            if (statusCode == 429) {
                throw new CompletionException(
                        new RuntimeException(
                                "API rate limit reached. Try again later."
                        )
                );
            }

            if (statusCode < 200 || statusCode >= 300) {
                throw new CompletionException(
                        new RuntimeException(
                                "API request failed. HTTP status: "
                                        + statusCode
                        )
                );
            }

            try {

                JsonNode root = objectMapper.readTree(response.body());

                JsonNode aircraftArray = root.get("ac");

                List<Aircraft> aircraftList = new ArrayList<>();

                if (aircraftArray != null && aircraftArray.isArray()) {

                    for (JsonNode aircraftJson : aircraftArray) {

                        Aircraft aircraft = objectMapper.treeToValue(
                                aircraftJson,
                                Aircraft.class
                        );

                        aircraftList.add(aircraft);
                    }
                }

                return aircraftList;

            } catch (IOException e) {

                throw new CompletionException(
                        new RuntimeException(
                                "Could not read aircraft JSON data.",
                                e
                        )
                );
            }
        });
    }

    // Save the latest successful aircraft response to a local JSON file.
    public void saveCache(List<Aircraft> aircraftList) throws IOException {

        Files.createDirectories(CACHE_FILE.getParent());

        objectMapper.writeValue(
                CACHE_FILE.toFile(),
                aircraftList
        );
    }

    // Load the last saved aircraft response when the API is unavailable.
    public List<Aircraft> loadCache() throws IOException {

        if (!Files.exists(CACHE_FILE)) {
            return new ArrayList<>();
        }

        return objectMapper.readValue(
                CACHE_FILE.toFile(),
                new TypeReference<List<Aircraft>>() {
                }
        );
    }
}
