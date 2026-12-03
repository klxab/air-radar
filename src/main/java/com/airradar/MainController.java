package com.airradar;

import com.airradar.model.Aircraft;
import com.airradar.service.AircraftService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.FileChooser;
import javafx.util.Duration;

import netscape.javascript.JSObject;

import java.io.BufferedWriter;
import java.io.File;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.prefs.Preferences;

public class MainController {

    private static final double BUDAPEST_LAT = 47.4979;
    private static final double BUDAPEST_LON = 19.0402;

    private static final int DEFAULT_SEARCH_RADIUS = 50;
    private static final int MIN_SEARCH_RADIUS = 1;
    private static final int MAX_SEARCH_RADIUS = 250;

    private static final int REFRESH_INTERVAL_MINUTES = 5;

    private final AircraftService aircraftService = new AircraftService();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final Preferences preferences =
            Preferences.userNodeForPackage(MainController.class);

    private final Set<String> bookmarkedAircraft = loadBookmarks();

    private final List<Aircraft> allAircraft = new ArrayList<>();

    private ListView<Aircraft> aircraftList;

    private TextField searchField;
    private TextField radiusField;
    private TextField typeFilterField;
    private TextField altitudeFilterField;

    private Label statusLabel;
    private Label aircraftCountLabel;

    private Label callsignLabel;
    private Label registrationLabel;
    private Label typeLabel;
    private Label altitudeLabel;
    private Label speedLabel;
    private Label headingLabel;

    private Button bookmarkButton;

    private WebEngine mapEngine;
    private boolean mapLoaded = false;

    // Keep the JavaScript bridge alive for the lifetime of this controller.
    private final MapBridge mapBridge = new MapBridge();

    private Button refreshButton;

    private CompletableFuture<List<Aircraft>> activeRequest;
    private long requestNumber = 0;

    private Timeline automaticRefresh;

    private final PauseTransition searchDebounce =
            new PauseTransition(Duration.millis(700));

    public Parent createView() {

        BorderPane root = new BorderPane();

        root.setTop(createTopBar());
        root.setLeft(createLeftPanel());
        root.setCenter(createMap());
        root.setRight(createDetailsPanel());

        Platform.runLater(() -> {
            refreshAircraft();
            startAutomaticRefresh();
        });

        return root;
    }

    private Set<String> loadBookmarks() {

        Set<String> saved = new HashSet<>();

        String stored = preferences.get("bookmarks", "");

        if (!stored.isBlank()) {

            for (String id : stored.split(",")) {

                if (!id.isBlank()) {
                    saved.add(id);
                }
            }
        }

        return saved;
    }

    private void saveBookmarks() {

        preferences.put(
                "bookmarks",
                String.join(",", bookmarkedAircraft)
        );
    }

    private HBox createTopBar() {

        Label title = new Label("✈ AIR RADAR");

        statusLabel = new Label("● CONNECTING");
        aircraftCountLabel = new Label("Aircraft: 0");

        HBox bar = new HBox(
                30,
                title,
                statusLabel,
                aircraftCountLabel
        );

        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(15));
        bar.setStyle("-fx-background-color: #1F2937;");

