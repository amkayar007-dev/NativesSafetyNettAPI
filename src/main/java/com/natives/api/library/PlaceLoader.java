package com.natives.api.library;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads places.tsv into memory at startup. Expected columns, tab-separated:
 * id, name, type, lat, lon, area.
 *
 * <p>Malformed lines are skipped: wrong column count, unparseable numbers, or a coordinate
 * outside -90..90 / -180..180 (which also rules out NaN and infinity).
 */
public final class PlaceLoader {

	private static final int COLUMNS = 6;

	private PlaceLoader() {}

	public static List<Place> load(Path file) throws IOException {
		List<Place> places = new ArrayList<>();
		int skipped = 0;

		try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			String line;
			while ((line = reader.readLine()) != null) {
				if (line.isEmpty()) continue;
				String[] f = line.split("\t", -1); // -1 keeps a trailing empty area column
				if (f.length != COLUMNS) {
					skipped++;
					continue;
				}
				try {
					double lat = Double.parseDouble(f[3]);
					double lon = Double.parseDouble(f[4]);
					if (!(lat >= -90 && lat <= 90) || !(lon >= -180 && lon <= 180)) {
						skipped++;
						continue;
					}
					places.add(new Place(f[0], f[1], f[2], lat, lon, f[5]));
				} catch (NumberFormatException e) {
					skipped++;
				}
			}
		}
		if (skipped > 0) {
			System.err.println("PlaceLoader: skipped " + skipped + " malformed lines");
		}
		return List.copyOf(places);
	}

	/** Manual check: java PlaceLoader [places.tsv] prints a sample and the memory in use. */
	public static void main(String[] args) throws IOException {
		List<Place> places = load(Path.of(args.length > 0 ? args[0] : "places.tsv"));
		System.out.println("Loaded " + places.size() + " places");
		places.stream().limit(5).forEach(System.out::println);
		Runtime rt = Runtime.getRuntime();
		System.out.println("Memory in use: " + (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024) + " MB");
	}
}