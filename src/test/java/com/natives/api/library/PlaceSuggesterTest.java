package com.natives.api.library;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlaceSuggesterTest {

	// Reference points for distance ranking.
	private static final double JHB_LAT = -26.2041, JHB_LON = 28.0473;
	private static final double PRETORIA_LAT = -25.7479, PRETORIA_LON = 28.2293;

	private static int nextId = 0;

	private static Place place(String name, String area) {
		return place(name, JHB_LAT, JHB_LON, area);
	}

	private static Place place(String name, double lat, double lon, String area) {
		return new Place("n" + nextId++, name, "cafe", lat, lon, area);
	}

	private static List<String> names(List<Place> places) {
		return places.stream().map(Place::name).toList();
	}

	@Test
	void matchesEachQueryWordAsAPrefixOfSomeNameWord() {
		PlaceSuggester s = new PlaceSuggester(List.of(place("Mugg & Bean", "Sandton")));

		assertEquals(List.of("Mugg & Bean"), names(s.suggest("mug bea", null, null, 10)));
		assertEquals(List.of("Mugg & Bean"), names(s.suggest("bean mugg", null, null, 10)));
		assertEquals(List.of("Mugg & Bean"), names(s.suggest("b mu", null, null, 10)));
	}

	@Test
	void everyQueryWordMustMatch() {
		PlaceSuggester s = new PlaceSuggester(List.of(place("Mugg & Bean", "Sandton")));
		assertTrue(s.suggest("mug pizza", null, null, 10).isEmpty());
	}

	@Test
	void queryWordMustBeAPrefixNotJustASubstring() {
		PlaceSuggester s = new PlaceSuggester(List.of(place("Mugg & Bean", "Sandton")));
		assertTrue(s.suggest("ugg", null, null, 10).isEmpty());
	}

	@Test
	void ignoresCaseAccentsAndApostrophes() {
		PlaceSuggester s = new PlaceSuggester(List.of(
				place("Nando's", "Rosebank"),
				place("Caf\u00e9 Noir", "Melville"),
				place("Pick n Pay", "Sandton")));

		assertEquals(List.of("Nando's"), names(s.suggest("NANDOS", null, null, 10)));
		assertEquals(List.of("Nando's"), names(s.suggest("nando\u2019s", null, null, 10)));
		assertEquals(List.of("Caf\u00e9 Noir"), names(s.suggest("cafe", null, null, 10)));
		assertEquals(List.of("Caf\u00e9 Noir"), names(s.suggest("caf\u00e9 no", null, null, 10)));
	}

	@Test
	void blankOrNullQueriesAndBadLimitsReturnNothing() {
		PlaceSuggester s = new PlaceSuggester(List.of(place("Mugg & Bean", "Sandton")));

		assertTrue(s.suggest(null, null, null, 10).isEmpty());
		assertTrue(s.suggest("", null, null, 10).isEmpty());
		assertTrue(s.suggest("   ", null, null, 10).isEmpty());
		assertTrue(s.suggest("&", null, null, 10).isEmpty());
		assertTrue(s.suggest("mugg", null, null, 0).isEmpty());
		assertTrue(s.suggest("mugg", null, null, -1).isEmpty());
	}

	@Test
	void respectsLimit() {
		PlaceSuggester s = new PlaceSuggester(List.of(
				place("Spar A", "x"), place("Spar B", "x"), place("Spar C", "x")));

		assertEquals(2, s.suggest("spar", null, null, 2).size());
		assertEquals(3, s.suggest("spar", null, null, 50).size());
	}

	@Test
	void namesStartingWithTheWholeQueryComeFirst() {
		PlaceSuggester s = new PlaceSuggester(List.of(
				place("Alpha Bean", "x"),
				place("Bean Counter", "x")));

		// "Alpha Bean" would win alphabetically, but only "Bean Counter" starts with the query.
		assertEquals(List.of("Bean Counter", "Alpha Bean"), names(s.suggest("bean", null, null, 10)));
	}

	@Test
	void withoutALocationTiesAreAlphabetical() {
		PlaceSuggester s = new PlaceSuggester(List.of(
				place("Zeta Pharmacy", "x"),
				place("Alpha Pharmacy", "x")));

		assertEquals(List.of("Alpha Pharmacy", "Zeta Pharmacy"), names(s.suggest("pharmacy", null, null, 10)));
	}

	@Test
	void withALocationNearerPlacesComeFirst() {
		PlaceSuggester s = new PlaceSuggester(List.of(
				place("Alpha Pharmacy", PRETORIA_LAT, PRETORIA_LON, "Pretoria"),
				place("Zeta Pharmacy", JHB_LAT, JHB_LON, "Johannesburg")));

		assertEquals(List.of("Zeta Pharmacy", "Alpha Pharmacy"),
				names(s.suggest("pharmacy", JHB_LAT, JHB_LON, 10)));
		assertEquals(List.of("Alpha Pharmacy", "Zeta Pharmacy"),
				names(s.suggest("pharmacy", PRETORIA_LAT, PRETORIA_LON, 10)));
	}

	@Test
	void prefixMatchStillBeatsDistance() {
		PlaceSuggester s = new PlaceSuggester(List.of(
				place("Cafe Bean", JHB_LAT, JHB_LON, "near"),
				place("Bean Counter", PRETORIA_LAT, PRETORIA_LON, "far")));

		assertEquals(List.of("Bean Counter", "Cafe Bean"), names(s.suggest("bean", JHB_LAT, JHB_LON, 10)));
	}

	@Test
	void locationIsIgnoredUnlessBothCoordinatesAreGiven() {
		PlaceSuggester s = new PlaceSuggester(List.of(
				place("Alpha Pharmacy", PRETORIA_LAT, PRETORIA_LON, "Pretoria"),
				place("Zeta Pharmacy", JHB_LAT, JHB_LON, "Johannesburg")));

		assertEquals(List.of("Alpha Pharmacy", "Zeta Pharmacy"), names(s.suggest("pharmacy", JHB_LAT, null, 10)));
		assertEquals(List.of("Alpha Pharmacy", "Zeta Pharmacy"), names(s.suggest("pharmacy", null, JHB_LON, 10)));
	}

	@Test
	void identicalNamesAreOrderedByArea() {
		PlaceSuggester s = new PlaceSuggester(List.of(
				place("Spar", "Rosebank"),
				place("Spar", "Alberton")));

		List<Place> result = s.suggest("spar", null, null, 10);

		assertEquals("Alberton", result.get(0).area());
		assertEquals("Rosebank", result.get(1).area());
	}

	@Test
	void aPlaceWithARepeatedWordIsReturnedOnce() {
		PlaceSuggester s = new PlaceSuggester(List.of(place("Bean Bean Bean", "x")));
		assertEquals(1, s.suggest("bean", null, null, 10).size());
	}

	@Test
	void emptyIndexReturnsNothing() {
		PlaceSuggester s = new PlaceSuggester(List.of());
		assertEquals(0, s.size());
		assertTrue(s.suggest("anything", null, null, 10).isEmpty());
	}

	@Test
	void sizeCountsPlaces() {
		assertEquals(2, new PlaceSuggester(List.of(place("A", "x"), place("B", "x"))).size());
	}

	@Test
	void tokenizeLowercasesStripsAccentsAndSplitsOnPunctuation() {
		assertArrayEquals(new String[]{"mugg", "bean"}, PlaceSuggester.tokenize("Mugg & Bean"));
		assertArrayEquals(new String[]{"nandos"}, PlaceSuggester.tokenize("Nando's"));
		assertArrayEquals(new String[]{"nandos"}, PlaceSuggester.tokenize("Nando\u2019s"));
		assertArrayEquals(new String[]{"cafe"}, PlaceSuggester.tokenize("Caf\u00e9"));
		assertArrayEquals(new String[]{"route", "66", "diner"}, PlaceSuggester.tokenize("Route-66  Diner!"));
	}

	@Test
	void tokenizeHandlesNullAndPunctuationOnly() {
		assertEquals(0, PlaceSuggester.tokenize(null).length);
		assertEquals(0, PlaceSuggester.tokenize("").length);
		assertEquals(0, PlaceSuggester.tokenize(" & - ").length);
	}
}
