package com.natives.api.controllers;

import com.natives.api.library.GeohashIndex;
import com.natives.api.library.Place;
import com.natives.api.library.PlaceCatalog;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@CrossOrigin(origins = "${app.cors.allowed-origin:http://localhost:5173}")
@RequestMapping("/api")
public class GeocoderController {

	static final int SUGGEST_DEFAULT_LIMIT = 10;
	static final int SUGGEST_MAX_LIMIT = 20;
	static final int SEARCH_DEFAULT_LIMIT = 20;
	static final int SEARCH_MAX_LIMIT = 100;
	static final int MAX_QUERY_LENGTH = 100;
	static final int MAX_TYPE_LENGTH = 50;
	static final int NEARBY_DEFAULT_RADIUS_M = 1_000;
	static final int REVERSE_DEFAULT_RADIUS_M = 500;
	static final int MAX_RADIUS_M = 50_000;

	/** One place as the frontend receives it. */
	public record Location(String id, String label, String type, double lat, double lng) {}

	/** A place plus its distance from the query point, rounded to 0.1 m. */
	public record NearbyLocation(String id, String label, String type, double lat, double lng,
								 double distanceMeters) {}

	private final PlaceCatalog catalog;

	public GeocoderController(PlaceCatalog catalog) {
		this.catalog = catalog;
	}

	/**
	 * GET /api/suggestions?q=nand
	 *
	 * <p>Suggest-as-you-type by place name. Optional: {@code lat} and {@code lng} (given together)
	 * rank nearer places first; {@code limit} defaults to 10 and is capped at 20.
	 * A blank {@code q} returns an empty list.
	 */
	@GetMapping("/suggestions")
	public List<Location> suggestions(
			@RequestParam(name = "q", defaultValue = "") String q,
			@RequestParam(name = "lat", required = false) Double lat,
			@RequestParam(name = "lng", required = false) Double lng,
			@RequestParam(name = "limit", defaultValue = "" + SUGGEST_DEFAULT_LIMIT) int limit) {

		if (q.length() > MAX_QUERY_LENGTH) {
			throw badRequest("q must be at most " + MAX_QUERY_LENGTH + " characters");
		}
		requireLimit(limit);
		if ((lat == null) != (lng == null)) {
			throw badRequest("lat and lng must be given together");
		}
		if (lat != null) {
			requirePoint(lat, lng);
		}
		if (q.isBlank()) {
			return List.of();
		}

		return catalog.suggest(q, lat, lng, Math.min(limit, SUGGEST_MAX_LIMIT))
				.stream()
				.map(GeocoderController::toLocation)
				.toList();
	}

	/** GET /api/places/{id}: one place by the id returned from the other endpoints, or 404. */
	@GetMapping("/places/{id}")
	public Location place(@PathVariable("id") String id) {
		return catalog.byId(id)
				.map(GeocoderController::toLocation)
				.orElseThrow(() -> notFound("no place with id " + id));
	}

	/**
	 * GET /api/nearby?lat=-26.1&amp;lng=28.05&amp;radius=500&amp;type=cafe
	 *
	 * <p>Places within {@code radius} metres (default 1000, at most 50000), nearest first.
	 * {@code type} optionally restricts the results (for example cafe), ignoring case.
	 * {@code limit} defaults to 20 and is capped at 100.
	 */
	@GetMapping("/nearby")
	public List<NearbyLocation> nearby(
			@RequestParam("lat") double lat,
			@RequestParam("lng") double lng,
			@RequestParam(name = "radius", defaultValue = "" + NEARBY_DEFAULT_RADIUS_M) double radius,
			@RequestParam(name = "type", required = false) String type,
			@RequestParam(name = "limit", defaultValue = "" + SEARCH_DEFAULT_LIMIT) int limit) {

		requirePoint(lat, lng);
		requireRadius(radius);
		requireType(type);
		requireLimit(limit);

		return catalog.nearby(lat, lng, radius, type, Math.min(limit, SEARCH_MAX_LIMIT))
				.stream()
				.map(GeocoderController::toNearbyLocation)
				.toList();
	}

