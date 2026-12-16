package com.natives.api.library;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Everything the API needs to query the loaded places: name suggestions, lookup by id,
 * and spatial queries (nearby and bounding box).
 *
 * <p>Built once at startup and never modified afterwards, so it is safe to share between
 * request threads.
 */
public final class PlaceCatalog {

	private final PlaceSuggester suggester;
	private final GeohashIndex<Place> index = new GeohashIndex<>();
	private final Map<String, Place> byId = new HashMap<>();
	private final int size;

	/** Every place must have a valid coordinate; {@link PlaceLoader} already guarantees that. */
	public PlaceCatalog(List<Place> places) {
		List<Place> copy = List.copyOf(places);
		this.suggester = new PlaceSuggester(copy);
		this.size = copy.size();
		for (Place p : copy) {
			index.add(p.lat(), p.lon(), p);
			byId.putIfAbsent(p.id(), p);
		}
	}

	public int size() {
		return size;
	}

	/** See {@link PlaceSuggester#suggest}. */
	public List<Place> suggest(String query, Double lat, Double lng, int limit) {
		return suggester.suggest(query, lat, lng, limit);
	}

	public Optional<Place> byId(String id) {
		return Optional.ofNullable(byId.get(id));
	}

	/**
	 * Places within radiusMeters of the point, nearest first, at most limit of them.
	 * A null or blank type matches every place; otherwise the type must match, ignoring case.
	 */
	public List<GeohashIndex.Hit<Place>> nearby(double lat, double lon, double radiusMeters, String type, int limit) {
		if (isBlank(type)) {
			return index.queryNearby(lat, lon, radiusMeters, limit);
		}
		List<GeohashIndex.Hit<Place>> out = new ArrayList<>();
		for (GeohashIndex.Hit<Place> hit : index.queryNearby(lat, lon, radiusMeters)) {
			if (hasType(hit.entry().value(), type)) {
				out.add(hit);
				if (out.size() == limit) break;
			}
		}
		return out;
	}

	/**
	 * Places inside the box, at most limit of them, in a stable but unranked order.
	 * If west > east the box crosses the antimeridian. Type filtering works as in {@link #nearby}.
	 */
	public List<Place> inBbox(double south, double west, double north, double east, String type, int limit) {
		List<Place> out = new ArrayList<>();
		for (GeohashIndex.Entry<Place> entry : index.queryBbox(south, west, north, east)) {
			Place p = entry.value();
			if (isBlank(type) || hasType(p, type)) {
				out.add(p);
				if (out.size() == limit) break;
			}
		}
		return out;
	}

	private static boolean hasType(Place p, String type) {
		return p.type().equalsIgnoreCase(type.strip());
	}

	private static boolean isBlank(String s) {
		return s == null || s.isBlank();
	}
}