# Natives API

The Spring Boot backend for NativesSafetyNettAPI. It loads a list of places (cafes, shops, clinics and so on) extracted from OpenStreetMap into memory at startup and serves them over a small REST API: suggest-as-you-type by name, lookup by id, nearby and map-box searches, and reverse lookup. The [*NativesSafetyNett frontend*](https://github.com/your-org/nativessafetynett-frontend) is a React demo client for it.   

Everything runs in memory. There's no database and no external search engine; the index is rebuilt from a flat TSV file every time the app starts. The Java code lives under `com.natives.api`.

## How it fits together

```
OpenStreetMap extract (.osm.pbf)
        |  osmium (tags-filter, export)/ 
        v
places.geojsonseq  [+ settlements.geojsonseq]
        |  PrepareData      (one-off, offline)
        v
places.tsv
        |  PlaceLoader      (at startup)
        v
PlaceCatalog  (PlaceSuggester + GeohashIndex + id lookup)
        |  PlaceConfig  (builds it once at startup)
        v
GeocoderController  (/api/...)
```

| Class | Package | What it does |
| --- | --- | --- |
| `PrepareData` | `library` | Offline step. Turns osmium's GeoJSON sequence into `places.tsv`: picks the name and type, finds a point for every geometry, de-duplicates, and works out an area (suburb or city) for each place. |
| `PlaceLoader` | `library` | Reads `places.tsv` into a list of `Place` objects, skipping malformed lines. |
| `PlaceSuggester` | `library` | The suggest-as-you-type engine. Word-prefix matching over a sorted word index. |
| `PlaceCatalog` | `library` | Bundles the suggester, a `GeohashIndex` and an id lookup behind one read-only class that the API uses. |
| `GeohashIndex` | `library` | In-memory spatial index (bounding box, radius and cell queries) built on `Geohashing`. |
| `Geohashing` | `library` | Geohash encode, decode, neighbours and bounding-box covering. |
| `PlaceConfig` | `controllers` | Spring configuration that loads `places.tsv` and builds the `PlaceCatalog` bean once at startup. |
| `GeocoderController` | `controllers` | The REST endpoints under `/api`. |
| `ApiExceptionHandler` | `controllers` | Turns every API error into the same JSON body. |

### Matching and ranking

A query is split into words. A place matches when every query word is the start of some word in its name, so `mug bea` finds `Mugg & Bean`. Case and accents are ignored and apostrophes are dropped (`nandos` finds `Nando's`).

Results are ranked like this:

1. Names that start with the whole query come first.
2. Then by distance from the caller, if a latitude and longitude were supplied.
3. Otherwise (or on a tie) alphabetically by name, then by area.

## Requirements

- Java 17 or newer (the code uses records)
- Maven
- Node.js (a current LTS release), only for the frontend demo
- [osmium-tool](https://osmcode.org/osmium-tool/), only if you want to regenerate the place data

## Getting started

### 1. Prepare the data

Skip this if you already have a `places.tsv`.

Download a regional extract (for example from [Geofabrik](https://download.geofabrik.de/)), then filter and export it with osmium. The commands below are an example; adjust the filters to the tags you care about:

```bash
# places: anything tagged as one of the supported categories
osmium tags-filter region.osm.pbf nwr/amenity nwr/shop nwr/tourism nwr/leisure nwr/healthcare -o places.osm.pbf
osmium export places.osm.pbf -f geojsonseq --add-unique-id=type_id -o places.geojsonseq

# settlements (optional): used to fill in the area when a place has no addr:* tags
osmium tags-filter region.osm.pbf n/place=suburb,city,town -o settlements.osm.pbf
osmium export settlements.osm.pbf -f geojsonseq --add-unique-id=type_id -o settlements.geojsonseq
```

Then run `PrepareData`:

```bash
java -cp <classpath> com.natives.api.library.PrepareData places.geojsonseq places.tsv settlements.geojsonseq
```

The third argument is optional. Without it, a place's area comes from its `addr:suburb` or `addr:city` tag only.

`PrepareData` prints a summary of what it read and skipped. A few things to know about what it does:

- A feature is kept only if it has a `name` and one of `amenity`, `shop`, `tourism`, `leisure` or `healthcare`. The first of those found is the place's type.
- Polygons and lines are reduced to the centre of their bounding box.
- Osmium numbers areas as `2 * wayId` (from a way) or `2 * relationId + 1` (from a relation). `PrepareData` maps these back to `w<id>` and `r<id>` so a way and its area copy are only written once.
- Area is taken from `addr:suburb`, then `addr:city`, then the nearest suburb node within 5 km, then the nearest city or town node within 40 km.

Each line of `places.tsv` has six tab-separated columns:

```
id    name    type    lat    lon    area
```

### 2. Run the service

Put `places.tsv` in the directory you run the app from, or point to it in `application.properties`:

```properties
places.file=/path/to/places.tsv
```

Then start the app:

```bash
mvn spring-boot:run
```

On startup you should see a line like `Loaded 48213 places from /path/to/places.tsv`. If the file can't be found the app refuses to start and the error message says where it looked.

## Running with the frontend

The `NativesSafetyNett` project is a React/Vite demo that talks to this API. Start the backend first, then the frontend:

```bash
# backend (listens on http://localhost:8080 unless you set server.port)
mvn spring-boot:run

# frontend, in the SafetyNett folder
npm install
cp .env.example .env     # VITE_API_URL=http://localhost:8080
npm run dev              # usually http://localhost:5173
```

Two settings have to agree:

| Backend | Frontend | Default |
| --- | --- | --- |
| `server.port` | `VITE_API_URL` in `.env` | `8080` / `http://localhost:8080` |
| `app.cors.allowed-origin` | the URL the browser shows | `http://localhost:5173` |

The allowed origin must match what is in the browser's address bar exactly, including scheme, host and port. If the browser reports a CORS error, the usual causes are:

- Vite moved to another port (it does that when 5173 is busy), so set `app.cors.allowed-origin=http://localhost:5174` or whichever port it printed.
- The page was opened as `http://127.0.0.1:5173` instead of `localhost`, which counts as a different origin.

### What the demo calls

| Request | Used for |
| --- | --- |
| `GET /api/suggestions?q=...&limit=8` | The search box, debounced while typing |
| `GET /api/nearby?lat=...&lng=...&radius=...&limit=20[&type=...]` | The "Find nearby" button for the selected place |

`/api/places/{id}`, `/api/bbox` and `/api/reverse` are available but the demo doesn't use them.

### What the frontend relies on

If you change any of these, change the frontend too:

- Places have `id`, `label`, `type`, `lat` and `lng`, and nearby results add `distanceMeters`.
- Errors are `{"status": ..., "message": ...}`. The frontend shows `message` to the user.
- The search box allows 100 characters, the same as the API's limit for `q`.
- The radius dropdown goes from 500 m to 50 km, the API's maximum.
- The nearby results include the place you selected, at 0 m, because it is one of the indexed places.

## API

All endpoints are `GET` and return JSON. Latitude is -90..90 and longitude is -180..180 everywhere.

| Endpoint | Purpose |
| --- | --- |
| `/api/suggestions` | Suggest-as-you-type by place name |
| `/api/places/{id}` | One place by id |
| `/api/nearby` | Places within a radius of a point, nearest first |
| `/api/bbox` | Places inside a map box |
| `/api/reverse` | The nearest place to a point |

Places come back in this shape:

```json
{ "id": "n123456", "label": "Mugg & Bean, Sandton", "type": "cafe", "lat": -26.1076, "lng": 28.0567 }
```

`label` is the name followed by the area, or just the name when the area is unknown. `/api/nearby` and `/api/reverse` add `"distanceMeters"`, rounded to 0.1 m.

### `GET /api/suggestions`

| Parameter | Required | Description |
| --- | --- | --- |
| `q` | no | The text typed so far. A blank or missing value returns `[]`. At most 100 characters. |
| `lat`, `lng` | no | Rank nearer places first. Both must be given together. |
| `limit` | no | Maximum results. Defaults to 10, capped at 20, at least 1. |

```bash
curl "http://localhost:8080/api/suggestions?q=mug%20bea&lat=-26.1076&lng=28.0567"
```

### `GET /api/places/{id}`

Returns the place with that id (the `id` field from any other response), or `404`.

### `GET /api/nearby`

| Parameter | Required | Description |
| --- | --- | --- |
| `lat`, `lng` | yes | The centre point. |
| `radius` | no | Metres. Defaults to 1000, must be above 0 and at most 50000. |
| `type` | no | Only return places of this type, for example `cafe`. Case-insensitive. |
| `limit` | no | Defaults to 20, capped at 100. |

```bash
curl "http://localhost:8080/api/nearby?lat=-26.1076&lng=28.0567&radius=500&type=cafe"
```

### `GET /api/bbox`

| Parameter | Required | Description |
| --- | --- | --- |
| `south`, `west`, `north`, `east` | yes | The box edges. `south` must not exceed `north`. If `west` is greater than `east` the box crosses the antimeridian. |
| `type` | no | As for `/api/nearby`. |
| `limit` | no | Defaults to 20, capped at 100. |

Results are not ranked. If the box holds more than `limit` places you get an arbitrary but stable subset, so zoom in to see the rest.

### `GET /api/reverse`

| Parameter | Required | Description |
| --- | --- | --- |
| `lat`, `lng` | yes | The point. |
| `radius` | no | Metres. Defaults to 500, at most 50000. |

Returns the nearest place within the radius, or `404` if there is none. The data holds named places such as shops and cafes, not street addresses, so this answers "what is here?" rather than "what is the address?".

### Errors

Every error has the same body:

```json
{ "status": 400, "message": "limit must be at least 1" }
```

Invalid or missing parameters return `400`. An unknown id, or a reverse lookup with nothing in range, returns `404`.

### CORS

Browsers may only call the API from one configured origin, `http://localhost:5173` by default (the Vite dev server). Change it in `application.properties`:

```properties
app.cors.allowed-origin=https://your-frontend.example.com
```

## Using the library classes directly

```java
List<Place> places = PlaceLoader.load(Path.of("places.tsv"));
PlaceSuggester suggester = new PlaceSuggester(places);

// Up to 10 matches for "mug bea", nearest to Sandton first
List<Place> results = suggester.suggest("mug bea", -26.1076, 28.0567, 10);

// Without a location, results are alphabetical
List<Place> any = suggester.suggest("mug bea", null, null, 10);
```

`GeohashIndex` is separate from `PlaceSuggester` and works on any `(lat, lon, value)` entries:

```java
GeohashIndex<String> index = new GeohashIndex<>();      // precision 9, roughly 5 m cells
index.add(-26.2041, 28.0473, "Johannesburg");
index.add(-25.7479, 28.2293, "Pretoria");

index.queryNearby(-26.2041, 28.0473, 20_000);                     // within 20 km, nearest first
index.queryBbox(-26.3, 27.9, -26.0, 28.2);                        // inside a box
index.queryBbox(-10, 170, 10, -170);                              // west > east: crosses the antimeridian
```

`GeohashIndex` is not thread-safe for writes. Build it up front and treat it as read-only, or synchronise access yourself.

## Tests

The tests use JUnit 5 and live under `src/test/java/com/natives/api`. If your build doesn't already have them, add the dependency:

```xml
<!-- Spring Boot projects: includes JUnit 5 -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-test</artifactId>
    <scope>test</scope>
</dependency>
```

Run them with:

```bash
mvn test
```

| Test class | Covers |
| --- | --- |
| `GeohashingTest` | Known encode values, grid-line rule, decode, neighbours (poles and antimeridian), bounding-box covering, `precisionFor` |
| `GeohashIndexTest` | Add, remove, cell, box and radius queries, antimeridian and pole cases, haversine distance, and a randomised comparison against brute force |
| `PlaceSuggesterTest` | Word-prefix matching, accent and apostrophe handling, ranking, location ordering, limits |
| `PlaceLoaderTest` | Valid lines, empty trailing area column, malformed lines, out-of-range coordinates, blank lines, immutability |
| `GeocoderControllerTest` | Every endpoint: response fields, ranking, filters, limits, 400 and 404 responses and the JSON error body |
| `PlaceCatalogTest` | Id lookup, nearby and bounding-box queries, type filtering applied before the limit |
| `PrepareDataTest` | Feature filtering, category priority, id normalisation and de-duplication, polygon centres, area fallbacks, TSV escaping |

## Data and licensing

Place data comes from [OpenStreetMap](https://www.openstreetmap.org/copyright), © OpenStreetMap contributors, available under the [Open Database License (ODbL)](https://opendatacommons.org/licenses/odbl/).

- Generate the data yourself with the steps above. Keep `*.tsv`, `*.geojsonseq` and `*.osm.pbf` out of version control (add them to `.gitignore`). If you do publish a data file, it stays under the ODbL and needs the credit above.
- Anything that shows this data to end users, including the frontend, should display "© OpenStreetMap contributors" where people can see it.
- OpenStreetMap's [copyright page](https://www.openstreetmap.org/copyright) also lists a source credit for South African data: "Contains data sourced from Chief Directorate: National Geo-Spatial Information, State copyright reserved." Include it next to the OpenStreetMap credit wherever the data is shown or redistributed.

## Known limitations

- The whole dataset is held in memory. A regional extract is fine; a planet extract isn't.
- Forward geocoding is by place name only, and reverse geocoding returns the nearest named place. The data has no street addresses.
- Matching is prefix-only. There is no fuzzy matching, so `mugg` won't find `Mug`.
- A very short query such as a single letter matches a large part of the index and sorts all of it on every keystroke. If that shows up in profiling, switch to a bounded top-N selection.
- Distances use a spherical Earth model, which is accurate to roughly 0.5%.
