package com.trailrescue.api.satellite;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

@Component
public class SatelliteCoordinateParser {

	private static final Pattern DECIMAL_PAIR = Pattern.compile(
			"(?<![\\d.-])([+-]?\\d{1,2}(?:\\.\\d+)?)\\s*,\\s*([+-]?\\d{1,3}(?:\\.\\d+)?)(?![\\d.-])");
	private static final Pattern DIRECTIONAL_PAIR = Pattern.compile(
			"(?i)([NS])\\s*([0-9]{1,2}(?:\\.\\d+)?)\\D{1,20}([EW])\\s*([0-9]{1,3}(?:\\.\\d+)?)");
	private static final Pattern SUFFIX_DIRECTIONAL_PAIR = Pattern.compile(
			"(?i)([0-9]{1,2}(?:\\.\\d+)?)\\s*([NS])\\D{1,20}([0-9]{1,3}(?:\\.\\d+)?)\\s*([EW])");

	public Optional<ParsedCoordinate> parse(String body) {
		if (body == null || body.isBlank()) {
			return Optional.empty();
		}
		Optional<ParsedCoordinate> fromUrl = parseUrls(body);
		if (fromUrl.isPresent()) {
			return fromUrl;
		}
		var decimal = DECIMAL_PAIR.matcher(body);
		if (decimal.find()) {
			return validated(Double.parseDouble(decimal.group(1)), Double.parseDouble(decimal.group(2)), 0.80,
					"DECIMAL_PAIR");
		}
		var directional = DIRECTIONAL_PAIR.matcher(body);
		if (directional.find()) {
			double latitude = directionalValue(directional.group(1), directional.group(2));
			double longitude = directionalValue(directional.group(3), directional.group(4));
			return validated(latitude, longitude, 0.75, "DIRECTIONAL_PAIR");
		}
		var suffixDirectional = SUFFIX_DIRECTIONAL_PAIR.matcher(body);
		if (suffixDirectional.find()) {
			double latitude = directionalValue(suffixDirectional.group(2), suffixDirectional.group(1));
			double longitude = directionalValue(suffixDirectional.group(4), suffixDirectional.group(3));
			return validated(latitude, longitude, 0.75, "DIRECTIONAL_PAIR");
		}
		return Optional.empty();
	}

	private Optional<ParsedCoordinate> parseUrls(String body) {
		for (String token : body.split("\\s+")) {
			String cleaned = token.replaceAll("^[<(]+|[>).,]+$", "");
			if (!cleaned.startsWith("http://") && !cleaned.startsWith("https://")) {
				continue;
			}
			try {
				URI uri = URI.create(cleaned);
				Query query = Query.from(uri.getRawQuery());
				Optional<ParsedCoordinate> fromLatLon = coordinateFromQuery(query, "lat", "lon")
						.or(() -> coordinateFromQuery(query, "lat", "lng"))
						.or(() -> coordinateFromQuery(query, "latitude", "longitude"));
				if (fromLatLon.isPresent()) {
					return fromLatLon;
				}
				String q = query.value("q").orElse(query.value("query").orElse(null));
				if (q != null) {
					var matcher = DECIMAL_PAIR.matcher(q);
					if (matcher.find()) {
						return validated(Double.parseDouble(matcher.group(1)), Double.parseDouble(matcher.group(2)),
								0.95, "URL_QUERY");
					}
				}
			}
			catch (IllegalArgumentException ignored) {
				continue;
			}
		}
		return Optional.empty();
	}

	private Optional<ParsedCoordinate> coordinateFromQuery(Query query, String latitudeKey, String longitudeKey) {
		Optional<String> latitude = query.value(latitudeKey);
		Optional<String> longitude = query.value(longitudeKey);
		if (latitude.isEmpty() || longitude.isEmpty()) {
			return Optional.empty();
		}
		try {
			return validated(Double.parseDouble(latitude.get()), Double.parseDouble(longitude.get()), 0.95,
					"URL_QUERY");
		}
		catch (NumberFormatException exception) {
			return Optional.empty();
		}
	}

	private static Optional<ParsedCoordinate> validated(double latitude, double longitude, double confidence,
			String source) {
		if (!Double.isFinite(latitude) || !Double.isFinite(longitude)
				|| latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) {
			return Optional.empty();
		}
		return Optional.of(new ParsedCoordinate(latitude, longitude, confidence, source));
	}

	private static double directionalValue(String direction, String value) {
		double parsed = Double.parseDouble(value);
		return direction.equalsIgnoreCase("S") || direction.equalsIgnoreCase("W") ? -parsed : parsed;
	}

	public record ParsedCoordinate(double latitude, double longitude, double confidence, String source) {
	}

	private record Query(java.util.Map<String, String> values) {
		static Query from(String rawQuery) {
			java.util.Map<String, String> values = new java.util.LinkedHashMap<>();
			if (rawQuery == null || rawQuery.isBlank()) {
				return new Query(values);
			}
			for (String part : rawQuery.split("&")) {
				String[] pieces = part.split("=", 2);
				String key = decode(pieces[0]).toLowerCase();
				String value = pieces.length == 2 ? decode(pieces[1]) : "";
				values.putIfAbsent(key, value);
			}
			return new Query(values);
		}

		Optional<String> value(String key) {
			return Optional.ofNullable(values.get(key));
		}

		private static String decode(String value) {
			return URLDecoder.decode(value, StandardCharsets.UTF_8);
		}
	}
}
