package com.natives.api.library;


/**
 * id   normalized OSM key: n123 (node), w456 (way), r789 (relation)
 * type the value of the matched category key, e.g. "restaurant", "pharmacy", "park"
 * area suburb if known, otherwise city/town, otherwise "" (empty)
 */
public record Place(String id, String name, String type, double lat, double lon, String area) {}
