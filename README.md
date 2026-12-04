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

**visionIQ** is a multi-modal domestic freight decision-support platform built on **Spring Boot 3.4.4**, **Java 17+** (verified on **Oracle JDK 24** and **Temurin JRE 21**), embedded **H2 SQL**, **OpenWeatherMap v2.5 telemetry**, and **GroqCloud LPU inference** (`openai/gpt-oss-20b` primary with `qwen/qwen3.8-27b` / `openai/gpt-oss-120b` auto-retries, optional Gemini fallback, and a zero-latency deterministic vector failover).

Rather than letting an unconstrained LLM guess Indian geography or invent carrier rates, visionIQ restricts deterministic engineering rules to Java mathematical services while bounding AI reasoning strictly to semantic cargo classification, corridor sequencing over pre-filtered hubs, and natural-language weather risk advisories.

---

## System Architecture & Hybrid AI Pipeline

```
                       [ Client Browser / REST Call ]
                                     │
                                     ▼
                    [ Spring Boot 3.4 RouteController ]
                                     │
                 Strict Two-Tier Input Validation Gate
            (Regex + 103 Hubs + State/Region Ambiguity 422 / 400)
                                     │
                      ┌──────────────┴──────────────┐
                      ▼                             ▼
       [ Haversine Spatial Funnel ]        [ 37-Rule CategoryResolver ]
      (103 Hubs → ≤6 Corridor Nodes)      (Unmapped Text → GroqCloud AI)
                      │                             │
                      └──────────────┬──────────────┘
                                     ▼
                [ RouteEstimationService (ConcurrentHashMap) ]
                 (GroqCloud LPU Sequencer ⇄ Haversine Vector Failover)
                                     │
                      ┌──────────────┴──────────────┐
                      ▼                             ▼
       [ OpenWeatherMap v2.5 API ]        [ H2 Carrier DB (23 Rows) ]
       (5-Day Forecast + IST Sync)        (Road, Multi, Air, Rail + Cold Chain)
                      │                             │
                      └──────────────┬──────────────┘
                                     ▼
                     [ Multi-Criteria ScoringEngine ]
       (Weighted Cost/Speed/Reliability/Suitability − RiskPenalty → Grade A–F)
                                     │
                                     ▼
           [ Provenance-Tagged Results UI & A4 Print Waybill Manifest ]
             (Carriage by Road Act 2007 & CGST Rule 138 e-Way Bill)
```

### Deterministic vs. Cognitive Separation

| System Component | Technology | Responsibility |
| :--- | :--- | :--- |
| **API & Validation Gate** | Java 17+, Spring Boot 3.4.4, Jakarta Validation | Strict regex + two-tier location validation (`400` / `422`), OpenAPI docs, `GlobalExceptionHandler` |
| **Spatial & Location Registry** | H2 `locations` Table (`19,238` Indian PINs, `35` States/UTs) + Java Haversine Funnel | Real-time `/api/locations/search` prefix search (`B` → `Bh` → `Bho`, `462*`) + `103` corridor transit hubs (`<= 6` nodes) |
| **Carrier Registry & Simulation** | H2 In-Memory SQL (`2.3.232`), JPA/Hibernate | `23` active seeded carriers (`Road: 14`, `Multi: 4`, `Air: 3`, `Rail: 2`; `7` cold-chain operators) + explicit tariff/ETA formulas |
| **Meteorological Telemetry** | OpenWeatherMap REST v2.5 (`units=metric`) | Deduplicated per `(pincode, day)` up to 5 days ahead with explicit IST fetch timestamps & honest offline states |
| **Cognitive Reasoning** | GroqCloud LPU (`openai/gpt-oss-20b` + fallbacks; optional Gemini failover) | Unmapped freeform cargo resolution, corridor stop sequencing, and weather risk trade-off insights |
| **UI & Statutory Manifest** | HTML5 / CSS3 (`@media print`) / Vanilla ES6 | Provenance badges (`OpenWeather API` vs `Model-Simulated`), mode filters (`Air/Rail/Road/Multi`), A4 printable waybill |

---

## Core Engineering Capabilities

### 1. Pre-Flight Location Validation Gate
- Validates both `origin` and `destination` client-side (`shipment.html`) and server-side (`CityDataService.validateRouteEndpoints`) before triggering weather or AI APIs.
- Rejects malformed syntax and unknown locations (`HTTP 400 BAD_REQUEST`, `14.6 ms` benchmark mean) and blocks state/region-only ambiguity (`Uttarakhand`, `NCR`, `North India`) with actionable hub suggestion chips (`HTTP 422 UNPROCESSABLE_ENTITY`).

