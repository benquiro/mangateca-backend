package com.mangateca.api.apidocs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Feature 026 (FR-007, FR-008, data-model §5): indice de versiones publicadas {@code docs/api/published/index.json}.
 * Lo comparten {@code PublishedVersionsTests} y {@code PublishApiDocsIT} para que las dos validaciones del
 * identificador y de la inmutabilidad no diverjan.
 */
final class PublishedVersions {

	/** Directorio del contrato y la documentacion publicada. */
	static final Path API_DIRECTORY = Path.of("docs", "api");

	static final String PUBLISHED = "published";

	static final String ADMIN = "admin";

	static final String INDEX_FILE = "index.json";

	static final String OPENAPI_FILE = "openapi.json";

	static final String CHANGELOG_FILE = "changelog.md";

	static final String CHANGELOG_HTML_FILE = "changelog.html";

	/** {@code 1.MENOR.PARCHE}, sin sufijos. */
	private static final Pattern IDENTIFIER = Pattern.compile("^1\\.(0|[1-9]\\d*)\\.(0|[1-9]\\d*)$");

	private static final JsonMapper MAPPER = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

	private PublishedVersions() {
	}

	/**
	 * Una version publicada.
	 *
	 * @param version identificador {@code 1.MENOR.PARCHE}
	 * @param publishedOn fecha ISO-8601 de la publicacion
	 * @param openapiSha256 hash de {@code published/<v>/openapi.json}
	 * @param changelogSha256 hash de {@code published/<v>/changelog.md}
	 * @param changelogHtmlSha256 hash de {@code published/<v>/changelog.html}
	 * @param initial {@code true} solo en la primera version (sin comparacion)
	 * @param acknowledgedIncompatibilities numero de cambios incompatibles reconocidos
	 */
	record PublishedVersion(String version, String publishedOn, String openapiSha256, String changelogSha256,
			String changelogHtmlSha256, boolean initial, int acknowledgedIncompatibilities) {
	}

	/**
	 * Indice de versiones, de la mayor a la menor.
	 *
	 * @param current la version vigente: la mayor, o {@code null} si no hay ninguna
	 * @param versions versiones publicadas en orden descendente
	 */
	record VersionIndex(String current, List<PublishedVersion> versions) {

		static VersionIndex empty() {
			return new VersionIndex(null, List.of());
		}

		/** La ultima version publicada, o {@code null}. */
		String latest() {
			return this.versions.isEmpty() ? null : this.versions.get(0).version();
		}

		/**
		 * Devuelve un indice con la version nueva como vigente.
		 *
		 * @throws IllegalArgumentException si el identificador es invalido, ya esta publicado o no es mayor que el
		 * ultimo
		 */
		VersionIndex with(PublishedVersion added) {
			validateIdentifier(added.version());
			for (PublishedVersion existing : this.versions) {
				if (existing.version().equals(added.version())) {
					throw new IllegalArgumentException("La versión " + added.version() + " ya está publicada");
				}
			}
			String latest = latest();
			if (latest != null && compare(added.version(), latest) <= 0) {
				throw new IllegalArgumentException(added.version() + " debe ser mayor que " + latest);
			}
			List<PublishedVersion> all = new ArrayList<>();
			all.add(added);
			all.addAll(this.versions);
			return new VersionIndex(added.version(), List.copyOf(all));
		}

	}

	/** Valida {@code 1.MENOR.PARCHE} sin sufijos. */
	static void validateIdentifier(String version) {
		if (version == null || !IDENTIFIER.matcher(version).matches()) {
			throw new IllegalArgumentException("Versión '" + version + "' inválida: se espera 1.MENOR.PARCHE");
		}
	}

	/** Compara dos identificadores validos numericamente por MENOR y PARCHE. */
	static int compare(String left, String right) {
		return Comparator.<int[]>comparingInt(parts -> parts[0])
			.thenComparingInt(parts -> parts[1])
			.thenComparingInt(parts -> parts[2])
			.compare(parts(left), parts(right));
	}

	private static int[] parts(String version) {
		Matcher matcher = Pattern.compile("^(\\d+)\\.(\\d+)\\.(\\d+)$").matcher(version);
		if (!matcher.matches()) {
			throw new IllegalArgumentException("Versión '" + version + "' inválida: se espera 1.MENOR.PARCHE");
		}
		return new int[] { Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)),
				Integer.parseInt(matcher.group(3)) };
	}

	/** Lee {@code <apiDirectory>/published/index.json}; si no existe, un indice vacio. */
	static VersionIndex read(Path apiDirectory) throws IOException {
		Path file = apiDirectory.resolve(PUBLISHED).resolve(INDEX_FILE);
		if (!Files.exists(file)) {
			return VersionIndex.empty();
		}
		return MAPPER.readValue(Files.readString(file, StandardCharsets.UTF_8), VersionIndex.class);
	}

	/** Escribe {@code <apiDirectory>/published/index.json}. */
	static void write(Path apiDirectory, VersionIndex index) throws IOException {
		Path file = apiDirectory.resolve(PUBLISHED).resolve(INDEX_FILE);
		Files.createDirectories(file.getParent());
		Files.writeString(file, MAPPER.writeValueAsString(index) + System.lineSeparator(), StandardCharsets.UTF_8);
	}

	/** SHA-256 hexadecimal en minusculas del contenido del archivo. */
	static String sha256(Path file) throws IOException {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 no disponible", ex);
		}
	}

}
