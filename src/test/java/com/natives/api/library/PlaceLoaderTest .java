package com.natives.api.library;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlaceLoaderTest {

	@TempDir
	Path dir;

	private Path write(String... lines) throws IOException {
		return Files.write(dir.resolve("places.tsv"), List.of(lines));
	}

	@Test
	void loadsWellFormedLines() throws IOException {
		Path file = write(
				"n1\tMugg & Bean\tcafe\t-26.100000\t28.050000\tSandton",
				"w2\tSpar\tsupermarket\t-26.200000\t28.040000\tRosebank");

		List<Place> places = PlaceLoader.load(file);

		assertEquals(2, places.size());
		Place first = places.get(0);
		assertEquals("n1", first.id());
		assertEquals("Mugg & Bean", first.name());
		assertEquals("cafe", first.type());
		assertEquals(-26.1, first.lat(), 1e-9);
		assertEquals(28.05, first.lon(), 1e-9);
		assertEquals("Sandton", first.area());
	}

	@Test
	void keepsAPlaceWhoseAreaColumnIsEmpty() throws IOException {
		Path file = write("n1\tMugg & Bean\tcafe\t-26.1\t28.05\t");

		List<Place> places = PlaceLoader.load(file);

		assertEquals(1, places.size());
		assertEquals("", places.get(0).area());
	}

	@Test
	void skipsLinesWithTheWrongNumberOfColumns() throws IOException {
		Path file = write(
				"n1\tMugg & Bean\tcafe\t-26.1\t28.05",              // 5 columns
				"n2\tSpar\tsupermarket\t-26.2\t28.04\tRosebank\textra", // 7 columns
				"n3\tKFC\trestaurant\t-26.3\t28.03\tAlberton");

		List<Place> places = PlaceLoader.load(file);

		assertEquals(1, places.size());
		assertEquals("KFC", places.get(0).name());
	}

	@Test
	void skipsLinesWithUnparseableCoordinates() throws IOException {
		Path file = write(
				"n1\tMugg & Bean\tcafe\tnorth\t28.05\tSandton",
				"n2\tSpar\tsupermarket\t-26.2\teast\tRosebank",
				"n3\tKFC\trestaurant\t-26.3\t28.03\tAlberton");

		List<Place> places = PlaceLoader.load(file);

		assertEquals(List.of("KFC"), places.stream().map(Place::name).toList());
	}

	@Test
	void skipsLinesWithOutOfRangeOrNonFiniteCoordinates() throws IOException {
		Path file = write(
				"n1\tA\tcafe\t91\t28\t",
				"n2\tB\tcafe\t-26\t181\t",
				"n3\tC\tcafe\tNaN\t28\t",
				"n4\tD\tcafe\tInfinity\t28\t",
				"n5\tKept\tcafe\t-26\t28\t");

		List<Place> places = PlaceLoader.load(file);

		assertEquals(List.of("Kept"), places.stream().map(Place::name).toList());
	}

	@Test
	void acceptsCoordinatesOnTheEdgeOfTheRange() throws IOException {
		Path file = write(
				"n1\tNorth Pole\tcafe\t90\t180\t",
				"n2\tSouth Pole\tcafe\t-90\t-180\t");

		assertEquals(2, PlaceLoader.load(file).size());
	}

	@Test
	void ignoresBlankLines() throws IOException {
		Path file = write(
				"",
				"n1\tMugg & Bean\tcafe\t-26.1\t28.05\tSandton",
				"");

		assertEquals(1, PlaceLoader.load(file).size());
	}

	@Test
	void emptyFileGivesAnEmptyList() throws IOException {
		assertTrue(PlaceLoader.load(write()).isEmpty());
	}

	@Test
	void preservesNonAsciiNames() throws IOException {
		Path file = write("n1\tCaf\u00e9 Noir\tcafe\t-26.1\t28.05\tMelville");
		assertEquals("Caf\u00e9 Noir", PlaceLoader.load(file).get(0).name());
	}

	@Test
	void returnedListCannotBeModified() throws IOException {
		List<Place> places = PlaceLoader.load(write("n1\tMugg & Bean\tcafe\t-26.1\t28.05\tSandton"));
		assertThrows(UnsupportedOperationException.class, () -> places.add(places.get(0)));
	}

	@Test
	void missingFileThrowsIOException() {
		assertThrows(IOException.class, () -> PlaceLoader.load(dir.resolve("does-not-exist.tsv")));
	}
}
