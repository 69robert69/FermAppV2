# Architecture

## Overview

```text
Mobile app (Kotlin, Compose Multiplatform: Android and iOS)
  Offline cache + outbox on the phone, query cache, on-phone copilot
        │ HTTPS REST + Socket.IO
        ▼
Spring Boot API in Kotlin (stateless instances) ──── Redis: cache, locks, Socket.IO
        │                         └─── Jobs: progress, alerts, reminders
        ▼
PostgreSQL (JPA + Flyway)

External services: Open-Meteo, OpenWeatherMap, SoilGrids, NASA POWER,
Copernicus Sentinel-2, Claude API (server), Gemini (optional, copilot wording)
Sensors: MQTT, REST, WebSocket ──► the same ingestion point
```

The agronomic rules live in the `shared` Kotlin Multiplatform module (`ro.fermapp.domain`, used by the phone) and in `com.fermapp.api.domain` (Kotlin, used by the server). Both give the same areas, work capacity, rotation and ETA, so estimates stay identical online and offline; a change to a rule is made in both.

## Main decisions

| Decision | Reason |
|---|---|
| Kotlin on the phone and on the server | One language for the whole product; the domain rules read the same on both sides |
| Compose Multiplatform for the app | One code base for Android and iOS, with native maps on each |
| PostgreSQL in Docker | Runs the same locally and in the cloud, with no vendor lock-in |
| GeoJSON geometry in a JSON column | Enough for the current features. PostGIS is added when spatial queries appear |
| Active farm in the token, with membership in several farms | An agronomist consultant can work for several clients |
| Idempotency keys for changes | A resent offline operation is not duplicated |
| Progress calculated from time | Field work and irrigation stay correct after the server or the phone restarts |
| No invented data | Unconfigured services return a clear status |

## Backend structure

```text
apps/api/                          Kotlin and Java 21, Spring Boot 3.5, Maven (mvnw)
├── Dockerfile, pom.xml, MIGRATION.md
└── src/
    ├── main/resources/
    │   ├── application.yml        configuration from environment variables
    │   ├── db/migration/          Flyway migrations V1..V5
    │   └── fonts/                 DejaVu Sans for PDF reports
    ├── main/kotlin/com/fermapp/api/
    │   ├── common/                errors, envelope, rate limits, idempotency, cache, HTTP, storage
    │   ├── domain/                agronomic rules
    │   ├── persistence/           JPA entities and Spring Data repositories
    │   ├── integrations/          Open-Meteo, OpenWeatherMap, SoilGrids, NASA POWER, Sentinel, Claude, push
    │   └── modules/               auth, team, dashboard, parcels, plans, crops, machines, work, tasks,
    │                              irrigation, weather, soil, satellite, intelligence, costs,
    │                              economics, reports, ai, iot, notifications, map
    ├── main/java/com/fermapp/api/ (still Java)
    │   ├── config/                security, JSON, web pipeline, OpenAPI, WebSocket
    │   ├── security/              JWT (Spring Security, Nimbus HS256), roles, bcrypt
    │   ├── realtime/              Socket.IO v4 protocol over Spring WebSocket, farm rooms, /iot
    │   ├── jobs/                  progress, reminders, alerts, soil retry, cleanup
    │   └── seed/                  demo data (SEED_DEMO_DATA=true)
    └── test/                      domain, security, JSON, web-layer and contract tests;
                                   DevLocal.kt starts the local database and the server
```

## Mobile app structure