### 2. Bounded Spatial Funnel & Monotonic Failover
- **Phase 1 (Mathematical Funnel):** `CityDataService.findCandidateHubs()` projects hubs inside a padded spatial bounding box and samples `<= 6` intermediate candidates aligned along the origin-destination chord (skipping `< 40 km`; `< 45 km` metro dispatch short-circuit in `RouteEstimationService`).
- **Phase 2 (Corridor Sequencing + Failover):** `RouteEstimationService` prompts GroqCloud with only those pre-validated corridor hubs and caches outcomes by `(origin, dest, mode, estimatedDays)`. Any JSON parse or API outage transparently fails over to `calculateVectorPath()` (`Deterministic Vector Projection`).

### 3. Cold-Chain Domain Realism & Provenance UI
- Every metric exposes explicit provenance badges (`OpenWeather API` with IST fetch timestamp vs. `Model-Simulated Tariff & ETA`) and audit formulas in `details.html`.
- Under `FASTEST` priority with perishable cargo, non-refrigerated carriers and `Rail` transits exceeding `3` days (`>72h`) are excluded with explicit filter banners; under `BALANCED`/`CHEAPEST`, unrefrigerated or `>4`-day rail options carry a `COLD-CHAIN SPOILAGE RISK` alert.

### 4. Multi-Criteria Scoring Engine
`ScoringEngine.evaluateWithBreakdown()` scores each carrier on a bounded `0–100` scale (and derives `Risk Index = 100 - Score` plus letter grades `A+` through `F`):

$$\text{Score} = \max\Big(0, \min\big(100,\; w_c S_{\text{cost}} + w_s S_{\text{speed}} + 0.20\,R + 0.20\,M - P_{\text{risk}}\big)\Big)$$

- **Priority Weights $(w_c, w_s)$:** `BALANCED` = `(0.30, 0.30)`, `FASTEST` = `(0.10, 0.50)`, `CHEAPEST` = `(0.50, 0.10)`.
- **Reliability & Mode Suitability:** `0.20` seeded reliability score + `0.20` cargo-mode suitability score from `CategoryResolver` (`37` deterministic entries) / AI fallback.
- **Risk Penalty ($P_{\text{risk}}$):** Incorporates corridor precipitation/storm intensity, extreme heat (`>35°C`), fragility/road vibration penalties, and cold-chain deficit penalties.

### 5. Printable Consignment Manifest
- `details.html` formats a `@media print` high-contrast A4 consignment waybill and declaration referencing Section 9 of the **Carriage by Road Act 2007** and **CGST Rules 2017 — Rule 138 (e-Way Bill)** alongside carrier portal links and explicit formula breakdowns.

---

## Tech Stack

- **Backend:** Java 17 bytecode (verified on Oracle JDK 24.0.2 & Eclipse Temurin 21), Spring Boot 3.4.4, Spring Data JPA, Hibernate 6.6, SpringDoc OpenAPI 2.5.0
- **AI Inference:** GroqCloud OpenAI-compatible LPU API (`openai/gpt-oss-20b`, `qwen/qwen3.8-27b`, `openai/gpt-oss-120b`), optional Google Gemini fallback (`gemini-3.5-flash-lite`)
- **Weather Feed:** OpenWeatherMap REST API v2.5 (`weather` & 5-day `forecast`)
- **Database:** H2 In-Memory Database (`jdbc:h2:mem:visioniqdb`)
- **Frontend:** HTML5, CSS3 (Grid/Flexbox/`@media print`), Vanilla JavaScript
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

3. **Start the Application:**
   ```powershell
   .\start.ps1
   ```
   *(Or run `.\mvnw.cmd spring-boot:run` after exporting environment variables.)*

4. **Endpoints & Consoles:**
   - **Web Platform:** [http://localhost:8080](http://localhost:8080)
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

### Analyze Route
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
  "originSource": "Deterministic Registry (cities.json 103 Indian hubs)",
  "destination": "110001",
  "destinationCity": "Delhi",
  "destinationSource": "Deterministic Registry (cities.json 103 Indian hubs)",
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
      "simulatedMetrics": true
    }
  ]
}
```

---

## License

Developed as a Final Year (4th Year) B.Tech Major Project in Computer Science & Engineering. Released under the **MIT License**.