        return bar;
    }

    private VBox createLeftPanel() {

        Label heading = new Label("AIRCRAFT");

        searchField = new TextField();
        searchField.setPromptText("Search callsign...");

        radiusField = new TextField(
                String.valueOf(DEFAULT_SEARCH_RADIUS)
        );
        radiusField.setPromptText("1–250 NM");

        radiusField.setTextFormatter(
                new TextFormatter<String>(change ->
                        change.getControlNewText().matches("\\d*")
                                ? change
                                : null
                )
        );

        Label radiusLabel = new Label("Search radius (NM)");

        typeFilterField = new TextField();
        typeFilterField.setPromptText("Filter by type (e.g. B787)");

        altitudeFilterField = new TextField();
        altitudeFilterField.setPromptText("Minimum altitude (ft)");

        altitudeFilterField.setTextFormatter(
                new TextFormatter<String>(change ->
                        change.getControlNewText().matches("\\d*")
                                ? change
                                : null
                )
        );

        searchField.textProperty().addListener(
                (observable, oldValue, newValue) -> scheduleFiltering()
        );

        typeFilterField.textProperty().addListener(
                (observable, oldValue, newValue) -> scheduleFiltering()
        );

        altitudeFilterField.textProperty().addListener(
                (observable, oldValue, newValue) -> scheduleFiltering()
        );

        searchDebounce.setOnFinished(event -> filterAircraft());

        refreshButton = new Button("Refresh");
        refreshButton.setOnAction(event -> refreshAircraft());

        Button exportCsvButton = new Button("Export CSV");
        exportCsvButton.setOnAction(event -> exportCsv());

        Button exportJsonButton = new Button("Export JSON");
        exportJsonButton.setOnAction(event -> exportJson());

        HBox exportButtons = new HBox(
                8,
                exportCsvButton,
                exportJsonButton
        );

        aircraftList = new ListView<>();

        aircraftList.setPlaceholder(
                new Label("Waiting for aircraft...")
        );

        aircraftList.setCellFactory(list -> new ListCell<>() {

            @Override
            protected void updateItem(Aircraft aircraft, boolean empty) {

                super.updateItem(aircraft, empty);

                if (empty || aircraft == null) {
                    setText(null);
                } else {

                    String callsign = aircraft.getCallsign();

                    if (callsign.isBlank()) {
                        callsign = "Unknown callsign";
                    }

                    String star = bookmarkedAircraft.contains(
                            aircraft.getIcao24()
                    ) ? "★ " : "";

                    setText(
                            star + callsign + "  |  "
                                    + aircraft.getIcao24()
                    );
                }
            }
        });

        // Selecting an aircraft in the list also highlights it on the map.
        aircraftList.getSelectionModel()
                .selectedItemProperty()
                .addListener((observable, oldValue, selected) -> {

                    showAircraftDetails(selected);

                    if (selected == null) {
                        updateMapSelection(null);
                    } else {
                        updateMapSelection(selected.getIcao24());
                    }
                });

        VBox panel = new VBox(
                12,
                heading,
                searchField,
                radiusLabel,
                radiusField,
                new Separator(),
                new Label("FILTERS"),
                typeFilterField,
                altitudeFilterField,
                refreshButton,
                exportButtons,
                new Separator(),
                aircraftList
        );

        panel.setPadding(new Insets(15));
        panel.setPrefWidth(280);
        panel.setStyle("-fx-background-color: #1F2937;");

        return panel;
    }

    private void scheduleFiltering() {

        searchDebounce.stop();
        searchDebounce.playFromStart();
    }

    private StackPane createMap() {

        WebView webView = new WebView();

        mapEngine = webView.getEngine();

        String mapUrl = getClass()
                .getResource("/com/airradar/map.html")
                .toExternalForm();

        mapEngine.getLoadWorker().stateProperty().addListener(
                (observable, oldState, newState) -> {

                    if (newState == Worker.State.SUCCEEDED) {

                        mapLoaded = true;

                        JSObject window = (JSObject)
                                mapEngine.executeScript("window");

                        // Use the permanent bridge reference.
                        window.setMember("javaBridge", mapBridge);

                        updateMap();

                        // Restore the selected aircraft after the map loads.
                        Aircraft selected =
                                aircraftList.getSelectionModel().getSelectedItem();

                        if (selected != null) {
                            updateMapSelection(selected.getIcao24());
                        }
                    }
                }
        );

        mapEngine.load(mapUrl);

        return new StackPane(webView);
    }

    private VBox createDetailsPanel() {

        Label heading = new Label("AIRCRAFT DETAILS");

        callsignLabel = new Label("Callsign: Not selected");
        registrationLabel = new Label("Registration: -");
        typeLabel = new Label("Aircraft type: -");
        altitudeLabel = new Label("Altitude: -");
        speedLabel = new Label("Ground speed: -");
        headingLabel = new Label("Heading: -");

        bookmarkButton = new Button("Bookmark aircraft");
        bookmarkButton.setDisable(true);

        bookmarkButton.setOnAction(event -> toggleBookmark());

        VBox panel = new VBox(
                15,
                heading,
                new Separator(),
                callsignLabel,
                registrationLabel,
                typeLabel,
                altitudeLabel,
                speedLabel,
                headingLabel,
                new Separator(),
                bookmarkButton
        );

        panel.setPadding(new Insets(15));
        panel.setPrefWidth(260);
        panel.setStyle("-fx-background-color: #1F2937;");

        return panel;
    }

    private void toggleBookmark() {

        Aircraft selected =
                aircraftList.getSelectionModel().getSelectedItem();

        if (selected == null || selected.getIcao24() == null) {
            return;
        }

        String aircraftId = selected.getIcao24();

        if (bookmarkedAircraft.contains(aircraftId)) {
            bookmarkedAircraft.remove(aircraftId);
        } else {
            bookmarkedAircraft.add(aircraftId);
        }

        saveBookmarks();

        updateBookmarkButton(selected);
        aircraftList.refresh();
    }

    private void updateBookmarkButton(Aircraft aircraft) {

        if (aircraft == null || aircraft.getIcao24() == null) {

            bookmarkButton.setText("Bookmark aircraft");
            bookmarkButton.setDisable(true);

            return;
        }

        bookmarkButton.setDisable(false);

        if (bookmarkedAircraft.contains(aircraft.getIcao24())) {
            bookmarkButton.setText("Remove bookmark");
        } else {
            bookmarkButton.setText("Bookmark aircraft");
        }
    }

    // Export the currently displayed aircraft to CSV.
    private void exportCsv() {

        List<Aircraft> aircraftToExport =
                new ArrayList<>(aircraftList.getItems());

        if (aircraftToExport.isEmpty()) {
            showExportMessage(
                    "No aircraft to export",
                    "There are no aircraft in the current list."
            );
            return;
        }

        FileChooser fileChooser = new FileChooser();

        fileChooser.setTitle("Export Aircraft to CSV");
        fileChooser.setInitialFileName("air-radar-aircraft.csv");

        fileChooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter(
                        "CSV files", "*.csv"
                )
        );

        File file = fileChooser.showSaveDialog(
                aircraftList.getScene().getWindow()
        );

        if (file == null) {
            return;
        }

        try (BufferedWriter writer = Files.newBufferedWriter(
                file.toPath(),
                StandardCharsets.UTF_8)) {

            writer.write(
                    "ICAO24,Callsign,Registration,Aircraft Type,"
                            + "Latitude,Longitude,Altitude (ft),"
                            + "Ground Speed (knots),Heading (degrees)"
            );

            writer.newLine();

            for (Aircraft aircraft : aircraftToExport) {

                JsonNode altitude = aircraft.getAltitude();

                String altitudeValue = "-";

                if (altitude != null && !altitude.isNull()) {
                    altitudeValue = altitude.asText();
                }

                String[] values = {
                        aircraft.getIcao24(),
                        aircraft.getCallsign(),
                        aircraft.getRegistration(),
                        aircraft.getAircraftType(),
                        aircraft.getLatitude() == null
                                ? null : aircraft.getLatitude().toString(),
                        aircraft.getLongitude() == null
                                ? null : aircraft.getLongitude().toString(),
                        altitudeValue,
                        aircraft.getGroundSpeed() == null
                                ? null : aircraft.getGroundSpeed().toString(),
                        aircraft.getHeading() == null
                                ? null : aircraft.getHeading().toString()
                };

                for (int i = 0; i < values.length; i++) {

                    if (i > 0) {
                        writer.write(",");
                    }

                    writer.write(csvValue(values[i]));
                }

                writer.newLine();
            }

            showExportMessage(
                    "CSV export successful",
                    "Exported " + aircraftToExport.size()
                            + " aircraft successfully."
            );

        } catch (Exception e) {

            showExportMessage(
                    "CSV export failed",
                    e.getMessage()
            );
        }
    }

    // Escape values so commas and quotation marks work in CSV files.
    private String csvValue(String value) {

        if (value == null) {
            return "";
        }

        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    // Export the currently displayed aircraft to JSON.
    private void exportJson() {

        List<Aircraft> aircraftToExport =
                new ArrayList<>(aircraftList.getItems());

        if (aircraftToExport.isEmpty()) {
            showExportMessage(
                    "No aircraft to export",
                    "There are no aircraft in the current list."
            );
            return;
        }

        FileChooser fileChooser = new FileChooser();

        fileChooser.setTitle("Export Aircraft to JSON");
        fileChooser.setInitialFileName("air-radar-aircraft.json");

        fileChooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter(
                        "JSON files", "*.json"
                )
        );

        File file = fileChooser.showSaveDialog(
                aircraftList.getScene().getWindow()
        );

        if (file == null) {
            return;
        }

        try {

            objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValue(file, aircraftToExport);

            showExportMessage(
                    "JSON export successful",
                    "Exported " + aircraftToExport.size()
                            + " aircraft successfully."
            );

        } catch (Exception e) {

            showExportMessage(
                    "JSON export failed",
                    e.getMessage()
            );
        }
    }

    private void showExportMessage(String title, String message) {

        Alert alert = new Alert(Alert.AlertType.INFORMATION);

        alert.setTitle(title);
        alert.setHeaderText(title);
        alert.setContentText(
                message == null ? "An unexpected error occurred." : message
        );

        alert.showAndWait();
    }

    private void startAutomaticRefresh() {

        automaticRefresh = new Timeline(
                new KeyFrame(
                        Duration.minutes(REFRESH_INTERVAL_MINUTES),
                        event -> refreshAircraft()
                )
        );

        automaticRefresh.setCycleCount(Timeline.INDEFINITE);
        automaticRefresh.play();
    }

    private void refreshAircraft() {

        String radiusText = radiusField.getText().trim();

        if (radiusText.isEmpty()) {
            showRadiusError();
            return;
        }

        int searchRadius;

        try {
            searchRadius = Integer.parseInt(radiusText);
        } catch (NumberFormatException e) {
            showRadiusError();
            return;
        }

        if (searchRadius < MIN_SEARCH_RADIUS
                || searchRadius > MAX_SEARCH_RADIUS) {
            showRadiusError();
            return;
        }

        requestNumber++;

        long thisRequest = requestNumber;

        if (activeRequest != null && !activeRequest.isDone()) {
            activeRequest.cancel(true);
        }

        statusLabel.setText("● LOADING");
        refreshButton.setDisable(true);

        activeRequest = aircraftService.fetchAircraft(
                BUDAPEST_LAT,
                BUDAPEST_LON,
                searchRadius
        );

        activeRequest.whenComplete((result, error) -> {

            Platform.runLater(() -> {

                if (thisRequest != requestNumber) {
                    return;
                }

                refreshButton.setDisable(false);

                if (error != null) {

                    showNetworkError(error);
                    loadOfflineCache();

                    return;
                }

                Aircraft selected =
                        aircraftList.getSelectionModel().getSelectedItem();

                String selectedHex =
                        selected == null ? null : selected.getIcao24();

                allAircraft.clear();
                allAircraft.addAll(result);

                aircraftCountLabel.setText(
                        "Aircraft: " + allAircraft.size()
                );

                statusLabel.setText("● CONNECTED");

                filterAircraft();

                // Restore selection only if the aircraft is still in the results.
                boolean selectionRestored = false;

                if (selectedHex != null) {

                    for (Aircraft aircraft : aircraftList.getItems()) {

                        if (selectedHex.equals(aircraft.getIcao24())) {

                            aircraftList.getSelectionModel()
                                    .select(aircraft);

                            selectionRestored = true;
                            break;
                        }
                    }
                }

                if (!selectionRestored) {
                    aircraftList.getSelectionModel().clearSelection();
                }

                // Send the latest complete API result to the map.
                updateMap();

                try {

                    aircraftService.saveCache(allAircraft);

                    System.out.println("Aircraft cache saved.");

                } catch (Exception e) {

                    System.err.println(
                            "Could not save aircraft cache: "
                                    + e.getMessage()
                    );
                }

                System.out.println(
                        "Updated aircraft: " + allAircraft.size()
                );
            });
        });
    }

    private void loadOfflineCache() {

        try {

            List<Aircraft> cachedAircraft =
                    aircraftService.loadCache();

            if (cachedAircraft.isEmpty()) {

                System.out.println(
                        "No saved aircraft cache is available."
                );

                return;
            }

            allAircraft.clear();
            allAircraft.addAll(cachedAircraft);

            aircraftCountLabel.setText(
                    "Aircraft: " + allAircraft.size()
            );

            statusLabel.setText("● OFFLINE CACHE");

            filterAircraft();

            updateMap();

            System.out.println(
                    "Loaded cached aircraft: " + allAircraft.size()
            );

        } catch (Exception e) {

            System.err.println(
                    "Could not load aircraft cache: " + e.getMessage()
            );
        }
    }

    private void showNetworkError(Throwable error) {

        Throwable cause = error;

        while (cause.getCause() != null) {
            cause = cause.getCause();
        }

        String message = cause.getMessage() == null
                ? ""
                : cause.getMessage().toLowerCase();

        String errorName = cause.getClass().getSimpleName();

        if (message.contains("rate limit")
                || message.contains("429")) {

            statusLabel.setText("● RATE LIMIT - TRY LATER");

        } else if (cause instanceof HttpTimeoutException
                || errorName.contains("Timeout")) {

            statusLabel.setText("● TIMEOUT - TRY AGAIN");

        } else if (errorName.contains("ConnectException")
                || errorName.contains("UnknownHost")
                || errorName.contains("UnresolvedAddress")) {

            statusLabel.setText("● OFFLINE - CHECK CONNECTION");

        } else {

            statusLabel.setText("● SERVER ERROR - TRY LATER");
        }

        System.err.println(
                "Aircraft request failed: " + cause.getMessage()
        );
    }

    private void showRadiusError() {

        statusLabel.setText("● INVALID RADIUS");

        System.out.println(
                "Please enter a search radius between 1 and 250 NM."
        );
    }

    private void filterAircraft() {

        if (aircraftList == null) {
            return;
        }

        String callsignSearch = searchField.getText()
                .trim()
                .toLowerCase();

        String typeSearch = typeFilterField.getText()
                .trim()
                .toUpperCase();

        String altitudeText = altitudeFilterField.getText().trim();

        Integer minimumAltitude = null;

        if (!altitudeText.isEmpty()) {

            try {
                minimumAltitude = Integer.parseInt(altitudeText);
            } catch (NumberFormatException e) {
                return;
            }
        }

        final Integer altitudeLimit = minimumAltitude;

        List<Aircraft> filtered = allAircraft.stream()
                .filter(aircraft ->
                        aircraft.getCallsign()
                                .toLowerCase()
                                .contains(callsignSearch)
                )
                .filter(aircraft ->
                        matchesAircraftType(
                                aircraft.getAircraftType(),
                                typeSearch
                        )
                )
                .filter(aircraft -> {

                    if (altitudeLimit == null) {
                        return true;
                    }

                    JsonNode altitude = aircraft.getAltitude();

                    if (altitude == null || !altitude.isNumber()) {
                        return false;
                    }

                    return altitude.asDouble() >= altitudeLimit;
                })
                .toList();

        aircraftList.getItems().setAll(filtered);
    }

    private boolean matchesAircraftType(
            String aircraftType,
            String search) {

        if (search.isEmpty()) {
            return true;
        }

        if (aircraftType == null) {
            return false;
        }

        String actualType = aircraftType.toUpperCase();

        if (search.equals("B787")) {
            return actualType.equals("B788")
                    || actualType.equals("B789")
                    || actualType.equals("B78X");
        }

        return actualType.contains(search);
    }

    private void showAircraftDetails(Aircraft aircraft) {

        if (aircraft == null) {

            callsignLabel.setText("Callsign: Not selected");
            registrationLabel.setText("Registration: -");
            typeLabel.setText("Aircraft type: -");
            altitudeLabel.setText("Altitude: -");
            speedLabel.setText("Ground speed: -");
            headingLabel.setText("Heading: -");

            updateBookmarkButton(null);

            return;
        }

        callsignLabel.setText(
                "Callsign: " + displayText(aircraft.getCallsign())
        );

        registrationLabel.setText(
                "Registration: " + displayText(aircraft.getRegistration())
        );

        typeLabel.setText(
                "Aircraft type: " + displayText(aircraft.getAircraftType())
        );

        altitudeLabel.setText(
                "Altitude: " + formatAltitude(aircraft.getAltitude())
        );

        speedLabel.setText(
                "Ground speed: " + formatNumber(aircraft.getGroundSpeed())
                        + " knots"
        );

        headingLabel.setText(
                "Heading: " + formatNumber(aircraft.getHeading())
                        + " degrees"
        );

        updateBookmarkButton(aircraft);
    }

    // Select an aircraft clicked on the map.
    private void selectAircraftOnMap(String icao24) {

        if (icao24 == null || icao24.isBlank()) {
            return;
        }

        for (Aircraft aircraft : allAircraft) {

            if (icao24.equals(aircraft.getIcao24())) {

                // Clear active filters so the aircraft is visible.
                boolean filtersActive =
                        !searchField.getText().isBlank()
                                || !typeFilterField.getText().isBlank()
                                || !altitudeFilterField.getText().isBlank();

                if (filtersActive) {

                    searchDebounce.stop();

                    searchField.clear();
                    typeFilterField.clear();
                    altitudeFilterField.clear();

                    filterAircraft();
                }

                // Find the aircraft in the current list.
                int index = aircraftList.getItems().indexOf(aircraft);

                if (index >= 0) {

                    // Select it in the left panel.
                    aircraftList.getSelectionModel().clearSelection();
                    aircraftList.getSelectionModel().select(index);
                    aircraftList.scrollTo(index);
                }

                // Update the details panel.
                showAircraftDetails(aircraft);

                // Highlight the clicked aircraft on the map.
                updateMapSelection(icao24);

                break;
            }
        }
    }

    public class MapBridge {

        public void selectAircraft(String icao24) {

            Platform.runLater(() ->
                    selectAircraftOnMap(icao24)
            );
        }
    }

    // Tell the map which aircraft is selected in the JavaFX list.
    private void updateMapSelection(String icao24) {

        if (!mapLoaded || mapEngine == null) {
            return;
        }

        try {

            String aircraftId =
                    objectMapper.writeValueAsString(icao24);

            mapEngine.executeScript(
                    "selectAircraft(" + aircraftId + ")"
            );

        } catch (Exception e) {

            System.err.println(
                    "Could not select aircraft on map: "
                            + e.getMessage()
            );
        }
    }

    private void updateMap() {

        if (!mapLoaded || mapEngine == null) {
            return;
        }

        try {

            List<Map<String, Object>> mapAircraft = new ArrayList<>();

            for (Aircraft aircraft : allAircraft) {

                if (aircraft.getIcao24() == null
                        || aircraft.getLatitude() == null
                        || aircraft.getLongitude() == null) {
                    continue;
                }

                Map<String, Object> plane = new LinkedHashMap<>();

                plane.put("icao24", aircraft.getIcao24());
                plane.put("callsign", aircraft.getCallsign());
                plane.put("lat", aircraft.getLatitude());
                plane.put("lon", aircraft.getLongitude());

                plane.put(
                        "altitude",
                        altitudeForMap(aircraft.getAltitude())
                );

                mapAircraft.add(plane);
            }

            String json = objectMapper.writeValueAsString(mapAircraft);

            mapEngine.executeScript("updateAircraft(" + json + ")");

            // Keep the map highlight synchronized after every refresh.
            Aircraft selected =
                    aircraftList.getSelectionModel().getSelectedItem();

            updateMapSelection(
                    selected == null ? null : selected.getIcao24()
            );

        } catch (Exception e) {

            System.err.println(
                    "Could not update map: " + e.getMessage()
            );
        }
    }

    private Object altitudeForMap(JsonNode altitude) {

        if (altitude == null || altitude.isNull()) {
            return null;
        }

        if (altitude.isTextual()) {
            return altitude.asText();
        }

        if (altitude.isNumber()) {
            return altitude.asDouble() * 0.3048;
        }

        return null;
    }

    private String formatAltitude(JsonNode altitude) {

        if (altitude == null || altitude.isNull()) {
            return "-";
        }

        if (altitude.isTextual()) {
            return altitude.asText();
        }

        if (altitude.isNumber()) {
            return altitude.asText() + " ft";
        }

        return "-";
    }

    private String formatNumber(Double value) {

        return value == null
                ? "-"
                : String.format("%.1f", value);
    }

    private String displayText(String value) {

        return value == null || value.isBlank()
                ? "-"
                : value.trim();
    }
}
