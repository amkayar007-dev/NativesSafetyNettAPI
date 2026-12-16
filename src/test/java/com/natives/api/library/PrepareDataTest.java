package com.natives.api.library;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs PrepareData.main on small hand-written inputs and checks the TSV it produces. */
class PrepareDataTest {

	@TempDir
	Path dir;

	private static String point(String id, String props, double lon, double lat) {
		return "{\"type\":\"Feature\",\"id\":\"" + id + "\",\"properties\":{" + props + "},"
				+ "\"geometry\":{\"type\":\"Point\",\"coordinates\":[" + lon + "," + lat + "]}}";
	}

	/** A square from (28.0, -26.2) to (28.2, -26.0), so its bounding-box centre is (28.1, -26.1). */
	private static String square(String id, String props) {
		return "{\"type\":\"Feature\",\"id\":\"" + id + "\",\"properties\":{" + props + "},"
				+ "\"geometry\":{\"type\":\"Polygon\",\"coordinates\":"
				+ "[[[28.0,-26.0],[28.2,-26.0],[28.2,-26.2],[28.0,-26.2],[28.0,-26.0]]]}}";
	}

	private List<String[]> run(List<String> places) throws IOException {
		return run(places, null);
	}

	private List<String[]> run(List<String> places, List<String> settlements) throws IOException {
		Path in = Files.write(dir.resolve("places.geojsonseq"), places);
		Path out = dir.resolve("places.tsv");
		if (settlements == null) {
			PrepareData.main(new String[]{in.toString(), out.toString()});
		} else {
			Path settlementsFile = Files.write(dir.resolve("settlements.geojsonseq"), settlements);
			PrepareData.main(new String[]{in.toString(), out.toString(), settlementsFile.toString()});
		}
		return Files.readAllLines(out).stream().map(line -> line.split("\t", -1)).toList();
	}

	@Test
	void writesSixTabSeparatedColumns() throws IOException {
		List<String[]> rows = run(List.of(
				point("n1", "\"name\":\"Mugg & Bean\",\"amenity\":\"cafe\"", 28.05, -26.1)));

		assertEquals(1, rows.size());
		assertEquals(List.of("n1", "Mugg & Bean", "cafe", "-26.100000", "28.050000", ""), List.of(rows.get(0)));
	}

	@Test
	void typeComesFromTheFirstCategoryKeyInPriorityOrder() throws IOException {
		List<String[]> rows = run(List.of(
				point("n1", "\"name\":\"A\",\"shop\":\"bakery\",\"amenity\":\"cafe\"", 28, -26),
				point("n2", "\"name\":\"B\",\"leisure\":\"park\"", 28, -26),
				point("n3", "\"name\":\"C\",\"healthcare\":\"clinic\"", 28, -26)));

		assertEquals("cafe", rows.get(0)[2]);
		assertEquals("park", rows.get(1)[2]);
		assertEquals("clinic", rows.get(2)[2]);
	}

	@Test
	void skipsFeaturesWithoutANameOrCategory() throws IOException {
		List<String[]> rows = run(List.of(
				point("n1", "\"amenity\":\"cafe\"", 28, -26),                  // no name
				point("n2", "\"name\":\"   \",\"amenity\":\"cafe\"", 28, -26), // blank name
				point("n3", "\"name\":\"Nothing Special\"", 28, -26),          // no category
				point("n4", "\"name\":\"Kept\",\"amenity\":\"cafe\"", 28, -26)));

		assertEquals(1, rows.size());
		assertEquals("Kept", rows.get(0)[1]);
	}

	@Test
	void skipsFeaturesWithoutAnIdOrGeometry() throws IOException {
		String noId = "{\"type\":\"Feature\",\"properties\":{\"name\":\"No Id\",\"amenity\":\"cafe\"},"
				+ "\"geometry\":{\"type\":\"Point\",\"coordinates\":[28,-26]}}";
		String noGeometry = "{\"type\":\"Feature\",\"id\":\"n2\","
				+ "\"properties\":{\"name\":\"No Geometry\",\"amenity\":\"cafe\"}}";
		String emptyCoordinates = "{\"type\":\"Feature\",\"id\":\"n3\","
				+ "\"properties\":{\"name\":\"Empty\",\"amenity\":\"cafe\"},"
				+ "\"geometry\":{\"type\":\"Point\",\"coordinates\":[]}}";

		assertTrue(run(List.of(noId, noGeometry, emptyCoordinates)).isEmpty());
	}

	@Test
	void skipsUnparseableLinesAndKeepsGoing() throws IOException {
		List<String[]> rows = run(List.of(
				"this is not json",
				"",
				point("n1", "\"name\":\"Kept\",\"amenity\":\"cafe\"", 28, -26)));

		assertEquals(1, rows.size());
		assertEquals("Kept", rows.get(0)[1]);
	}

