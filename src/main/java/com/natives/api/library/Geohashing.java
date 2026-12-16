package com.natives.api.library;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Minimal geohash library: encode, decode, neighbors and bbox covering.
 *
 * <p>The grid is implicit. A geohash is the interleaved (lonIdx, latIdx) pair of a cell
 * in a 2^lonBits x 2^latBits grid over [-180, 180] x [-90, 90]. Bits alternate
 * lon, lat, lon, lat... starting with lon, so lonBits = ceil(5p / 2) and
 * latBits = floor(5p / 2) for precision p.
 *
 * <p>A coordinate exactly on a grid line belongs to the cell above / east of that line
 * (lon = 180 and lat = 90 belong to the last cell).
 */
public final class Geohashing {

	/** 12 * 5 = 60 bits fits in a long; 13 would not. */
	public static final int MAX_PRECISION = 12;

	private static final int MAX_CELLS = 100_000;

	private static final char[] BASE32 = "0123456789bcdefghjkmnpqrstuvwxyz".toCharArray();
	private static final int[] DECODE = new int[128];

	static {
		Arrays.fill(DECODE, -1);
		for (int i = 0; i < BASE32.length; i++) {
			DECODE[BASE32[i]] = i;
		}
	}

	private Geohashing() {}

	public record BBox(double south, double west, double north, double east) {}

	/** Cell center plus half-width / half-height (the error margins). */
	public record Decoded(double lat, double lon, double latError, double lonError) {}

	/** A cell as grid indices, plus the number of bits per axis. */
	private record Cell(long lonIdx, long latIdx, int lonBits, int latBits) {}

	public static String encode(double latitude, double longitude, int precision) {
		checkPrecision(precision);
		// Written as !(in range) so NaN is rejected too.
		if (!(latitude >= -90 && latitude <= 90) || !(longitude >= -180 && longitude <= 180)) {
			throw new IllegalArgumentException("coordinate out of range");
		}

		double lonMin = -180, lonMax = 180;
		double latMin = -90, latMax = 90;
		StringBuilder sb = new StringBuilder(precision);
		boolean isLon = true;
		int ch = 0, bit = 0;

		while (sb.length() < precision) {
			if (isLon) {
				double mid = (lonMin + lonMax) / 2;
				if (longitude >= mid) {
					ch = (ch << 1) | 1;
					lonMin = mid;
				} else {
					ch <<= 1;
					lonMax = mid;
				}
			} else {
				double mid = (latMin + latMax) / 2;
				if (latitude >= mid) {
					ch = (ch << 1) | 1;
					latMin = mid;
				} else {
					ch <<= 1;
					latMax = mid;
				}
			}
			isLon = !isLon;

			if (++bit == 5) {
				sb.append(BASE32[ch]);
				bit = 0;
				ch = 0;
			}
		}
		return sb.toString();
	}

	public static BBox decodeBbox(String hash) {
		Cell c = parse(hash);
		double width = 360.0 / (1L << c.lonBits());   // exact: power-of-two scaling
		double height = 180.0 / (1L << c.latBits());
		double west = -180 + c.lonIdx() * width;
		double south = -90 + c.latIdx() * height;
		return new BBox(south, west, south + height, west + width);
	}

	public static Decoded decode(String hash) {
		BBox b = decodeBbox(hash);
		return new Decoded(
				(b.south() + b.north()) / 2,
				(b.west() + b.east()) / 2,
				(b.north() - b.south()) / 2,
				(b.east() - b.west()) / 2);
	}

	/**
	 * Up to 8 adjacent cells at the same precision, south row first, west to east.
	 * Longitude wraps around the antimeridian; latitude does not, so cells on the
	 * top or bottom row return 5 neighbors.
	 */
	public static List<String> neighbors(String hash) {
		Cell c = parse(hash);
		long lonSize = 1L << c.lonBits();
		long latSize = 1L << c.latBits();
		List<String> out = new ArrayList<>(8);

		for (long dLat = -1; dLat <= 1; dLat++) {
			long lat = c.latIdx() + dLat;
			if (lat < 0 || lat >= latSize) continue;   // poles are hard edges
			for (long dLon = -1; dLon <= 1; dLon++) {
				if (dLat == 0 && dLon == 0) continue;
				long lon = Math.floorMod(c.lonIdx() + dLon, lonSize);
				out.add(toHash(lon, lat, c.lonBits(), c.latBits(), hash.length()));
			}
		}
		return out;
	}

	/**
	 * Every cell at the given precision that overlaps the box, sorted.
	 * If west > east the box is treated as crossing the antimeridian.
	 * The result over-covers: filter the points inside the cells afterwards.
	 */
	public static List<String> bboxToHashes(double south, double west, double north, double east, int precision) {
		checkPrecision(precision);
		if (!(south <= north)) {
			throw new IllegalArgumentException("south must be <= north");
		}
		if (!(south >= -90 && north <= 90 && west >= -180 && west <= 180 && east >= -180 && east <= 180)) {
			throw new IllegalArgumentException("coordinates out of range");
		}

		List<String> out = new ArrayList<>();
		if (west <= east) {
			cover(south, west, north, east, precision, out);
		} else {
			// Crosses the antimeridian: cover each side separately.
			cover(south, west, north, 180, precision, out);
			cover(south, -180, north, east, precision, out);
		}
		Collections.sort(out);
		return out;
	}

