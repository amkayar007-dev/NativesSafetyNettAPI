package com.natives.api.library;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * One-off preparation step: turns the osmium output into the TSV the app loads.
 * Re-run it whenever the osmium output is regenerated.
 *
 * <pre>java PrepareData places.geojsonseq places.tsv [settlements.geojsonseq]</pre>
 *
 * Each output line has six tab-separated columns: id, name, type, lat, lon, area.
 */
public class PrepareData {

	/** Tags that mark a feature as a place; the first one present gives its type. */
	private static final List<String> CATEGORY_KEYS =
			List.of("amenity", "shop", "tourism", "leisure", "healthcare");

	private static final Set<String> SUBURB_KINDS = Set.of("suburb");
	private static final Set<String> CITY_KINDS = Set.of("city", "town");

	/** Settlements further away than this are not used as a place's area. */
	private static final double MAX_SUBURB_KM = 5.0;
	private static final double MAX_CITY_KM = 40.0;

	private static final double KM_PER_DEGREE = 111.32;

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private record Settlement(String name, String kind, double lat, double lon) {}

	public static void main(String[] args) throws IOException {
		if (args.length < 2) {
			System.err.println("Usage: java PrepareData <places.geojsonseq> <places.tsv> [settlements.geojsonseq]");
			System.exit(1);
		}
		Path input = Path.of(args[0]);
		Path output = Path.of(args[1]);

		List<Settlement> settlements = List.of();
		if (args.length > 2 && Files.exists(Path.of(args[2]))) {
			settlements = loadSettlements(Path.of(args[2]));
			System.out.println("Loaded " + settlements.size() + " settlements");
		} else {
			System.out.println("No settlements file: area will come from addr:* tags only");
		}

		long linesRead = 0, badJson = 0, noName = 0, noCategory = 0, duplicates = 0, noPoint = 0;
		long kept = 0, withArea = 0;
		Set<String> seen = new HashSet<>();

		try (BufferedReader reader = Files.newBufferedReader(input, StandardCharsets.UTF_8);
			 BufferedWriter writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {

			String line;
			while ((line = reader.readLine()) != null) {
				JsonNode feature = parseLine(line);
				if (feature == null) {
					if (!line.isBlank()) badJson++;
					continue;
				}
				linesRead++;

				JsonNode props = feature.get("properties");
				if (props == null || !props.isObject()) { noName++; continue; }

				String name = text(props, "name");
				if (name == null) { noName++; continue; }

				String type = categoryOf(props);
				if (type == null) { noCategory++; continue; }

				JsonNode idNode = feature.get("id");
				if (idNode == null || !idNode.isTextual()) { noPoint++; continue; }
				String id = normalizedId(idNode.asText());
				if (!seen.add(id)) { duplicates++; continue; }

				JsonNode geometry = feature.get("geometry");
				double[] lonLat = geometry == null ? null : center(geometry.get("coordinates"));
				if (lonLat == null) { noPoint++; continue; }
				double lon = lonLat[0];
				double lat = lonLat[1];

				String area = findArea(props, lat, lon, settlements);
				if (!area.isEmpty()) withArea++;

				writer.write(String.join("\t",
						clean(id),
						clean(name),
						clean(type),
						String.format(Locale.ROOT, "%.6f", lat),
						String.format(Locale.ROOT, "%.6f", lon),
						clean(area)));
				writer.newLine();
				kept++;
			}
		}

		System.out.println();
		System.out.println("Features read:        " + linesRead);
		System.out.println("Unparseable lines:    " + badJson);
		System.out.println("Skipped, no name:     " + noName);
		System.out.println("Skipped, no category: " + noCategory);
		System.out.println("Skipped, duplicate:   " + duplicates);
		System.out.println("Skipped, no point:    " + noPoint);
		System.out.println("Places written:       " + kept + "  -> " + output);
		System.out.println("  of which with area: " + withArea);
	}

	private static List<Settlement> loadSettlements(Path file) throws IOException {
		List<Settlement> result = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			String line;
			while ((line = reader.readLine()) != null) {
				JsonNode feature = parseLine(line);
				if (feature == null) continue;
				JsonNode props = feature.get("properties");
				if (props == null) continue;

				String name = text(props, "name");
				String kind = text(props, "place");
				JsonNode idNode = feature.get("id");
				if (name == null || kind == null || idNode == null) continue;
				if (!seen.add(normalizedId(idNode.asText()))) continue;

				JsonNode geometry = feature.get("geometry");
				double[] lonLat = geometry == null ? null : center(geometry.get("coordinates"));
				if (lonLat == null) continue;

				result.add(new Settlement(name, kind, lonLat[1], lonLat[0]));
			}
		}
		return result;
	}

