# visionIQ
### AI-Powered Multi-Modal Freight Intelligence & Logistics Decision-Support Platform
**Final Year (4th Year) Major Project • B.Tech Computer Science & Engineering**

[![Java](https://img.shields.io/badge/Java-17%20%2F%2024-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.4.4-6DB33F?style=for-the-badge&logo=spring-boot&logoColor=white)](https://spring.io/projects/spring-boot)
[![GroqCloud](https://img.shields.io/badge/GroqCloud_LPU-Hybrid_AI-F55036?style=for-the-badge)](https://console.groq.com/)
[![OpenWeather](https://img.shields.io/badge/OpenWeather-5--Day_Forecast-EB6E4B?style=for-the-badge)](https://openweathermap.org/forecast5)
[![Status](https://img.shields.io/badge/Tests-36%2F36_Passing-brightgreen?style=for-the-badge)](https://github.com/harshitsaini-hub/visionIQ)

---

## Executive Summary

**visionIQ** is a multi-modal Indian domestic freight decision-support platform built on **Spring Boot 3.4.4**, **Java 17+** (verified on **Oracle JDK 24** and **Temurin JRE 21**), an embedded **H2 SQL** registry (`19,238` Indian PIN codes + `23` freight carriers), **OpenWeatherMap v2.5** telemetry, and **GroqCloud LPU** inference (`openai/gpt-oss-20b` primary with `qwen/qwen3.8-27b` / `openai/gpt-oss-120b` auto-retries, optional Gemini fallback, and a zero-latency deterministic vector failover).

Rather than letting an unconstrained LLM guess Indian geography or invent carrier rates, visionIQ isolates all numerical calculations, hub validation, and tariff modeling inside deterministic Java services while bounding AI reasoning strictly to semantic cargo classification, mode-realistic corridor sequencing over pre-filtered hubs, and natural-language weather risk advisories.

---

## System Architecture & Hybrid AI Pipeline

```
                       [ Client Browser / REST Call ]
                         (Smooth Real-Time Prefix UI)
                                     │
                 GET /api/locations/search?q=Bho (or 462*)
                 POST /api/route/analyze
                                     │
                                     ▼
                    [ Spring Boot 3.4 REST Controllers ]
                 Strict Two-Tier Input Validation Gate
          (Regex + 19,238 PIN DB + State/Region Ambiguity 422 / 400)
                                     │
                      ┌──────────────┴──────────────┐
                      ▼                             ▼
       [ Mode-Aware Haversine Funnel ]     [ 37-Rule CategoryResolver ]
      (103 Hubs → ≤6 Corridor Nodes)      (Unmapped Text → GroqCloud AI)
                      │                             │
                      └──────────────┬──────────────┘
                                     ▼
                [ RouteEstimationService (ConcurrentHashMap) ]
       (Mode-Constrained Groq Sequencer ⇄ Vector Failover + ETA Day Sync)
                                     │
                      ┌──────────────┴──────────────┐
                      ▼                             ▼
       [ OpenWeatherMap v2.5 API ]        [ H2 Carrier DB (23 Rows) ]
       (5-Day Forecast + IST Sync)        (Road, Multi, Air, Rail + Cold Chain)
                      │                             │
                      └──────────────┬──────────────┘
                                     ▼
                     [ Multi-Criteria ScoringEngine ]
         (Weighted Sum − Hazard RiskPenalty → Risk Index & Grade A–F)
                                     │
                                     ▼
           [ Dossier Audit UI & Synced A4 Print Waybill Manifest ]
             (Carriage by Road Act 2007 & CGST Rule 138 e-Way Bill)
```

### Deterministic vs. Cognitive Separation

| System Component | Technology | Responsibility |
| :--- | :--- | :--- |
| **API & Validation Gate** | Java 17+, Spring Boot 3.4.4, Jakarta Validation | Strict regex + two-tier location validation (`400` / `422`), OpenAPI docs, `GlobalExceptionHandler` |
| **All-India Location Registry** | H2 `locations` Table (`19,238` unique PINs, `35` States/UTs) via `locations.tsv.gz` | Indexed `/api/locations/search` prefix lookup (`B` → `Bh` → `Bho`, `462*`), `/resolve`, `/stats`, plus `103` major freight corridor hubs |
| **Carrier Registry & Simulation** | H2 In-Memory SQL (`2.3.232`), JPA/Hibernate | `23` active seeded carriers (`Road: 14`, `Multi: 4`, `Air: 3`, `Rail: 2`; `7` cold-chain operators) + paisa-exact tariff/ETA formulas |
| **Meteorological Telemetry** | OpenWeatherMap REST v2.5 (`units=metric`) | Deduplicated per `(pincode, day)` up to `5` days ahead with explicit IST fetch timestamps & honest offline states |
| **Cognitive Reasoning** | GroqCloud LPU (`openai/gpt-oss-20b` + active fallbacks; optional Gemini failover) | Unmapped freeform cargo resolution, mode-realistic corridor sequencing, and weather risk trade-off insights |
| **UI & Statutory Manifest** | HTML5 / CSS3 (`@media print`) / Vanilla ES6 | Smooth prefix dropdown (`↑↓` / `Enter` / highlight), `OpenWeather API` vs `Model-Simulated` badges, mode filters (`Air/Rail/Road/Multi`), A4 print waybill (`beforeprint` synced) |

---

## Core Engineering Capabilities

### 1. All-India Location Database & Smooth Real-Time Autocomplete
- **Startup Batch Seeding (`LocationDatabaseInitializer`):** Loads [`locations.tsv.gz`](src/main/resources/locations.tsv.gz) (`19,238` GeoNames-derived Indian PIN codes across `35` States/UTs merged with the `103` major hubs in `cities.json`) into the indexed H2 `locations` SQL table using 1,000-row JDBC batch inserts in `< 1 s`.
- **Progressive Strict Prefix UI (`shipment.html` / `shipment.css`):** Filters dynamically on every keystroke (`B` → `Bh` → `Bho` or PIN prefixes like `462`) via `/api/locations/search` with major hubs ranked ahead of district GPOs and local sub-offices, GPU-composited fade/slide transitions, JS prefix cache (`AbortController`), matched-prefix highlights, and full keyboard navigation (`ArrowUp`/`ArrowDown`/`Enter`/`Escape`).
- **Pre-Flight Location Validation Gate:** Validates `origin` and `destination` against `RouteRequest` patterns, `/api/locations/resolve`, and `CityDataService.validateRouteEndpoints` — rejecting malformed syntax or unknown locations (`HTTP 400`) and blocking broad states/regions (`Uttarakhand`, `NCR`) with clickable hub chips (`HTTP 422`).

### 2. Mode-Realistic Corridor Funnel & ETA Timeline Sync
- **Mode-Aware Spatial Funnel (`CityDataService`):** Filters intermediate corridor candidates (`<= 6` nodes) from the `103` freight hubs (`< 40 km` skipped; `< 45 km` metro short-circuit in `RouteEstimationService`). Under `Air`, both candidate hubs and deterministic `calculateVectorPath` failover exclude non-airport towns (e.g., Haridwar, Susner, Mathura), restricting intermediate transshipment solely to operational commercial/cargo airports (`MAJOR_AIRPORT_HUBS`).
- **Mode-Constrained Sequencing & ETA Compression (`RouteEstimationService`):** GroqCloud corridor prompts enforce airport-only stops for `Air`, major railway junctions/DFC/CONCOR nodes for `Rail`, and NH freight corridors for `Road`/`Multi`, paired with a post-parse Java intermediate airport check and `normalizeStopsToEta()` so every carrier timeline compresses strictly onto `Day 0` through `estimatedDays` (`Day N`) with aligned forecast dates.

### 3. Cold-Chain Domain Realism & Provenance Audit Trail
- Every metric exposes explicit provenance badges (`OpenWeather API` with IST fetch timestamp vs. `Model-Simulated Tariff & ETA`) across `results.html` and `details.html`.
- `CarrierService.simulateCarrierMetrics()` formats corridor distances to exact `0.1 km` precision (`%.1f km`) and rounds each tariff component cleanly at `₹0.01` so `Base + DistanceCharge + HandlingSurcharge` equals the displayed simulated tariff without any rounding drift.
- Under `FASTEST` priority with perishable cargo, non-refrigerated carriers and `Rail` transits exceeding `3` days (`>72h`) are excluded with explicit filter banners; under `BALANCED`/`CHEAPEST`, unrefrigerated or `>4`-day rail options carry a `COLD-CHAIN SPOILAGE RISK` alert.

### 4. Multi-Criteria Scoring Engine & Transparent `RiskPenalty`
`ScoringEngine.evaluateWithBreakdown()` scores each carrier on a bounded `0–100` scale (and derives `Vulnerability Risk Index = 100 - Score` plus letter grades `A` [`>=80`], `B` [`>=65`], `C` [`>=50`], `D` [`>=35`], `F` [`<35`]):

$$\text{Score} = \max\Big(0, \min\big(100,\; w_c S_{\text{cost}} + w_s S_{\text{speed}} + 0.20\,R + 0.20\,M - P_{\text{risk}}\big)\Big)$$

- **Priority Weights $(w_c, w_s)$:** `BALANCED` = `(0.30, 0.30)`, `FASTEST` = `(0.10, 0.50)`, `CHEAPEST` = `(0.50, 0.10)`.
- **Auditable Weighted Summation:** Formula derivations show exact `0.01`-rounded weighted contributions directly (`Cost(10%): wC + Speed(50%): wS + Reliability(20%): wR + Mode(20%): wM - RiskPenalty(...) = Score/100`) so every term sums directly at a glance.
- **Self-Explanatory `RiskPenalty` Provenance:** Hazard deductions apply for fragile non-Air vibration, perishable transit delays/cold-chain deficits, and live corridor weather hazards (`rain`/`storm`/`>35°C`). When `RiskPenalty = 0.00`, `CarrierService` explicitly explains why alongside the carrier's Vulnerability Risk Index (`RiskPenalty(0.00, VRI ≤ 30)` or `RiskPenalty(0.00, no hazard triggers)`).

### 5. Synced Printable Consignment Waybill / PDF Export
- `details.html` + `details.css` synchronize waybill reference IDs, IST timestamps, selected carrier + transport mode dispatch desk, dynamic telemetry status (`#printBarcodeCaption`), exact `Day 0`–`Day N` normalized waypoints (`normalizeTimelineDaysForEta`), and wrapping-safe `@media print` A4 rules on initial render, `beforeprint` (`Ctrl+P`), and 1-click PDF export pursuant to Section 9 of the **Carriage by Road Act 2007** and **CGST Rules 2017 — Rule 138 (e-Way Bill)**.

---

## Tech Stack

- **Backend:** Java 17 bytecode (verified on Oracle JDK 24.0.2 & Eclipse Temurin 21), Spring Boot 3.4.4, Spring Data JPA, Hibernate 6.6, SpringDoc OpenAPI 2.5.0
- **AI Inference:** GroqCloud OpenAI-compatible LPU API (`openai/gpt-oss-20b`, `qwen/qwen3.8-27b`, `openai/gpt-oss-120b`), optional Google Gemini fallback (`gemini-3.5-flash-lite`)
- **Weather Feed:** OpenWeatherMap REST API v2.5 (`weather` & 5-day `forecast`)
- **Database:** H2 In-Memory Database (`jdbc:h2:mem:visioniqdb`) with `locations` (`19,238` rows) & `carriers` (`23` rows)
- **Frontend:** HTML5, CSS3 (Grid/Flexbox/GPU Transitions/`@media print`), Vanilla JavaScript
- **Testing:** JUnit 5, Mockito, Spring MockMvc (`36/36` automated tests across `10` test classes)

---

## Getting Started (Local Development)

### Prerequisites
- **JDK 17, 21, or 24**
- Dedicated GroqCloud API key (and OpenWeatherMap v2.5 API key for live telemetry)

### Setup & Run

1. **Configure `.env` (Excluded by `.gitignore` and `.dockerignore`):**
   Copy `.env.example` to `.env` in the repository root and set your project-scoped keys (`visionIQ` fails fast when `VISIONIQ_GROQ_API_KEY` and `VISIONIQ_AI_API_KEY` are both unset, and ignores legacy ERL environment keys):
   ```properties
   VISIONIQ_GROQ_API_KEY=your_dedicated_visioniq_groqcloud_key
   VISIONIQ_GROQ_MODEL=openai/gpt-oss-20b
   VISIONIQ_AI_API_KEY=
   VISIONIQ_AI_MODEL=gemini-3.5-flash-lite
   VISIONIQ_WEATHER_API_KEY=your_dedicated_visioniq_openweather_api_key
   VISIONIQ_WEATHER_COUNTRY_CODE=IN
   VISIONIQ_FAIL_FAST=true
   ```

2. **Run Automated Tests (`36/36` JUnit 5 / MockMvc):**
   ```powershell
   .\mvnw.cmd clean test
   ```

3. **Start the Application (Spring Boot reads `.env` automatically via `spring.config.import`):**
   ```powershell
   .\mvnw.cmd spring-boot:run
   ```
   *(If you keep an optional local `start.ps1` launcher, it is gitignored.)*

4. **Endpoints & Consoles:**
   - **Web Platform:** [http://localhost:8080](http://localhost:8080)
   - **Route Search UI:** [http://localhost:8080/shipment.html](http://localhost:8080/shipment.html)
   - **Swagger / OpenAPI UI:** [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html)
   - **H2 Database Console:** [http://localhost:8080/h2-console](http://localhost:8080/h2-console) (`jdbc:h2:mem:visioniqdb`, User `sa`, empty password)
   - **Health Check:** [http://localhost:8080/ping](http://localhost:8080/ping)

### Docker Build
`.dockerignore` prevents `.env`, `docs/`, and `output/` from leaking into image layers:
```bash
docker build -t visioniq:latest .
docker run -p 8080:8080 --env-file .env visioniq:latest
```

---

## API Reference

### Location Directory Endpoints (`LocationController`)
- `GET /api/locations/search?q=Bho&limit=50` — Strict starts-with prefix lookup over city/locality names or PIN prefixes (`462`), returning matched items ordered with Major Hubs first plus `totalMatches` and `totalCatalogCount`.
- `GET /api/locations/resolve?q=533001&field=origin` — Validates and resolves any city name, `Place (PIN)`, or 6-digit PIN code (`200 OK`, `422 AMBIGUOUS_STATE_WARNING`, or `400` format/unknown error).
- `GET /api/locations/stats` — Returns live catalog totals (`totalLocations`, `majorHubs`, `statesCount`).

### Carrier Administration (`CarrierAdminController`)
- `GET /api/admin/carriers`, `GET /api/admin/carriers/active`, `GET /api/admin/carriers/{id}`
- `POST /api/admin/carriers`, `PUT /api/admin/carriers/{id}`, `DELETE /api/admin/carriers/{id}`, `PATCH /api/admin/carriers/{id}/reactivate`

### Analyze Route (`RouteController`)
`POST /api/route/analyze`

**Request Body:**
```json
{
  "origin": "Bhopal",
  "destination": "Delhi",
  "cargoType": "Other",
  "customCargoType": "Handmade Rajasthani Blue Pottery",
  "priority": "BALANCED",
  "fragile": true,
  "perishable": false
}
```

**Response Sample (Truncated):**
```json
{
  "origin": "462001",
  "originCity": "Bhopal",
  "originSource": "All-India Location DB (Major Freight Hub)",
  "destination": "110001",
  "destinationCity": "Delhi",
  "destinationSource": "All-India Location DB (Major Freight Hub)",
  "cargoType": "Handmade Rajasthani Blue Pottery",
  "corridorDistanceKm": 595.7,
  "weatherSource": "OpenWeather API",
  "waypointSource": "Groq AI Corridor Sequencer",
  "pricingModelNote": "Tariffs, ETAs, reliability indexes, and grades are deterministic model estimates derived from Haversine corridor distance and seeded mode slabs — not live carrier quotes.",
  "filteredOutWarnings": [],
  "carriers": [
    {
      "name": "Blue Dart Express",
      "mode": "Air",
      "estimatedDays": 1,
      "costPerKg": 158.55,
      "score": 74.99,
      "riskScore": 25,
      "grade": "B",
      "simulatedMetrics": true,
      "tariffFormula": "Model Estimate: Base ₹120.00/kg + (595.7 km × ₹0.045/km = ₹26.81) + ₹11.74 handling surcharge = ₹158.55/kg (Simulated)"
    }
  ]
}
```

---

## License

Developed as a Final Year (4th Year) B.Tech Major Project in Computer Science & Engineering. Released under the **MIT License**.