```text
composeApp/src/
├── commonMain/kotlin/ro/fermapp/app/
│   ├── App.kt              entry point: theme, session, loading screen, tabs
│   ├── data/               REST client (Ktor), query cache, offline store and outbox, session,
│   │                       live updates (Socket.IO), models; copilot/ repository, store, Gemini
│   ├── di/                 AppContainer: services and ViewModels wired by hand
│   ├── navigation/         routes, tabs, Navigator, the navigation graph
│   ├── platform/           what Android and iOS provide: maps, files, location, secure storage
│   └── presentation/
│       ├── screens/        Dashboard, Map, Work, To Do, Calendar, Irrigation, Reports, AI,
│       │                   parcel detail, editor and wizard, machines, catalog, satellite, settings
│       ├── features/       parcel intelligence, plans, tillage, economics, weather, charts
│       ├── components/     text, panels, fields, run cards, formatting
│       ├── copilot/        the on-phone copilot (MVVM: CopilotViewModel + StateFlow)
│       ├── radial/         the parcel action wheel on the map and its sheets
│       ├── loading/        the growing-plant loading screen
│       └── theme/          colours, spacing, text styles
├── androidMain/            Google Maps, OkHttp, encrypted preferences, file picker
└── iosMain/                MapKit, NSURLSession, Keychain, document picker
shared/src/commonMain/kotlin/ro/fermapp/domain/   the domain layer and the copilot engine
iosApp/                                           the SwiftUI host
```

## Module coverage

| # | Module | Server | Mobile |
|---|---|---|---|
| 1 | Parcels and map | `modules/parcels` | `MapScreen`, `ParcelEditorScreen`, the action wheel |
| 2 | Crop history | `modules/crops` | Parcel, Crops tab |
| 3 | Rotation engine | `domain/rotation` | Parcel, Rotation tab |
| 4 | Machines | `modules/machines` | `MachinesScreen` |
| 5 | Work | `modules/work` | `WorkScreen` |
| 6 | To Do | `modules/tasks` | `TasksScreen` |
| 7 | Irrigation | `modules/irrigation` | `IrrigationScreen` |
| 8 | Open-Meteo | `integrations/OpenMeteoClient` | Parcel, Weather tab |
| 9 | OpenWeatherMap and alerts | `modules/weather` | Dashboard, notifications |
| 10 | Soil analysis | `modules/soil` | Parcel, Soil tab |
| 11 | Crop recommendations | `domain/crops` | Parcel, Rotation tab |
| 12 | NASA POWER | `integrations/NasaPowerClient` | Recommendations and the `/climate`, `/development` API |
| 13 | Work windows | `domain/weather` | Parcel, Work windows tab |
| 14 | Water requirement | `domain/crops` | Parcel, Water tab |
| 15 | Satellite and NDVI | `modules/satellite` | Parcel, Satellite tab, colours on the map |
| 16 | Costs | `modules/costs` | Parcel, Costs tab |
| 17 | PDF and Excel reports | `modules/reports` | `ReportsScreen` |
| 18 | AI assistant and copilot | `modules/ai` | AI tab: the copilot on the phone and the server's parcel assistant |
| 19 | IoT | `modules/iot` | API only, ready for integration |

## Roles and permissions

| Action | Administrator | Farm Manager | Agronomist Consultant | Machine Operator |
|---|:--:|:--:|:--:|:--:|
| Views parcels, weather, soil, satellite | ✓ | ✓ | ✓ | ✓ |
| Creates, edits, archives parcels | ✓ | ✓ | | |
| Manages machines and sensors | ✓ | ✓ | | |
| Fills in the crop history | ✓ | ✓ | ✓ | |
| Creates tasks | ✓ | ✓ | ✓ | |
| Changes task status | ✓ | ✓ | ✓ | Own tasks only |
| Starts operations | ✓ | ✓ | | For themselves only |
| Controls operations | ✓ | ✓ | | Own operations only |
| Starts and controls irrigation | ✓ | ✓ | | ✓ |
| Views costs | ✓ | ✓ | ✓ | |
| Edits costs | ✓ | ✓ | | |
| Manages the team | ✓ | | | |

## Security

- Passwords are stored with bcrypt, and refresh tokens only as hashes.
- Refresh tokens are rotated, and reusing one revokes the whole session.
- Every query is restricted to the farm in the token.
- Rate limits protect authentication, the AI assistant and IoT ingestion.
- Imports have size limits and are checked before extraction.
- Sensor keys are shown only once and stored only as hashes.
- Revoking access to a farm becomes complete when the access token expires, within 15 minutes at most.
