package com.mangateca.api.apidocs;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import com.mangateca.api.apidocs.Oasdiff.Change;

/**
 * Feature 026 (FR-009, FR-011, data-model §6 y §7): registro de cambios de una version, en Markdown y en HTML, a partir
 * de los cambios de {@link Oasdiff} y del archivo de reconocimiento {@code docs/api/acknowledgements/<v>.md}. Lo
 * comparten {@code ApiCompatibilityIT} (que prueba la clasificacion) y {@code PublishApiDocsIT} (que publica).
 *
 * <p>
 * Un reconocimiento es una linea {@code - <MÉTODO> <ruta> <texto del cambio> — motivo: <motivo>}: cubre el cambio
 * incompatible cuya linea ({@link Change#line()}) coincide, ignorando comillas y acentos graves. El motivo es
 * obligatorio.
 */
final class Changelog {

	static final String INITIAL = "Versión inicial";

	static final String ADDED = "Añadido";

	static final String MODIFIED = "Modificado";

	static final String DEPRECATED = "Deprecado";

	static final String REMOVED = "Retirado";

	static final String ACKNOWLEDGED = "Incompatible (reconocido)";

	private static final String REASON_SEPARATOR = " — motivo:";

	private static final Pattern ADDED_ID = Pattern.compile("^(endpoint-added|new-optional-.*|.*-property-added|.*-parameter-added)$");

	private static final Pattern REMOVED_ID = Pattern.compile("^(api-path-removed|api-removed).*$");

	private Changelog() {
	}

	/**
	 * Una entrada del registro.
	 *
	 * @param change el cambio
	 * @param reason motivo del reconocimiento, o {@code null} si no es un incompatible reconocido
	 */
	record Entry(Change change, String reason) {
	}

	/**
	 * Resultado de cruzar los cambios con los reconocimientos.
	 *
	 * @param entries todos los cambios, con el motivo de los reconocidos
	 * @param unacknowledged incompatibles que ningun reconocimiento cubre
	 * @param stale lineas de reconocimiento que no corresponden a ningun cambio incompatible
	 */
	record Evaluation(List<Entry> entries, List<Change> unacknowledged, List<String> stale) {

		int acknowledged() {
			return (int) this.entries.stream().filter(entry -> entry.reason() != null).count();
		}

	}

	static Evaluation evaluate(List<Change> changes, List<String> acknowledgementLines) {
		Map<String, String> reasons = new LinkedHashMap<>();
		List<String> originals = new ArrayList<>();
		for (String raw : acknowledgementLines) {
			String line = raw.strip();
			if (line.isEmpty() || line.startsWith("#")) {
				continue;
			}
			String body = line.startsWith("- ") ? line.substring(2) : line;
			int separator = body.indexOf(REASON_SEPARATOR);
			String change = separator < 0 ? body : body.substring(0, separator);
			String reason = separator < 0 ? "" : body.substring(separator + REASON_SEPARATOR.length()).strip();
			reasons.put(normalize(change), reason);
			originals.add(line);
		}
		List<Entry> entries = new ArrayList<>();
		List<Change> unacknowledged = new ArrayList<>();
		java.util.Set<String> used = new java.util.HashSet<>();
		for (Change change : changes) {
			String key = normalize(change.line());
			if (change.incompatible() && reasons.containsKey(key) && !reasons.get(key).isEmpty()) {
				used.add(key);
				entries.add(new Entry(change, reasons.get(key)));
			}
			else {
				entries.add(new Entry(change, null));
				if (change.incompatible()) {
					unacknowledged.add(change);
				}
			}
		}
		List<String> stale = new ArrayList<>();
		for (String original : originals) {
			String body = original.startsWith("- ") ? original.substring(2) : original;
			int separator = body.indexOf(REASON_SEPARATOR);
			String key = normalize(separator < 0 ? body : body.substring(0, separator));
			if (!used.contains(key)) {
				stale.add(original);
			}
		}
		return new Evaluation(List.copyOf(entries), List.copyOf(unacknowledged), List.copyOf(stale));
	}

