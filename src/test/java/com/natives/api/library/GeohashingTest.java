package com.natives.api.library;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeohashingTest {

	private static final double EPS = 1e-9;

	@Test
	void encodeMatchesKnownReferenceValues() {
		assertEquals("u4pruydqqvj", Geohashing.encode(57.64911, 10.40744, 11));
		assertEquals("ezs42", Geohashing.encode(42.605, -5.603, 5));
	}

	@Test
	void encodeCornersAndOrigin() {
		assertEquals("s", Geohashing.encode(0, 0, 1));
		assertEquals("0", Geohashing.encode(-90, -180, 1));
		assertEquals("z", Geohashing.encode(90, 180, 1));
	}

	@Test
	void encodeLengthMatchesPrecision() {
		for (int p = 1; p <= Geohashing.MAX_PRECISION; p++) {
			assertEquals(p, Geohashing.encode(-26.2041, 28.0473, p).length());
		}
	}

	@Test
	void shorterHashIsAPrefixOfLongerHash() {
		String longer = Geohashing.encode(-26.2041, 28.0473, 9);
		for (int p = 1; p < 9; p++) {
			assertTrue(longer.startsWith(Geohashing.encode(-26.2041, 28.0473, p)));
		}
	}

	@Test
	void pointOnAGridLineBelongsToTheCellAboveAndEast() {
		// At precision 3 the longitude cells are 1.40625 degrees wide, so 0 is a grid line.
		Geohashing.BBox box = Geohashing.decodeBbox(Geohashing.encode(10, 0, 3));
		assertEquals(0.0, box.west(), EPS);
	}

	@Test
	void encodeRejectsOutOfRangeAndNaNCoordinates() {
		assertThrows(IllegalArgumentException.class, () -> Geohashing.encode(90.1, 0, 5));
		assertThrows(IllegalArgumentException.class, () -> Geohashing.encode(-90.1, 0, 5));
		assertThrows(IllegalArgumentException.class, () -> Geohashing.encode(0, 180.1, 5));
		assertThrows(IllegalArgumentException.class, () -> Geohashing.encode(0, -180.1, 5));
		assertThrows(IllegalArgumentException.class, () -> Geohashing.encode(Double.NaN, 0, 5));
		assertThrows(IllegalArgumentException.class, () -> Geohashing.encode(0, Double.NaN, 5));
	}

	@Test
	void encodeRejectsBadPrecision() {
		assertThrows(IllegalArgumentException.class, () -> Geohashing.encode(0, 0, 0));
		assertThrows(IllegalArgumentException.class, () -> Geohashing.encode(0, 0, Geohashing.MAX_PRECISION + 1));
	}

	@Test
	void decodeReturnsCellCentreAndHalfSizes() {
		Geohashing.Decoded d = Geohashing.decode("ezs42");
		// precision 5 = 13 lon bits and 12 lat bits, so cells are 360/8192 x 180/4096 degrees
		assertEquals(0.02197265625, d.latError(), EPS);
		assertEquals(0.02197265625, d.lonError(), EPS);
		assertTrue(Math.abs(d.lat() - 42.605) < d.latError());
		assertTrue(Math.abs(d.lon() - -5.603) < d.lonError());
	}

	@Test
	void decodeBboxOfPrecisionOneCell() {
		Geohashing.BBox box = Geohashing.decodeBbox("s");
		assertEquals(0.0, box.south(), EPS);
		assertEquals(0.0, box.west(), EPS);
		assertEquals(45.0, box.north(), EPS);
		assertEquals(45.0, box.east(), EPS);
	}

	@Test
	void decodedCellAlwaysContainsTheEncodedPoint() {
		double[][] points = {
				{0, 0}, {-26.2041, 28.0473}, {51.5074, -0.1278}, {35.6762, 139.6503},
				{-89.999, -179.999}, {89.999, 179.999}, {-33.9249, 18.4241}
		};
		for (int p = 1; p <= Geohashing.MAX_PRECISION; p++) {
			for (double[] pt : points) {
				Geohashing.BBox box = Geohashing.decodeBbox(Geohashing.encode(pt[0], pt[1], p));
				String msg = "point " + pt[0] + "," + pt[1] + " at precision " + p;
				assertTrue(pt[0] >= box.south() && pt[0] <= box.north(), msg);
				assertTrue(pt[1] >= box.west() && pt[1] <= box.east(), msg);
			}
		}
	}

	@Test
	void decodeRejectsInvalidHashes() {
		assertThrows(IllegalArgumentException.class, () -> Geohashing.decodeBbox(null));
		assertThrows(IllegalArgumentException.class, () -> Geohashing.decodeBbox(""));
		assertThrows(IllegalArgumentException.class, () -> Geohashing.decodeBbox("0".repeat(13)));
		// 'a', 'i', 'l' and 'o' are not in the geohash alphabet
		assertThrows(IllegalArgumentException.class, () -> Geohashing.decodeBbox("ezs4a"));
		assertThrows(IllegalArgumentException.class, () -> Geohashing.decodeBbox("ezs4\u00e9"));
	}

	@Test
	void middleCellHasEightDistinctNeighboursAtTheSamePrecision() {
		List<String> neighbours = Geohashing.neighbors("ezs42");
		assertEquals(8, neighbours.size());
		assertEquals(8, new HashSet<>(neighbours).size());
		assertFalse(neighbours.contains("ezs42"));
		for (String n : neighbours) {
			assertEquals(5, n.length());
		}
	}

	@Test
	void neighboursTouchTheOriginalCell() {
		Geohashing.Decoded self = Geohashing.decode("ezs42");
		for (String n : Geohashing.neighbors("ezs42")) {
			Geohashing.Decoded other = Geohashing.decode(n);
			assertTrue(Math.abs(other.lat() - self.lat()) <= 2 * self.latError() + EPS, n);
			assertTrue(Math.abs(other.lon() - self.lon()) <= 2 * self.lonError() + EPS, n);
		}
	}

	@Test
	void neighboursAreListedSouthRowFirst() {
		String hash = "ezs42";
		List<String> neighbours = Geohashing.neighbors(hash);
		double centreLat = Geohashing.decode(hash).lat();
		assertTrue(Geohashing.decode(neighbours.get(0)).lat() < centreLat);
		assertTrue(Geohashing.decode(neighbours.get(neighbours.size() - 1)).lat() > centreLat);
	}

	@Test
	void cellsOnTheTopOrBottomRowHaveFiveNeighbours() {
		assertEquals(5, Geohashing.neighbors(Geohashing.encode(89.99, 10, 3)).size());
		assertEquals(5, Geohashing.neighbors(Geohashing.encode(-89.99, 10, 3)).size());
	}

	@Test
	void neighboursWrapAroundTheAntimeridian() {
		List<String> east = Geohashing.neighbors(Geohashing.encode(10, 179.99, 3));
		assertTrue(east.stream().anyMatch(n -> Geohashing.decodeBbox(n).west() == -180.0));

		List<String> west = Geohashing.neighbors(Geohashing.encode(10, -179.99, 3));
		assertTrue(west.stream().anyMatch(n -> Geohashing.decodeBbox(n).east() == 180.0));
	}

	@Test
	void bboxToHashesCoversTheExpectedCells() {
		// 45 degree cells: lon -100..-20 spans columns 1..3, lat 10..60 spans rows 2..3
		List<String> cells = Geohashing.bboxToHashes(10, -100, 60, -20, 1);
		assertEquals(6, cells.size());
	}

	@Test
	void bboxToHashesIsSortedAndHasNoDuplicates() {
		List<String> cells = Geohashing.bboxToHashes(-26.5, 27.5, -25.5, 28.5, 5);
		List<String> sorted = new ArrayList<>(cells);
		sorted.sort(null);
		assertEquals(sorted, cells);
		assertEquals(cells.size(), new HashSet<>(cells).size());
	}

	@Test
	void bboxToHashesIncludesTheCellOfEveryPointInsideTheBox() {
		double south = -26.5, west = 27.5, north = -25.5, east = 28.5;
		List<String> cells = Geohashing.bboxToHashes(south, west, north, east, 5);
		double[][] points = {
				{south, west}, {south, east}, {north, west}, {north, east},
				{(south + north) / 2, (west + east) / 2}, {-26.2041, 28.0473}
		};
		for (double[] pt : points) {
			assertTrue(cells.contains(Geohashing.encode(pt[0], pt[1], 5)), pt[0] + "," + pt[1]);
		}
	}

	@Test
	void bboxCrossingTheAntimeridianCoversBothSides() {
		List<String> cells = Geohashing.bboxToHashes(0, 170, 10, -170, 2);
		assertTrue(cells.contains(Geohashing.encode(5, 175, 2)));
		assertTrue(cells.contains(Geohashing.encode(5, -175, 2)));
		assertFalse(cells.contains(Geohashing.encode(5, 0, 2)));
		assertEquals(cells.size(), new HashSet<>(cells).size());
	}

	@Test
	void bboxToHashesRejectsInvalidBoxes() {
		assertThrows(IllegalArgumentException.class, () -> Geohashing.bboxToHashes(10, 0, 5, 10, 3));
		assertThrows(IllegalArgumentException.class, () -> Geohashing.bboxToHashes(-91, 0, 5, 10, 3));
		assertThrows(IllegalArgumentException.class, () -> Geohashing.bboxToHashes(0, -181, 5, 10, 3));
		assertThrows(IllegalArgumentException.class, () -> Geohashing.bboxToHashes(0, 0, 5, 181, 3));
		assertThrows(IllegalArgumentException.class, () -> Geohashing.bboxToHashes(0, 0, 5, 10, 0));
	}

	@Test
	void bboxToHashesRefusesToReturnAbsurdlyManyCells() {
		assertThrows(IllegalArgumentException.class,
				() -> Geohashing.bboxToHashes(-90, -180, 90, 180, 6));
	}

	@Test
	void precisionForZeroSizeBoxUsesTheFinestPrecisionThatFitsTheBudget() {
		// a zero-size box can still straddle an edge, so it needs 2 x 2 = 4 cells
		assertEquals(Geohashing.MAX_PRECISION, Geohashing.precisionFor(0, 0, 4));
		assertEquals(1, Geohashing.precisionFor(0, 0, 3));
	}

	@Test
	void precisionForHugeBoxFallsBackToOne() {
		assertEquals(1, Geohashing.precisionFor(360, 180, 16));
	}

	@Test
	void smallerBoxesGetFinerOrEqualPrecision() {
		int small = Geohashing.precisionFor(0.001, 0.001, 16);
		int large = Geohashing.precisionFor(1, 1, 16);
		assertTrue(small >= large);
	}

	@Test
	void precisionForHonoursTheCellBudget() {
		double width = 0.5, height = 0.25;
		int budget = 16;
		int p = Geohashing.precisionFor(width, height, budget);
		if (p > 1) {
			double cols = Math.floor(width / (360.0 / (1L << ((5 * p + 1) / 2)))) + 2;
			double rows = Math.floor(height / (180.0 / (1L << ((5 * p) / 2)))) + 2;
			assertTrue(cols * rows <= budget);
		}
	}

	@Test
	void precisionForRejectsBadArguments() {
		assertThrows(IllegalArgumentException.class, () -> Geohashing.precisionFor(-1, 1, 16));
		assertThrows(IllegalArgumentException.class, () -> Geohashing.precisionFor(1, -1, 16));
		assertThrows(IllegalArgumentException.class, () -> Geohashing.precisionFor(Double.NaN, 1, 16));
		assertThrows(IllegalArgumentException.class, () -> Geohashing.precisionFor(1, 1, 0));
	}
}
