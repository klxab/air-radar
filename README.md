# AIR RADAR — Live Aircraft Monitoring System

AIR RADAR is a Java desktop application built with JavaFX. It retrieves live ADS-B aircraft position data for the Budapest area and displays aircraft on an interactive map, with a searchable aircraft list and a details panel.

## Features

- Live aircraft data from the public [ADSB.lol API](https://api.adsb.lol/).
- Interactive map using [Leaflet](https://leafletjs.com/) and OpenStreetMap tiles.
- Search aircraft by callsign.
- Filter by aircraft type and minimum altitude.
- Select an aircraft from the list or map and view its available details.
- Search-radius setting from 1 to 250 nautical miles.
- Automatic data refresh every five minutes, plus manual refresh.
- Asynchronous HTTP requests, request cancellation, and protection against outdated responses.
- Connection and error status messages, including rate-limit and timeout handling.
- Aircraft bookmarks saved locally using Java Preferences.
- Local JSON cache for viewing the last successfully retrieved aircraft data when the API is unavailable.
- Export the currently displayed aircraft list to CSV or JSON.

## Application layout

- **Top bar:** application title, connection status, and aircraft count.
- **Left panel:** callsign search, search radius, aircraft-type and minimum-altitude filters, refresh, export buttons, and aircraft list.
- **Map:** aircraft positions and selectable aircraft markers.
- **Right panel:** details for the selected aircraft and bookmark control.

The initial search center is Budapest (47.4979, 19.0402), with a default radius of 50 nautical miles. The radius can be changed in the application.

## Requirements

- Windows (the current Maven configuration includes the Windows JavaFX `jdk-jsobject` dependency).
- JDK 27.
- Apache Maven 3.9 or later.
- Internet connection for live ADS-B data, Leaflet resources, and OpenStreetMap map tiles.

No ADSB.lol API key is required for the public endpoint used by this project.

## Run the application

Open a terminal in the project root (the directory containing `pom.xml`) and run:

```powershell
mvn javafx:run
```

Maven downloads the required dependencies and launches the JavaFX application.

To compile the project:

```powershell
mvn clean compile
```

## Configuration

The current application defaults are defined in `src/main/java/com/airradar/MainController.java`:

| Setting | Default | Description |
|---|---:|---|
| Search center latitude | `47.4979` | Budapest latitude |
| Search center longitude | `19.0402` | Budapest longitude |
| Default search radius | `50` NM | Initial search radius |
| Minimum search radius | `1` NM | Smallest accepted radius |
| Maximum search radius | `250` NM | Largest accepted radius |
| Automatic refresh interval | `5` minutes | Time between automatic API requests |

To change the default center or automatic refresh interval, edit the corresponding constants in `MainController.java`. The search radius can also be changed directly in the application.

## Data source and map

Aircraft data is requested from the ADSB.lol endpoint:

```
https://api.adsb.lol/v2/lat/{latitude}/lon/{longitude}/dist/{radius}
```

The application uses aircraft position and identification fields returned by the API. Aircraft information can be incomplete because the availability of individual fields depends on the received ADS-B data. AIR RADAR does not invent flight origins or destinations.

The map uses Leaflet 1.9.4 and map tiles from OpenStreetMap. Map tiles and the Leaflet library are loaded from the internet, so the map itself requires an internet connection even when cached aircraft data is available.

## Local data

- **Aircraft cache:** `~/.air-radar/aircraft-cache.json` (on Windows, under the current user's home directory).
- **Bookmarks:** stored locally using Java Preferences.

The cache contains the most recent successfully retrieved aircraft data. It is not a historical flight database.

## Project structure

```
air-radar/
├── pom.xml
├── .gitignore
└── src/
    └── main/
        ├── java/
        │   └── com/airradar/
        │       ├── AirRadarApp.java
        │       ├── MainController.java
        │       ├── model/
        │       │   └── Aircraft.java
        │       └── service/
        │           └── AircraftService.java
        └── resources/
            └── com/airradar/
                ├── main.css
                └── map.html
```

## Main technologies

- Java 27
- JavaFX 27.0.1 (Controls and WebView)
- Maven
- Jackson Databind 2.23.0 for JSON processing
- Java `HttpClient` for asynchronous API requests
- Leaflet 1.9.4
- OpenStreetMap

## Notes

- Live aircraft availability depends on ADS-B coverage and the public API.
- API rate limits and network conditions may affect live updates.
- The application refreshes automatically every five minutes; use the manual Refresh button when needed.
- The project is currently configured for Windows because of the platform-specific JavaFX module dependency in `pom.xml`.