	/** FR-011: la publicacion se detiene con una linea por incompatible, en el formato del archivo de reconocimiento. */
	static String unacknowledgedMessage(String previous, String version, List<Change> unacknowledged) {
		StringBuilder text = new StringBuilder("Cambios incompatibles sin reconocer respecto a ").append(previous)
			.append(":\n");
		unacknowledged.forEach(change -> text.append("- ").append(change.line()).append(" — motivo: <motivo>\n"));
		return text.append("Resolverlos o reconocerlos en docs/api/acknowledgements/").append(version).append(".md")
			.toString();
	}

	static String staleMessage(String line) {
		return "Línea de reconocimiento sin cambio correspondiente: " + line;
	}

	private static String normalize(String text) {
		return text.replace("`", "").replace("'", "").replace("\"", "").strip().replaceAll("\\s+", " ");
	}

	/** Seccion del registro a la que pertenece una entrada. */
	static String section(Entry entry) {
		Change change = entry.change();
		if (entry.reason() != null) {
			return ACKNOWLEDGED;
		}
		if (REMOVED_ID.matcher(change.id()).matches()) {
			return REMOVED;
		}
		if (change.id().contains("deprecated")) {
			return DEPRECATED;
		}
		if (ADDED_ID.matcher(change.id()).matches()) {
			return ADDED;
		}
		return MODIFIED;
	}

	private static Map<String, List<Entry>> bySection(List<Entry> entries) {
		Map<String, List<Entry>> sections = new LinkedHashMap<>();
		for (String name : List.of(ADDED, MODIFIED, DEPRECATED, REMOVED, ACKNOWLEDGED)) {
			sections.put(name, new ArrayList<>());
		}
		entries.forEach(entry -> sections.get(section(entry)).add(entry));
		return sections;
	}

	static String markdown(String version, String previous, List<Entry> entries) {
		StringBuilder text = new StringBuilder("# Cambios de la versión ").append(version).append("\n\n");
		if (previous == null) {
			return text.append("## ").append(INITIAL).append("\n\nPrimera versión publicada del contrato público de la "
					+ "API. No hay versión anterior con la que comparar.\n").toString();
		}
		text.append("Respecto de la versión ").append(previous).append(".\n\n");
		bySection(entries).forEach((name, items) -> {
			text.append("## ").append(name).append("\n\n");
			if (items.isEmpty()) {
				text.append("Sin cambios.\n\n");
			}
			items.forEach(entry -> {
				text.append("- ").append(entry.change().line());
				if (entry.reason() != null) {
					text.append(" — motivo: ").append(entry.reason());
				}
				text.append('\n');
			});
			if (!items.isEmpty()) {
				text.append('\n');
			}
		});
		return text.toString();
	}

	/** HTML autocontenido: usa {@code ../site.css}, porque cuelga de {@code <version>/} en el sitio. */
	static String html(String version, String previous, List<Entry> entries) {
		StringBuilder text = new StringBuilder("<!doctype html>\n<html lang=\"es\">\n<head>\n<meta charset=\"utf-8\">\n"
				+ "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n<title>Cambios de la versión ")
			.append(escape(version))
			.append(" - Mangateca API</title>\n<link rel=\"stylesheet\" href=\"../site.css\">\n</head>\n<body>\n<main>\n"
					+ "<h1>Cambios de la versión ")
			.append(escape(version))
			.append("</h1>\n");
		if (previous == null) {
			text.append("<h2>").append(INITIAL).append("</h2>\n<p>Primera versión publicada del contrato público de la API. "
					+ "No hay versión anterior con la que comparar.</p>\n");
		}
		else {
			text.append("<p>Respecto de la versión ").append(escape(previous)).append(".</p>\n");
			bySection(entries).forEach((name, items) -> {
				text.append("<h2>").append(name).append("</h2>\n");
				if (items.isEmpty()) {
					text.append("<p>Sin cambios.</p>\n");
					return;
				}
				text.append("<ul>\n");
				items.forEach(entry -> {
					text.append("<li>").append(escape(entry.change().line()));
					if (entry.reason() != null) {
						text.append(" — motivo: ").append(escape(entry.reason()));
					}
					text.append("</li>\n");
				});
				text.append("</ul>\n");
			});
		}
		return text.append("<p><a href=\"../index.html\">Volver al índice de versiones</a></p>\n</main>\n</body>\n</html>\n")
			.toString();
	}

	private static String escape(String text) {
		return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
	}

}
