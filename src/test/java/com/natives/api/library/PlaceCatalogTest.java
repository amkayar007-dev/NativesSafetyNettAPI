package com.natives.api.library;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlaceCatalogTest {

	private PlaceCatalog catalog;

	@BeforeEach
	void setUp() {
		catalog = new PlaceCatalog(List.of(
				new Place("n1", "Nando's", "restaurant", -26.10, 28.05, "Sandton"),
				new Place("n2", "Nando's", "restaurant", -25.75, 28.23, "Pretoria"),
				new Place("n3", "Spar", "supermarket", -26.20, 28.04, ""),
				new Place("n4", "Mugg & Bean", "cafe", -26.1002, 28.0502, "Sandton")));
	}

	private static List<String> ids(List<GeohashIndex.Hit<Place>> hits) {
		return hits.stream().map(h -> h.entry().value().id()).toList();
	}

	@Test
	void sizeCountsAllPlaces() {
		assertEquals(4, catalog.size());
		assertEquals(0, new PlaceCatalog(List.of()).size());
	}

	@Test
	void suggestDelegatesToTheSuggester() {
		assertEquals(List.of("Mugg & Bean"),
				catalog.suggest("mug bea", null, null, 10).stream().map(Place::name).toList());
	}

	@Test
	void byIdFindsKnownPlacesOnly() {
		assertEquals("Spar", catalog.byId("n3").orElseThrow().name());
		assertTrue(catalog.byId("nope").isEmpty());
	}

	@Test
	void duplicateIdsKeepTheFirstPlace() {
		PlaceCatalog dup = new PlaceCatalog(List.of(
				new Place("n1", "First", "cafe", 0, 0, ""),
				new Place("n1", "Second", "cafe", 1, 1, "")));
		assertEquals("First", dup.byId("n1").orElseThrow().name());
	}

	@Test
	void nearbyReturnsNearestFirstWithinRadius() {
		List<GeohashIndex.Hit<Place>> hits = catalog.nearby(-26.10, 28.05, 1_000, null, 10);

		assertEquals(List.of("n1", "n4"), ids(hits));
		assertEquals(0.0, hits.get(0).distanceMeters(), 1e-6);
	}

	@Test
	void nearbyHonoursLimitWithAndWithoutTypeFilter() {
		assertEquals(List.of("n1"), ids(catalog.nearby(-26.10, 28.05, 20_000, null, 1)));
		assertEquals(List.of("n1"), ids(catalog.nearby(-26.10, 28.05, 20_000, "restaurant", 1)));
	}

	@Test
	void nearbyTypeFilterIgnoresCaseAndSurroundingSpaces() {
		assertEquals(List.of("n4"), ids(catalog.nearby(-26.10, 28.05, 20_000, " Cafe ", 10)));
	}

	@Test
	void nearbyBlankTypeMeansNoFilter() {
		assertEquals(2, catalog.nearby(-26.10, 28.05, 1_000, "  ", 10).size());
	}

	@Test
	void nearbyTypeFilterAppliesBeforeTheLimit() {
		// The nearest place is a restaurant, but the one cafe must still be returned.
		assertEquals(List.of("n4"), ids(catalog.nearby(-26.10, 28.05, 1_000, "cafe", 1)));
	}

	@Test
	void inBboxReturnsPlacesInsideTheBox() {
		List<String> found = catalog.inBbox(-26.15, 28.0, -26.05, 28.1, null, 10)
				.stream().map(Place::id).toList();

		assertEquals(2, found.size());
		assertTrue(found.containsAll(List.of("n1", "n4")));
	}

	@Test
	void inBboxFiltersByTypeAndHonoursLimit() {
		assertEquals(List.of("n4"),
				catalog.inBbox(-26.15, 28.0, -26.05, 28.1, "cafe", 10).stream().map(Place::id).toList());
		assertEquals(1, catalog.inBbox(-26.15, 28.0, -26.05, 28.1, null, 1).size());
	}

	@Test
	void inBboxOutsideEveryPlaceIsEmpty() {
		assertTrue(catalog.inBbox(10, 10, 20, 20, null, 10).isEmpty());
	}
}
