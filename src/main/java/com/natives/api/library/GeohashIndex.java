package com.natives.api.library;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;

/**
 * In-memory spatial index keyed by geohash. Entries are stored at a fixed precision
 * (9 is roughly 5 m cells), so each cell is a contiguous slice of the sorted map and
 * "everything in this cell" is a range lookup. Queries pick a coarser prefix based on
 * the query size, then filter candidates by exact coordinates.
 *
 * <p>Not thread-safe: synchronize externally if several threads write.
 */
public final class GeohashIndex<V> {

	public static final int DEFAULT_PRECISION = 9;

	/** Max cells a single query may touch: fewer lookups vs. more candidates to filter. */
	private static final int QUERY_CELL_BUDGET = 16;

	private static final double EARTH_RADIUS_M = 6_371_008.8;

	/** Small padding so rounding doesn't drop points sitting on the box edge. */
	private static final double PAD_DEG = 1e-9;

	public record Entry<V>(double lat, double lon, V value) {}

	public record Hit<V>(Entry<V> entry, double distanceMeters) {}

	private final int precision;
	private final TreeMap<String, List<Entry<V>>> byHash = new TreeMap<>();
	private int size;

	public GeohashIndex() {
		this(DEFAULT_PRECISION);
	}

	public GeohashIndex(int precision) {
		if (precision < 1 || precision > Geohashing.MAX_PRECISION) {
			throw new IllegalArgumentException("precision must be 1.." + Geohashing.MAX_PRECISION);
		}
		this.precision = precision;
	}

	public void add(double lat, double lon, V value) {
		String hash = Geohashing.encode(lat, lon, precision);
		byHash.computeIfAbsent(hash, k -> new ArrayList<>(1)).add(new Entry<>(lat, lon, value));
		size++;
	}

	public void addAll(Collection<Entry<V>> entries) {
		for (Entry<V> e : entries) {
			add(e.lat(), e.lon(), e.value());
		}
	}

	/** Removes one entry equal to (lat, lon, value); returns false if there wasn't one. */
	public boolean remove(double lat, double lon, V value) {
		String hash = Geohashing.encode(lat, lon, precision);
		List<Entry<V>> bucket = byHash.get(hash);
		if (bucket == null || !bucket.remove(new Entry<>(lat, lon, value))) {
			return false;
		}
		if (bucket.isEmpty()) {
			byHash.remove(hash);
		}
		size--;
		return true;
	}

	public int size() {
		return size;
	}

	public int precision() {
		return precision;
	}

	/** Every entry in the cell named by prefix (length 1 up to the index precision). */
	public List<Entry<V>> queryCell(String prefix) {
		Geohashing.decodeBbox(prefix); // throws on bad characters or length
		if (prefix.length() > precision) {
			throw new IllegalArgumentException("prefix is longer than the index precision (" + precision + ")");
		}
		List<Entry<V>> out = new ArrayList<>();
		collect(prefix, out);
		return out;
	}

	/** Every entry inside the box. If west > east, the box crosses the antimeridian. */
	public List<Entry<V>> queryBbox(double south, double west, double north, double east) {
		double width = west <= east ? east - west : east - west + 360;
		List<Entry<V>> out = new ArrayList<>();
		for (Entry<V> e : candidates(south, west, north, east, width)) {
			if (inBox(e, south, west, north, east)) {
				out.add(e);
			}
		}
		return out;
	}

	/** Entries within radiusMeters of the point, nearest first. */
	public List<Hit<V>> queryNearby(double lat, double lon, double radiusMeters) {
		return queryNearby(lat, lon, radiusMeters, Integer.MAX_VALUE);
	}

	/** Up to limit entries within radiusMeters of the point, nearest first. */
	public List<Hit<V>> queryNearby(double lat, double lon, double radiusMeters, int limit) {
		if (!(lat >= -90 && lat <= 90) || !(lon >= -180 && lon <= 180)) {
			throw new IllegalArgumentException("coordinate out of range");
		}
		if (!(radiusMeters >= 0) || Double.isInfinite(radiusMeters)) {
			throw new IllegalArgumentException("radius must be a finite number >= 0");
		}
		if (limit < 1) {
			throw new IllegalArgumentException("limit must be >= 1");
		}

		// Bounding box around the circle: latitude span first, then longitude.
		double angular = radiusMeters / EARTH_RADIUS_M;
		double dLat = Math.toDegrees(angular) + PAD_DEG;
		double south = Math.max(-90, lat - dLat);
		double north = Math.min(90, lat + dLat);

		// Longitude span widens with latitude; if the circle reaches a pole, take every longitude.
		double dLon = 180;
		boolean reachesPole = lat - dLat <= -90 || lat + dLat >= 90;
		if (!reachesPole) {
			double ratio = Math.sin(angular) / Math.cos(Math.toRadians(lat));
			if (ratio < 1) {
				dLon = Math.toDegrees(Math.asin(ratio)) + PAD_DEG;
			}
		}

		double west, east, width;
		if (dLon >= 180) {
			west = -180;
			east = 180;
			width = 360;
		} else {
			width = 2 * dLon;
			west = lon - dLon;
			east = lon + dLon;
			// Wrap back into [-180, 180] when the box spills over the antimeridian.
			if (west < -180) west += 360;
			if (east > 180) east -= 360;
		}

		List<Hit<V>> hits = new ArrayList<>();
		for (Entry<V> e : candidates(south, west, north, east, width)) {
			double d = haversineMeters(lat, lon, e.lat(), e.lon());
			if (d <= radiusMeters) {
				hits.add(new Hit<>(e, d));
			}
		}
		hits.sort(Comparator.comparingDouble((Hit<V> h) -> h.distanceMeters()));
		return hits.size() > limit ? new ArrayList<>(hits.subList(0, limit)) : hits;
	}

	/** Entries from every cell the box touches. Over-covers, so callers filter exactly. */
	private List<Entry<V>> candidates(double south, double west, double north, double east, double widthDeg) {
		int p = Math.min(precision, Geohashing.precisionFor(widthDeg, north - south, QUERY_CELL_BUDGET));
		List<Entry<V>> out = new ArrayList<>();
		for (String cell : Geohashing.bboxToHashes(south, west, north, east, p)) {
			collect(cell, out);
		}
		return out;
	}

	/**
	 * Adds every entry whose hash starts with prefix, i.e. the sorted range [prefix, prefix + "{").
	 * '{' comes right after 'z' in ASCII, so it sorts above any valid geohash character.
	 */
	private void collect(String prefix, List<Entry<V>> out) {
		for (List<Entry<V>> bucket : byHash.subMap(prefix, prefix + "{").values()) {
			out.addAll(bucket);
		}
	}

	private static boolean inBox(Entry<?> e, double south, double west, double north, double east) {
		if (e.lat() < south || e.lat() > north) return false;
		return west <= east
				? e.lon() >= west && e.lon() <= east
				: e.lon() >= west || e.lon() <= east; // box crosses the antimeridian
	}

	/** Great-circle distance in meters, assuming a spherical Earth. */
	static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
		double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
		double dp = p2 - p1;
		double dl = Math.toRadians(lon2 - lon1);
		double a = Math.sin(dp / 2) * Math.sin(dp / 2)
				+ Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
		return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1, Math.sqrt(a)));
	}
} 