	/**
	 * GET /api/bbox?south=-26.15&amp;west=28.0&amp;north=-26.05&amp;east=28.1
	 *
	 * <p>Places inside a map box, for filling a viewport. If {@code west} is greater than
	 * {@code east} the box crosses the antimeridian. Results are not ranked, so when a box holds
	 * more than {@code limit} places (default 20, capped at 100) zoom in to see the rest.
	 * {@code type} works as in /api/nearby.
	 */
	@GetMapping("/bbox")
	public List<Location> bbox(
			@RequestParam("south") double south,
			@RequestParam("west") double west,
			@RequestParam("north") double north,
			@RequestParam("east") double east,
			@RequestParam(name = "type", required = false) String type,
			@RequestParam(name = "limit", defaultValue = "" + SEARCH_DEFAULT_LIMIT) int limit) {

		if (!(south >= -90 && south <= 90 && north >= -90 && north <= 90)) {
			throw badRequest("south and north must be between -90 and 90");
		}
		if (!(west >= -180 && west <= 180 && east >= -180 && east <= 180)) {
			throw badRequest("west and east must be between -180 and 180");
		}
		if (south > north) {
			throw badRequest("south must not be greater than north");
		}
		requireType(type);
		requireLimit(limit);

		return catalog.inBbox(south, west, north, east, type, Math.min(limit, SEARCH_MAX_LIMIT))
				.stream()
				.map(GeocoderController::toLocation)
				.toList();
	}

	/**
	 * GET /api/reverse?lat=-26.1&amp;lng=28.05
	 *
	 * <p>The nearest place within {@code radius} metres (default 500, at most 50000), or 404.
	 * The data holds named places such as shops and cafes, not street addresses, so this
	 * answers "what is here?" rather than "what is the address?".
	 */
	@GetMapping("/reverse")
	public NearbyLocation reverse(
			@RequestParam("lat") double lat,
			@RequestParam("lng") double lng,
			@RequestParam(name = "radius", defaultValue = "" + REVERSE_DEFAULT_RADIUS_M) double radius) {

		requirePoint(lat, lng);
		requireRadius(radius);

		return catalog.nearby(lat, lng, radius, null, 1).stream()
				.findFirst()
				.map(GeocoderController::toNearbyLocation)
				.orElseThrow(() -> notFound("no place found within the given radius"));
	}

	private static Location toLocation(Place p) {
		return new Location(p.id(), label(p), p.type(), p.lat(), p.lon());
	}

	private static NearbyLocation toNearbyLocation(GeohashIndex.Hit<Place> hit) {
		Place p = hit.entry().value();
		double rounded = Math.round(hit.distanceMeters() * 10) / 10.0;
		return new NearbyLocation(p.id(), label(p), p.type(), p.lat(), p.lon(), rounded);
	}

	private static String label(Place p) {
		return p.area().isEmpty() ? p.name() : p.name() + ", " + p.area();
	}

	private static void requireLimit(int limit) {
		if (limit < 1) {
			throw badRequest("limit must be at least 1");
		}
	}

	/** Written as !(in range) so NaN is rejected too. */
	private static void requirePoint(double lat, double lng) {
		if (!(lat >= -90 && lat <= 90) || !(lng >= -180 && lng <= 180)) {
			throw badRequest("lat must be between -90 and 90, and lng between -180 and 180");
		}
	}

	private static void requireRadius(double radius) {
		if (!(radius > 0 && radius <= MAX_RADIUS_M)) {
			throw badRequest("radius must be greater than 0 and at most " + MAX_RADIUS_M + " metres");
		}
	}

	private static void requireType(String type) {
		if (type != null && type.length() > MAX_TYPE_LENGTH) {
			throw badRequest("type must be at most " + MAX_TYPE_LENGTH + " characters");
		}
	}

	private static ResponseStatusException badRequest(String message) {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
	}

	private static ResponseStatusException notFound(String message) {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
	}
}