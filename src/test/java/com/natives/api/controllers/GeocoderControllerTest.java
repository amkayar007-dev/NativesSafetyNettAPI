package com.natives.api.controllers;

import com.natives.api.library.Place;
import com.natives.api.library.PlaceCatalog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.hamcrest.Matchers.greaterThan;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Uses a real PlaceCatalog over a few fixed places, so no mocking library is needed. */
class GeocoderControllerTest {

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		PlaceCatalog catalog = new PlaceCatalog(List.of(
				new Place("n1", "Nando's", "restaurant", -26.10, 28.05, "Sandton"),
				new Place("n2", "Nando's", "restaurant", -25.75, 28.23, "Pretoria"),
				new Place("n3", "Spar", "supermarket", -26.20, 28.04, ""),
				new Place("n4", "Mugg & Bean", "cafe", -26.1002, 28.0502, "Sandton")));
		mvc = MockMvcBuilders.standaloneSetup(new GeocoderController(catalog))
				.setControllerAdvice(new ApiExceptionHandler())
				.build();
	}

	// suggestions

	@Test
	void suggestionsReturnMatchingPlacesWithAllFields() throws Exception {
		mvc.perform(get("/api/suggestions").param("q", "nando"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(2))
				.andExpect(jsonPath("$[0].id").value("n2"))
				.andExpect(jsonPath("$[0].label").value("Nando's, Pretoria"))
				.andExpect(jsonPath("$[0].type").value("restaurant"))
				.andExpect(jsonPath("$[0].lat").value(-25.75))
				.andExpect(jsonPath("$[0].lng").value(28.23));
	}

	@Test
	void labelIsJustTheNameWhenThereIsNoArea() throws Exception {
		mvc.perform(get("/api/suggestions").param("q", "spar"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].label").value("Spar"));
	}

	@Test
	void suggestionsRankNearerPlacesFirstWhenLocated() throws Exception {
		mvc.perform(get("/api/suggestions").param("q", "nando").param("lat", "-26.1").param("lng", "28.05"))
				.andExpect(jsonPath("$[0].id").value("n1"));
		mvc.perform(get("/api/suggestions").param("q", "nando").param("lat", "-25.75").param("lng", "28.23"))
				.andExpect(jsonPath("$[0].id").value("n2"));
	}

	@Test
	void missingBlankOrUnmatchedQueryReturnsAnEmptyList() throws Exception {
		mvc.perform(get("/api/suggestions")).andExpect(status().isOk()).andExpect(content().json("[]"));
		mvc.perform(get("/api/suggestions").param("q", "   ")).andExpect(status().isOk()).andExpect(content().json("[]"));
		mvc.perform(get("/api/suggestions").param("q", "zzzz")).andExpect(status().isOk()).andExpect(content().json("[]"));
	}

	@Test
	void suggestionLimitIsHonouredAndCapped() throws Exception {
		mvc.perform(get("/api/suggestions").param("q", "nando").param("limit", "1"))
				.andExpect(jsonPath("$.length()").value(1));
		mvc.perform(get("/api/suggestions").param("q", "nando").param("limit", "100000"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(2));
	}

	@Test
	void suggestionsRejectBadParameters() throws Exception {
		String tooLong = "a".repeat(GeocoderController.MAX_QUERY_LENGTH + 1);
		mvc.perform(get("/api/suggestions").param("q", tooLong)).andExpect(status().isBadRequest());
		mvc.perform(get("/api/suggestions").param("q", "nando").param("limit", "0")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/suggestions").param("q", "nando").param("limit", "many")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/suggestions").param("q", "nando").param("lat", "-26.1")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/suggestions").param("q", "nando").param("lng", "28.05")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/suggestions").param("q", "nando").param("lat", "91").param("lng", "0"))
				.andExpect(status().isBadRequest());
		mvc.perform(get("/api/suggestions").param("q", "nando").param("lat", "NaN").param("lng", "0"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void aQueryExactlyAtTheLengthLimitIsAccepted() throws Exception {
		mvc.perform(get("/api/suggestions").param("q", "a".repeat(GeocoderController.MAX_QUERY_LENGTH)))
				.andExpect(status().isOk());
	}

	// places/{id}

	@Test
	void placeByIdReturnsThePlace() throws Exception {
		mvc.perform(get("/api/places/{id}", "n2"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value("n2"))
				.andExpect(jsonPath("$.label").value("Nando's, Pretoria"))
				.andExpect(jsonPath("$.type").value("restaurant"));
	}

	@Test
	void unknownPlaceIdIsNotFound() throws Exception {
		mvc.perform(get("/api/places/{id}", "nope"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.message").value("no place with id nope"));
	}

	// nearby

	@Test
	void nearbyReturnsPlacesWithinTheRadiusNearestFirst() throws Exception {
		mvc.perform(get("/api/nearby").param("lat", "-26.1").param("lng", "28.05"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(2))
				.andExpect(jsonPath("$[0].id").value("n1"))
				.andExpect(jsonPath("$[0].distanceMeters").value(0.0))
				.andExpect(jsonPath("$[1].id").value("n4"))
				.andExpect(jsonPath("$[1].distanceMeters").value(greaterThan(0.0)));
	}

	@Test
	void nearbyRadiusWidensTheSearch() throws Exception {
		mvc.perform(get("/api/nearby").param("lat", "-26.1").param("lng", "28.05").param("radius", "20000"))
				.andExpect(jsonPath("$.length()").value(3));   // adds the Spar, ~11 km away
	}

	@Test
	void nearbyFiltersByTypeIgnoringCase() throws Exception {
		mvc.perform(get("/api/nearby").param("lat", "-26.1").param("lng", "28.05").param("type", "CAFE"))
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].id").value("n4"));
	}

	@Test
	void nearbyHonoursLimit() throws Exception {
		mvc.perform(get("/api/nearby").param("lat", "-26.1").param("lng", "28.05").param("limit", "1"))
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].id").value("n1"));
	}

	@Test
	void nearbyRejectsBadParameters() throws Exception {
		mvc.perform(get("/api/nearby").param("lat", "91").param("lng", "0")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/nearby").param("lat", "0").param("lng", "181")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/nearby").param("lat", "0").param("lng", "0").param("radius", "0"))
				.andExpect(status().isBadRequest());
		mvc.perform(get("/api/nearby").param("lat", "0").param("lng", "0").param("radius", "-5"))
				.andExpect(status().isBadRequest());
		mvc.perform(get("/api/nearby").param("lat", "0").param("lng", "0").param("radius", "NaN"))
				.andExpect(status().isBadRequest());
		mvc.perform(get("/api/nearby").param("lat", "0").param("lng", "0")
						.param("radius", String.valueOf(GeocoderController.MAX_RADIUS_M + 1)))
				.andExpect(status().isBadRequest());
		mvc.perform(get("/api/nearby").param("lat", "0").param("lng", "0").param("limit", "0"))
				.andExpect(status().isBadRequest());
		mvc.perform(get("/api/nearby").param("lat", "0").param("lng", "0")
						.param("type", "x".repeat(GeocoderController.MAX_TYPE_LENGTH + 1)))
				.andExpect(status().isBadRequest());
	}

	@Test
	void nearbyNeedsLatAndLng() throws Exception {
		mvc.perform(get("/api/nearby").param("lng", "28.05"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("parameter 'lat' is required"));
		mvc.perform(get("/api/nearby").param("lat", "-26.1"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("parameter 'lng' is required"));
	}

	// bbox

	@Test
	void bboxReturnsPlacesInsideTheBox() throws Exception {
		mvc.perform(get("/api/bbox").param("south", "-26.15").param("west", "28.0")
						.param("north", "-26.05").param("east", "28.1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(2));   // Nando's and Mugg & Bean, not the Spar
	}

	@Test
	void bboxFiltersByTypeAndHonoursLimit() throws Exception {
		mvc.perform(get("/api/bbox").param("south", "-26.15").param("west", "28.0")
						.param("north", "-26.05").param("east", "28.1").param("type", "cafe"))
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].id").value("n4"));
		mvc.perform(get("/api/bbox").param("south", "-26.15").param("west", "28.0")
						.param("north", "-26.05").param("east", "28.1").param("limit", "1"))
				.andExpect(jsonPath("$.length()").value(1));
	}

	@Test
	void bboxAcceptsABoxCrossingTheAntimeridian() throws Exception {
		mvc.perform(get("/api/bbox").param("south", "-10").param("west", "170")
						.param("north", "10").param("east", "-170"))
				.andExpect(status().isOk())
				.andExpect(content().json("[]"));
	}

	@Test
	void bboxRejectsBadBoxes() throws Exception {
		mvc.perform(get("/api/bbox").param("south", "10").param("west", "0").param("north", "5").param("east", "10"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("south must not be greater than north"));
		mvc.perform(get("/api/bbox").param("south", "-91").param("west", "0").param("north", "5").param("east", "10"))
				.andExpect(status().isBadRequest());
		mvc.perform(get("/api/bbox").param("south", "0").param("west", "-181").param("north", "5").param("east", "10"))
				.andExpect(status().isBadRequest());
		mvc.perform(get("/api/bbox").param("south", "0").param("west", "0").param("north", "5").param("east", "NaN"))
				.andExpect(status().isBadRequest());
		mvc.perform(get("/api/bbox").param("south", "0").param("west", "0").param("north", "5"))
				.andExpect(status().isBadRequest());
	}

	// reverse

	@Test
	void reverseReturnsTheNearestPlace() throws Exception {
		mvc.perform(get("/api/reverse").param("lat", "-26.2001").param("lng", "28.0401"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value("n3"))
				.andExpect(jsonPath("$.label").value("Spar"))
				.andExpect(jsonPath("$.distanceMeters").value(greaterThan(0.0)));
	}

	@Test
	void reverseWithNothingInRangeIsNotFound() throws Exception {
		mvc.perform(get("/api/reverse").param("lat", "0").param("lng", "0"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404));
	}

	@Test
	void reverseRespectsTheRadius() throws Exception {
		// The Spar is about 1.5 km from this point.
		mvc.perform(get("/api/reverse").param("lat", "-26.2100").param("lng", "28.0500").param("radius", "100"))
				.andExpect(status().isNotFound());
		mvc.perform(get("/api/reverse").param("lat", "-26.2100").param("lng", "28.0500").param("radius", "5000"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value("n3"));
	}

	@Test
	void reverseRejectsBadParameters() throws Exception {
		mvc.perform(get("/api/reverse").param("lat", "95").param("lng", "0")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/reverse").param("lat", "0").param("lng", "0").param("radius", "0"))
				.andExpect(status().isBadRequest());
	}

	// errors

	@Test
	void errorsUseTheCommonJsonShape() throws Exception {
		mvc.perform(get("/api/suggestions").param("q", "nando").param("limit", "0"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.message").value("limit must be at least 1"));
		mvc.perform(get("/api/suggestions").param("q", "nando").param("limit", "many"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("parameter 'limit' has an invalid value"));
	}
}
