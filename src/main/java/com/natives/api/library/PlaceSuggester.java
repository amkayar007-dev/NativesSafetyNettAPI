package com.natives.api.library;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Suggest-as-you-type over a fixed list of places. Build once at startup, query per keystroke.
 *
 * <p>Matching: the query is split into words, and every query word must be the start of some
 * word in the place's name ("mug bea" matches "Mugg & Bean"). Case and accents are ignored and
 * apostrophes are dropped, so "nandos" matches "Nando's".
 *
 * <p>Ranking: names that start with the whole query come first. Ties go to the nearest place
 * when a location is given, otherwise to alphabetical order.
 *
 * <p>Internally this is a sorted array of (word, place) pairs, so a prefix lookup is a binary
 * search followed by a short forward scan.
 */
public final class PlaceSuggester {

	private static final Pattern MARKS = Pattern.compile("\\p{M}+");
	private static final Pattern NON_ALNUM = Pattern.compile("[^\\p{L}\\p{Nd}]+");

	private record WordRef(String word, int place) {}

	private record Candidate(int place, int rank, double distance) {}

	private final List<Place> places;
	private final String[] names;     // normalized names, words joined by single spaces
	private final String[][] words;   // normalized words of each name
	private final WordRef[] index;    // sorted by word

	public PlaceSuggester(List<Place> input) {
		this.places = List.copyOf(input);
		int n = places.size();
		this.names = new String[n];
		this.words = new String[n][];

		List<WordRef> refs = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			words[i] = tokenize(places.get(i).name());
			names[i] = String.join(" ", words[i]);
			for (String w : new HashSet<>(Arrays.asList(words[i]))) {
				refs.add(new WordRef(w, i));
			}
		}
		refs.sort(Comparator.comparing(WordRef::word));
		this.index = refs.toArray(new WordRef[0]);
	}

	public int size() {
		return places.size();
	}

	/** Returns at most limit matches. lat and lng are optional; pass null for both to skip distance ranking. */
	public List<Place> suggest(String query, Double lat, Double lng, int limit) {
		if (query == null || limit < 1) return List.of();
		String[] q = tokenize(query);
		if (q.length == 0) return List.of();
		String whole = String.join(" ", q);
		boolean hasLocation = lat != null && lng != null;

		// The longest query word is the most selective, so use it for the index lookup.
		String key = q[0];
		for (String w : q) {
			if (w.length() > key.length()) key = w;
		}

		BitSet seen = new BitSet(places.size());
		List<Candidate> matches = new ArrayList<>();
		for (int k = lowerBound(key); k < index.length && index[k].word().startsWith(key); k++) {
			int p = index[k].place();
			if (seen.get(p)) continue;
			seen.set(p);
			if (!matchesAll(words[p], q)) continue;

			int rank = names[p].startsWith(whole) ? 0 : 1;
			double dist = hasLocation
					? GeohashIndex.haversineMeters(lat, lng, places.get(p).lat(), places.get(p).lon())
					: 0;
			matches.add(new Candidate(p, rank, dist));
		}

		Comparator<Candidate> order = Comparator.comparingInt(Candidate::rank);
		if (hasLocation) {
			order = order.thenComparingDouble(Candidate::distance);
		}
		order = order
				.thenComparing(c -> names[c.place()])
				.thenComparing(c -> places.get(c.place()).area());
		matches.sort(order);

		List<Place> out = new ArrayList<>(Math.min(limit, matches.size()));
		for (int i = 0; i < matches.size() && i < limit; i++) {
			out.add(places.get(matches.get(i).place()));
		}
		return out;
	}

	private static boolean matchesAll(String[] nameWords, String[] queryWords) {
		for (String qw : queryWords) {
			boolean found = false;
			for (String nw : nameWords) {
				if (nw.startsWith(qw)) {
					found = true;
					break;
				}
			}
			if (!found) return false;
		}
		return true;
	}

	/** Index of the first entry whose word is >= key. */
	private int lowerBound(String key) {
		int lo = 0, hi = index.length;
		while (lo < hi) {
			int mid = (lo + hi) >>> 1;
			if (index[mid].word().compareTo(key) < 0) lo = mid + 1;
			else hi = mid;
		}
		return lo;
	}

	/** Lowercases, strips accents and apostrophes, and splits on anything that isn't a letter or digit. */
	static String[] tokenize(String text) {
		if (text == null) return new String[0];
		String s = Normalizer.normalize(text, Normalizer.Form.NFD);
		s = MARKS.matcher(s).replaceAll("");
		s = s.toLowerCase(Locale.ROOT).replace("'", "").replace("\u2019", "").replace("`", "");
		return Arrays.stream(NON_ALNUM.split(s)).filter(w -> !w.isEmpty()).toArray(String[]::new);
	}
}