	@Test
	void acceptsRecordSeparatorPrefixedLines() throws IOException {
		List<String[]> rows = run(List.of(
				"\u001E" + point("n1", "\"name\":\"Kept\",\"amenity\":\"cafe\"", 28, -26)));

		assertEquals(1, rows.size());
	}

	@Test
	void usesTheBoundingBoxCentreForPolygons() throws IOException {
		List<String[]> rows = run(List.of(square("w5", "\"name\":\"Mall\",\"shop\":\"mall\"")));

		assertEquals("-26.100000", rows.get(0)[3]);
		assertEquals("28.100000", rows.get(0)[4]);
	}

	@Test
	void convertsOsmiumAreaIdsBackToWayAndRelationIds() throws IOException {
		// libosmium: area id = 2 * wayId, or 2 * relationId + 1.
		List<String[]> rows = run(List.of(
				square("a200", "\"name\":\"From Way\",\"shop\":\"mall\""),
				square("a201", "\"name\":\"From Relation\",\"shop\":\"mall\"")));

		assertEquals("w100", rows.get(0)[0]);
		assertEquals("r100", rows.get(1)[0]);
	}

	@Test
	void keepsOnlyOneCopyOfAWayAndItsArea() throws IOException {
		List<String[]> rows = run(List.of(
				point("w100", "\"name\":\"The Way\",\"shop\":\"mall\"", 28, -26),
				square("a200", "\"name\":\"The Area\",\"shop\":\"mall\"")));

		assertEquals(1, rows.size());
		assertEquals("The Way", rows.get(0)[1]);
	}

	@Test
	void leavesNonNumericAreaIdsAlone() throws IOException {
		List<String[]> rows = run(List.of(point("axyz", "\"name\":\"Odd\",\"amenity\":\"cafe\"", 28, -26)));
		assertEquals("axyz", rows.get(0)[0]);
	}

	@Test
	void replacesTabsAndNewlinesInValues() throws IOException {
		List<String[]> rows = run(List.of(
				point("n1", "\"name\":\"Two\\tTabs\\nAnd Newline\",\"amenity\":\"cafe\"", 28, -26)));

		assertEquals(1, rows.size());
		assertEquals(6, rows.get(0).length);
		assertEquals("Two Tabs And Newline", rows.get(0)[1]);
	}

	@Test
	void addressTagsWinOverSettlements() throws IOException {
		List<String> settlements = List.of(
				point("n10", "\"name\":\"Rosebank\",\"place\":\"suburb\"", 28.04, -26.14));

		List<String[]> rows = run(List.of(
				point("n1", "\"name\":\"A\",\"amenity\":\"cafe\",\"addr:suburb\":\"Parktown\",\"addr:city\":\"Joburg\"",
						28.041, -26.141),
				point("n2", "\"name\":\"B\",\"amenity\":\"cafe\",\"addr:city\":\"Joburg\"", 28.041, -26.141)),
				settlements);

		assertEquals("Parktown", rows.get(0)[5]);
		assertEquals("Joburg", rows.get(1)[5]);
	}

	@Test
	void fallsBackToTheNearestSuburbThenCityThenNothing() throws IOException {
		List<String> settlements = List.of(
				point("n10", "\"name\":\"Rosebank\",\"place\":\"suburb\"", 28.04, -26.14),
				point("n11", "\"name\":\"Johannesburg\",\"place\":\"city\"", 28.0473, -26.2041));

		List<String[]> rows = run(List.of(
				point("n1", "\"name\":\"Near Suburb\",\"amenity\":\"cafe\"", 28.041, -26.141),  // ~0.2 km from Rosebank
				point("n2", "\"name\":\"Near City\",\"amenity\":\"cafe\"", 28.2, -26.3),        // >5 km from Rosebank, <40 km from the city
				point("n3", "\"name\":\"Middle Of Nowhere\",\"amenity\":\"cafe\"", 30.0, -20.0)),
				settlements);

		assertEquals("Rosebank", rows.get(0)[5]);
		assertEquals("Johannesburg", rows.get(1)[5]);
		assertEquals("", rows.get(2)[5]);
	}

	@Test
	void ignoresSettlementsOfOtherKinds() throws IOException {
		List<String> settlements = List.of(
				point("n10", "\"name\":\"Some Village\",\"place\":\"village\"", 28.041, -26.141));

		List<String[]> rows = run(List.of(
				point("n1", "\"name\":\"A\",\"amenity\":\"cafe\"", 28.041, -26.141)), settlements);

		assertEquals("", rows.get(0)[5]);
	}

	@Test
	void aMissingSettlementsFileJustMeansNoFallbackAreas() throws IOException {
		Path in = Files.write(dir.resolve("places.geojsonseq"),
				List.of(point("n1", "\"name\":\"A\",\"amenity\":\"cafe\"", 28, -26)));
		Path out = dir.resolve("places.tsv");

		PrepareData.main(new String[]{in.toString(), out.toString(), dir.resolve("nope.geojsonseq").toString()});

		assertEquals(1, Files.readAllLines(out).size());
	}
}
