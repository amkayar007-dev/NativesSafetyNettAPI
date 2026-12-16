package com.natives.api.controllers;

import com.natives.api.library.Place;
import com.natives.api.library.PlaceCatalog;
import com.natives.api.library.PlaceLoader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

@Configuration
public class PlaceConfig {

	/** Built once at startup. Override the file location with places.file in application.properties. */
	@Bean
	public PlaceCatalog placeCatalog(@Value("${places.file:places.tsv}") String file) throws IOException {
		Path path = Path.of(file).toAbsolutePath();
		if (!Files.exists(path)) {
			throw new IllegalStateException("Places file not found: " + path
					+ " (run PrepareData, or set places.file)");
		}
		List<Place> places = PlaceLoader.load(path);
		System.out.println("Loaded " + places.size() + " places from " + path);
		return new PlaceCatalog(places);
	}
}