	/** Area priority: addr:suburb, addr:city, nearest suburb node, nearest city/town node. */
	private static String findArea(JsonNode props, double lat, double lon, List<Settlement> settlements) {
		String tagged = text(props, "addr:suburb");
		if (tagged != null) return tagged;
		tagged = text(props, "addr:city");
		if (tagged != null) return tagged;

		String suburb = nearestName(settlements, lat, lon, SUBURB_KINDS, MAX_SUBURB_KM);
		if (suburb != null) return suburb;
		String city = nearestName(settlements, lat, lon, CITY_KINDS, MAX_CITY_KM);
		return city != null ? city : "";
	}

	/** Linear scan: fine for a few hundred settlements against tens of thousands of places. */
	private static String nearestName(List<Settlement> all, double lat, double lon,
									  Set<String> kinds, double maxKm) {
		double lonScale = Math.cos(Math.toRadians(lat));
		double best = Double.MAX_VALUE;
		String bestName = null;
		for (Settlement s : all) {
			if (!kinds.contains(s.kind())) continue;
			double dx = (s.lon() - lon) * lonScale;
			double dy = s.lat() - lat;
			double d2 = dx * dx + dy * dy;
			if (d2 < best) {
				best = d2;
				bestName = s.name();
			}
		}
		if (bestName == null) return null;
		return Math.sqrt(best) * KM_PER_DEGREE <= maxKm ? bestName : null;
	}

	private static String categoryOf(JsonNode props) {
		for (String key : CATEGORY_KEYS) {
			String value = text(props, key);
			if (value != null) return value;
		}
		return null;
	}

	private static JsonNode parseLine(String line) {
		if (line == null || line.isEmpty()) return null;
		if (line.charAt(0) == '\u001E') line = line.substring(1); // RFC 7464 record separator
		line = line.strip();
		if (line.isEmpty()) return null;
		try {
			return MAPPER.readTree(line);
		} catch (IOException e) {
			return null;
		}
	}

	/** The tag's text value, or null if it is missing or blank. */
	private static String text(JsonNode props, String key) {
		JsonNode v = props.get(key);
		if (v == null || !v.isTextual()) return null;
		String s = v.asText().strip();
		return s.isEmpty() ? null : s;
	}

	/**
	 * libosmium numbers areas as 2 * wayId (from ways) or 2 * relationId + 1 (from relations).
	 * Converting back to w/r ids lets a way and its area copy share one id, so it is kept once.
	 */
	private static String normalizedId(String id) {
		if (id.startsWith("a")) {
			try {
				long n = Long.parseLong(id.substring(1));
				return (n % 2 == 0) ? "w" + (n / 2) : "r" + ((n - 1) / 2);
			} catch (NumberFormatException e) {
				return id;
			}
		}
		return id;
	}

	/** Centre of the bounding box of all coordinates, as {lon, lat}, or null if there are none. */
	private static double[] center(JsonNode coordinates) {
		double[] box = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
		expand(coordinates, box);
		if (box[0] > box[2]) return null;
		return new double[]{(box[0] + box[2]) / 2, (box[1] + box[3]) / 2};
	}

	/** Recurses through the nesting to the [lon, lat] pairs, so it handles any geometry type. */
	private static void expand(JsonNode node, double[] box) {
		if (node == null || !node.isArray() || node.isEmpty()) return;
		if (node.get(0).isNumber()) {
			if (node.size() >= 2) {
				double lon = node.get(0).asDouble();
				double lat = node.get(1).asDouble();
				box[0] = Math.min(box[0], lon);
				box[1] = Math.min(box[1], lat);
				box[2] = Math.max(box[2], lon);
				box[3] = Math.max(box[3], lat);
			}
			return;
		}
		for (JsonNode child : node) expand(child, box);
	}

	/** Tabs and newlines would break the TSV, so replace them with spaces. */
	private static String clean(String s) {
		return s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').strip();
	}
}