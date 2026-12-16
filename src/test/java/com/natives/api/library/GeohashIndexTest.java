package com.natives.api.library;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeohashIndexTest {

	private static final double JHB_LAT = -26.2041, JHB_LON = 28.0473;
	private static final double SANDTON_LAT = -26.1076, SANDTON_LON = 28.0567;
	private static final double PRETORIA_LAT = -25.7479, PRETORIA_LON = 28.2293;

	private GeohashIndex<String> index;

	@BeforeEach
	void setUp() {
		index = new GeohashIndex<>();
		index.add(JHB_LAT, JHB_LON, "Johannesburg");
		index.add(SANDTON_LAT, SANDTON_LON, "Sandton");
		index.add(PRETORIA_LAT, PRETORIA_LON, "Pretoria");
	}

	private static Set<String> values(List<GeohashIndex.Entry<String>> entries) {
		return entries.stream().map(GeohashIndex.Entry::value).collect(Collectors.toSet());
	}

	private static List<String> hitValues(List<GeohashIndex.Hit<String>> hits) {
		return hits.stream().map(h -> h.entry().value()).toList();
	}

	@Test
	void usesDefaultPrecisionUnlessTold() {
		assertEquals(GeohashIndex.DEFAULT_PRECISION, index.precision());
		assertEquals(6, new GeohashIndex<String>(6).precision());
	}

	@Test
	void constructorRejectsBadPrecision() {
		assertThrows(IllegalArgumentException.class, () -> new GeohashIndex<String>(0));
		assertThrows(IllegalArgumentException.class, () -> new GeohashIndex<String>(Geohashing.MAX_PRECISION + 1));
	}

	@Test
	void addIncreasesSize() {
		assertEquals(3, index.size());
		index.add(0, 0, "Null Island");
		assertEquals(4, index.size());
	}

	@Test
	void addRejectsInvalidCoordinates() {
		assertThrows(IllegalArgumentException.class, () -> index.add(91, 0, "bad"));
		assertThrows(IllegalArgumentException.class, () -> index.add(0, 181, "bad"));
		assertThrows(IllegalArgumentException.class, () -> index.add(Double.NaN, 0, "bad"));
		assertEquals(3, index.size());
	}

	@Test
	void addAllAddsEveryEntry() {
		GeohashIndex<String> other = new GeohashIndex<>();
		other.addAll(List.of(
				new GeohashIndex.Entry<>(1, 1, "a"),
				new GeohashIndex.Entry<>(2, 2, "b")));
		assertEquals(2, other.size());
	}

	@Test
	void removeTakesOutAMatchingEntry() {
		assertTrue(index.remove(SANDTON_LAT, SANDTON_LON, "Sandton"));
		assertEquals(2, index.size());
		assertFalse(values(index.queryBbox(-26.3, 27.9, -26.0, 28.2)).contains("Sandton"));
	}

	@Test
	void removeReturnsFalseWhenNothingMatches() {
		assertFalse(index.remove(0, 0, "nothing"));
		assertFalse(index.remove(SANDTON_LAT, SANDTON_LON, "wrong value"));
		assertEquals(3, index.size());
	}

	@Test
	void removeTakesOutOnlyOneOfTwoEqualEntries() {
		index.add(JHB_LAT, JHB_LON, "Johannesburg");
		assertEquals(4, index.size());

		assertTrue(index.remove(JHB_LAT, JHB_LON, "Johannesburg"));

		assertEquals(3, index.size());
		assertEquals(1, index.queryNearby(JHB_LAT, JHB_LON, 1).size());
	}

	@Test
	void queryCellReturnsEntriesInsideThatCell() {
		GeohashIndex<String> coarse = new GeohashIndex<>(5);
		coarse.add(JHB_LAT, JHB_LON, "Johannesburg");
		coarse.add(PRETORIA_LAT, PRETORIA_LON, "Pretoria");

		String cell = Geohashing.encode(JHB_LAT, JHB_LON, 5);
		assertEquals(Set.of("Johannesburg"), values(coarse.queryCell(cell)));

		// A shorter prefix is a bigger cell that still contains the point.
		assertTrue(values(coarse.queryCell(cell.substring(0, 2))).contains("Johannesburg"));
	}

	@Test
	void queryCellRejectsBadPrefixes() {
		GeohashIndex<String> coarse = new GeohashIndex<>(5);
		assertThrows(IllegalArgumentException.class, () -> coarse.queryCell("u4pruy")); // longer than the index
		assertThrows(IllegalArgumentException.class, () -> coarse.queryCell("abc"));    // invalid characters
		assertThrows(IllegalArgumentException.class, () -> coarse.queryCell(""));
	}

	@Test
	void queryBboxReturnsOnlyEntriesInsideTheBox() {
		Set<String> found = values(index.queryBbox(-26.3, 27.9, -26.0, 28.2));
		assertEquals(Set.of("Johannesburg", "Sandton"), found);
	}

	@Test
	void queryBboxIncludesPointsOnTheEdge() {
		index.add(10, 20, "edge");
		assertTrue(values(index.queryBbox(10, 19, 11, 21)).contains("edge"));
		assertTrue(values(index.queryBbox(9, 20, 10, 21)).contains("edge"));
	}

	@Test
	void queryBboxHandlesAntimeridianCrossing() {
		GeohashIndex<String> idx = new GeohashIndex<>();
		idx.add(0, 175, "east");
		idx.add(0, -175, "west");
		idx.add(0, 0, "middle");

		Set<String> found = values(idx.queryBbox(-5, 170, 5, -170));

		assertEquals(Set.of("east", "west"), found);
	}

	@Test
	void queryNearbyReturnsNearestFirstWithinRadius() {
		List<GeohashIndex.Hit<String>> hits = index.queryNearby(JHB_LAT, JHB_LON, 20_000);

		assertEquals(List.of("Johannesburg", "Sandton"), hitValues(hits));
		assertEquals(0.0, hits.get(0).distanceMeters(), 1e-6);
		assertTrue(hits.get(1).distanceMeters() > 5_000 && hits.get(1).distanceMeters() < 20_000);
	}

	@Test
	void queryNearbyWithLargerRadiusFindsEverything() {
		assertEquals(List.of("Johannesburg", "Sandton", "Pretoria"),
				hitValues(index.queryNearby(JHB_LAT, JHB_LON, 100_000)));
	}

	@Test
	void queryNearbyHonoursLimit() {
		List<GeohashIndex.Hit<String>> hits = index.queryNearby(JHB_LAT, JHB_LON, 100_000, 2);
		assertEquals(List.of("Johannesburg", "Sandton"), hitValues(hits));
	}

	@Test
	void queryNearbyWithZeroRadiusFindsOnlyExactMatches() {
		assertEquals(List.of("Johannesburg"), hitValues(index.queryNearby(JHB_LAT, JHB_LON, 0)));
		assertTrue(index.queryNearby(0, 0, 0).isEmpty());
	}

	@Test
	void queryNearbyRejectsBadArguments() {
		assertThrows(IllegalArgumentException.class, () -> index.queryNearby(91, 0, 100));
		assertThrows(IllegalArgumentException.class, () -> index.queryNearby(0, 181, 100));
		assertThrows(IllegalArgumentException.class, () -> index.queryNearby(Double.NaN, 0, 100));
		assertThrows(IllegalArgumentException.class, () -> index.queryNearby(0, 0, -1));
		assertThrows(IllegalArgumentException.class, () -> index.queryNearby(0, 0, Double.NaN));
		assertThrows(IllegalArgumentException.class, () -> index.queryNearby(0, 0, Double.POSITIVE_INFINITY));
		assertThrows(IllegalArgumentException.class, () -> index.queryNearby(0, 0, 100, 0));
	}

	@Test
	void queryNearbyFindsPointsAcrossTheAntimeridian() {
		GeohashIndex<String> idx = new GeohashIndex<>();
		idx.add(0, 179.9995, "east side");
		idx.add(0, -179.9995, "west side");

		List<String> found = hitValues(idx.queryNearby(0, 180, 500));

		assertEquals(Set.of("east side", "west side"), new HashSet<>(found));
	}

	@Test
	void queryNearbyNearAPoleSearchesEveryLongitude() {
		GeohashIndex<String> idx = new GeohashIndex<>();
		idx.add(89.99, 0, "prime meridian side");
		idx.add(89.99, 180, "antimeridian side");

		List<String> found = hitValues(idx.queryNearby(90, 0, 5_000));

		assertEquals(Set.of("prime meridian side", "antimeridian side"), new HashSet<>(found));
	}

	@Test
	void queryNearbyMatchesBruteForceOnRandomPoints() {
		Random rnd = new Random(42);
		GeohashIndex<Integer> idx = new GeohashIndex<>();
		List<double[]> points = new ArrayList<>();
		for (int i = 0; i < 3000; i++) {
			double lat = -90 + rnd.nextDouble() * 180;
			double lon = -180 + rnd.nextDouble() * 360;
			idx.add(lat, lon, i);
			points.add(new double[]{lat, lon});
		}

		for (int q = 0; q < 200; q++) {
			double lat = -90 + rnd.nextDouble() * 180;
			double lon = -180 + rnd.nextDouble() * 360;
			double radius = rnd.nextDouble() * 2_000_000;

			Set<Integer> expected = new HashSet<>();
			for (int i = 0; i < points.size(); i++) {
				double[] p = points.get(i);
				if (GeohashIndex.haversineMeters(lat, lon, p[0], p[1]) <= radius) {
					expected.add(i);
				}
			}
			Set<Integer> actual = idx.queryNearby(lat, lon, radius).stream()
					.map(h -> h.entry().value())
					.collect(Collectors.toSet());

			assertEquals(expected, actual, "query " + lat + "," + lon + " r=" + radius);
		}
	}

	@Test
	void haversineKnownDistances() {
		// One degree of latitude on a sphere of this radius.
		assertEquals(111_195.08, GeohashIndex.haversineMeters(0, 0, 1, 0), 0.5);
		// Half the circumference between antipodal points.
		assertEquals(Math.PI * 6_371_008.8, GeohashIndex.haversineMeters(0, 0, 0, 180), 1.0);
		assertEquals(0.0, GeohashIndex.haversineMeters(JHB_LAT, JHB_LON, JHB_LAT, JHB_LON), 1e-9);
	}

	@Test
	void haversineIsSymmetric() {
		double ab = GeohashIndex.haversineMeters(JHB_LAT, JHB_LON, PRETORIA_LAT, PRETORIA_LON);
		double ba = GeohashIndex.haversineMeters(PRETORIA_LAT, PRETORIA_LON, JHB_LAT, JHB_LON);
		assertEquals(ab, ba, 1e-6);
	}
}