	/**
	 * The finest precision (1..MAX_PRECISION) at which a box of widthDeg x heightDeg
	 * touches at most cellBudget cells, assuming it straddles cell edges (worst case).
	 * Returns 1 if even that needs more cells; the caller caps the result at its own precision.
	 */
	public static int precisionFor(double widthDeg, double heightDeg, int cellBudget) {
		if (!(widthDeg >= 0) || !(heightDeg >= 0)) {
			throw new IllegalArgumentException("width and height must be >= 0");
		}
		if (cellBudget < 1) {
			throw new IllegalArgumentException("cellBudget must be >= 1");
		}
		for (int p = MAX_PRECISION; p > 1; p--) {
			double cellW = 360.0 / (1L << lonBits(p));
			double cellH = 180.0 / (1L << latBits(p));
			// +2 because a box can straddle a cell edge at both ends.
			double cols = Math.floor(widthDeg / cellW) + 2;
			double rows = Math.floor(heightDeg / cellH) + 2;
			if (cols * rows <= cellBudget) return p;
		}
		return 1;
	}

	private static void cover(double south, double west, double north, double east,
							  int precision, List<String> out) {
		int lonBits = lonBits(precision);
		int latBits = latBits(precision);
		long lonSize = 1L << lonBits;
		long latSize = 1L << latBits;

		long lonMin = toIdx(west, -180, 360, lonSize);
		long lonMax = toIdx(east, -180, 360, lonSize);
		long latMin = toIdx(south, -90, 180, latSize);
		long latMax = toIdx(north, -90, 180, latSize);

		long count = (lonMax - lonMin + 1) * (latMax - latMin + 1);
		if (out.size() + count > MAX_CELLS) {
			throw new IllegalArgumentException(
					"box needs " + count + " cells at precision " + precision + "; use a lower precision");
		}

		for (long lon = lonMin; lon <= lonMax; lon++) {
			for (long lat = latMin; lat <= latMax; lat++) {
				out.add(toHash(lon, lat, lonBits, latBits, precision));
			}
		}
	}

	/** Grid index of the cell containing v, using the same "on a line goes up" rule as encode(). */
	private static long toIdx(double v, double min, double range, long size) {
		double cell = range / size;   // exact: range is scaled by a power of two
		long i = (long) Math.floor((v - min) / cell);
		i = Math.min(Math.max(i, 0), size - 1);   // v == max (180 / 90) stays in the last cell

		// The division can round across a grid line for values a hair away from it.
		// Cell edges (min + k * cell) are exact, so check against them and step if needed.
		if (i > 0 && v < min + i * cell) {
			i--;
		} else if (i < size - 1 && v >= min + (i + 1) * cell) {
			i++;
		}
		return i;
	}

	private static void checkPrecision(int precision) {
		if (precision < 1 || precision > MAX_PRECISION) {
			throw new IllegalArgumentException("precision must be 1.." + MAX_PRECISION);
		}
	}

	private static int lonBits(int precision) {
		return (5 * precision + 1) / 2;
	}

	private static int latBits(int precision) {
		return (5 * precision) / 2;
	}

	/** Hash string to (lonIdx, latIdx, bit counts). The only place bits are de-interleaved. */
	private static Cell parse(String hash) {
		if (hash == null || hash.isEmpty() || hash.length() > MAX_PRECISION) {
			throw new IllegalArgumentException("geohash length must be 1.." + MAX_PRECISION);
		}
		long lonIdx = 0, latIdx = 0;
		int lonBits = 0, latBits = 0;
		boolean isLon = true;

		for (int k = 0; k < hash.length(); k++) {
			char c = hash.charAt(k);
			int v = c < DECODE.length ? DECODE[c] : -1;
			if (v < 0) {
				throw new IllegalArgumentException("invalid geohash character '" + c + "' at position " + k);
			}
			for (int j = 4; j >= 0; j--) {
				long bit = (v >> j) & 1;
				if (isLon) {
					lonIdx = (lonIdx << 1) | bit;
					lonBits++;
				} else {
					latIdx = (latIdx << 1) | bit;
					latBits++;
				}
				isLon = !isLon;
			}
		}
		return new Cell(lonIdx, latIdx, lonBits, latBits);
	}

	/** (lonIdx, latIdx) to hash string: interleave the bits MSB first, then emit 5 bits per char. */
	private static String toHash(long lonIdx, long latIdx, int lonBits, int latBits, int precision) {
		long z = 0;
		int l = lonBits - 1, t = latBits - 1;
		boolean isLon = true;
		for (int n = 0; n < lonBits + latBits; n++) {
			z <<= 1;
			if (isLon) z |= (lonIdx >> l--) & 1;
			else       z |= (latIdx >> t--) & 1;
			isLon = !isLon;
		}

		StringBuilder sb = new StringBuilder(precision);
		for (int i = 0; i < precision; i++) {
			int shift = 5 * (precision - 1 - i);
			sb.append(BASE32[(int) ((z >> shift) & 31)]);
		}
		return sb.toString();
	}

	public static void main(String[] args) {
		String hash = encode(57.64911, 10.40744, 11);
		System.out.println(hash);
		System.out.println(decode(hash));
		System.out.println(decodeBbox(hash));
		System.out.println("neighbors: " + neighbors(hash));
		System.out.println("bbox cover: " + bboxToHashes(10, -100, 60, -20, 1));
	}
}