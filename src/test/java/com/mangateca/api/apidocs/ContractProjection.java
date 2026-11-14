package com.mangateca.api.apidocs;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Feature 026 (FR-013, FR-023, FR-024, R4): proyecciones del contrato completo {@code docs/api/openapi.json}.
 * Funcion pura: el contrato <em>publico</em> son las rutas {@code /api/v1/**} fuera de {@code /api/v1/admin/**};
 * el de <em>administracion</em>, solo las {@code /api/v1/admin/**}. Ambos fijan {@code info.version}, no llevan
 * {@code servers} y podan etiquetas y componentes a lo alcanzable por {@code $ref} desde las rutas que quedan.
 */
final class ContractProjection {

	static final String API_PREFIX = "/api/v1/";

	static final String ADMIN_PREFIX = "/api/v1/admin/";

	private static final List<String> HTTP_METHODS = List.of("get", "post", "put", "patch", "delete", "head",
			"options", "trace");

	private static final String COMPONENTS_PREFIX = "#/components/";

	/** Los esquemas de seguridad no se alcanzan por {@code $ref}: se conservan completos. */
	private static final String SECURITY_SCHEMES = "securitySchemes";

	private ContractProjection() {
	}

	/** Operaciones anonimas y de cliente: lo que se publica en el sitio. */
	static ObjectNode publicContract(JsonNode full, String version) {
		return project(full, version, path -> path.startsWith(API_PREFIX) && !path.startsWith(ADMIN_PREFIX));
	}

	/** Documento de administracion: se versiona pero no se publica. */
	static ObjectNode adminContract(JsonNode full, String version) {
		return project(full, version, path -> path.startsWith(ADMIN_PREFIX));
	}

	private static ObjectNode project(JsonNode full, String version, java.util.function.Predicate<String> keepPath) {
		ObjectNode result = ((ObjectNode) full).deepCopy();
		result.remove("servers");
		ObjectNode info = result.withObject("/info");
		info.put("version", version);

		ObjectNode paths = JsonNodeFactory.instance.objectNode();
		for (Map.Entry<String, JsonNode> entry : full.get("paths").properties()) {
			if (keepPath.test(entry.getKey())) {
				paths.set(entry.getKey(), entry.getValue().deepCopy());
			}
		}
		result.set("paths", paths);

		pruneTags(result, paths);
		pruneComponents(result, full, paths);
		return result;
	}

	private static void pruneTags(ObjectNode result, ObjectNode paths) {
		if (!result.has("tags")) {
			return;
		}
		Set<String> used = new HashSet<>();
		for (JsonNode item : paths) {
			for (String method : HTTP_METHODS) {
				JsonNode operation = item.get(method);
				if (operation != null) {
					operation.path("tags").forEach(tag -> used.add(tag.asString()));
				}
			}
		}
		ArrayNode tags = JsonNodeFactory.instance.arrayNode();
		for (JsonNode tag : result.get("tags")) {
			if (used.contains(tag.path("name").asString())) {
				tags.add(tag);
			}
		}
		result.set("tags", tags);
	}

	/** Cierre transitivo de {@code $ref} desde las rutas que quedan y desde el requisito de seguridad global. */
	private static void pruneComponents(ObjectNode result, JsonNode full, ObjectNode paths) {
		JsonNode components = full.path("components");
		if (!components.isObject()) {
			return;
		}
		Set<String> reachable = new LinkedHashSet<>();
		Deque<String> pending = new ArrayDeque<>();
		collectRefs(paths, pending, reachable);
		while (!pending.isEmpty()) {
			String ref = pending.pop();
			if (!ref.startsWith(COMPONENTS_PREFIX)) {
				continue;
			}
			JsonNode target = full.at(ref.substring(1));
			if (!target.isMissingNode()) {
				collectRefs(target, pending, reachable);
			}
		}

		ObjectNode pruned = JsonNodeFactory.instance.objectNode();
		for (Map.Entry<String, JsonNode> group : components.properties()) {
			if (SECURITY_SCHEMES.equals(group.getKey())) {
				pruned.set(group.getKey(), group.getValue().deepCopy());
				continue;
			}
			ObjectNode kept = JsonNodeFactory.instance.objectNode();
			for (Map.Entry<String, JsonNode> component : group.getValue().properties()) {
				if (reachable.contains(COMPONENTS_PREFIX + group.getKey() + "/" + escape(component.getKey()))) {
					kept.set(component.getKey(), component.getValue().deepCopy());
				}
			}
			if (!kept.isEmpty()) {
				pruned.set(group.getKey(), kept);
			}
		}
		result.set("components", pruned);
	}

	private static void collectRefs(JsonNode node, Deque<String> pending, Set<String> reachable) {
		if (node.isObject()) {
			for (Map.Entry<String, JsonNode> property : node.properties()) {
				if ("$ref".equals(property.getKey()) && property.getValue().isString()) {
					String ref = property.getValue().asString();
					if (reachable.add(ref)) {
						pending.push(ref);
					}
				}
				else {
					collectRefs(property.getValue(), pending, reachable);
				}
			}
		}
		else if (node.isArray()) {
			for (JsonNode child : node) {
				collectRefs(child, pending, reachable);
			}
		}
	}

	private static String escape(String name) {
		return name.replace("~", "~0").replace("/", "~1");
	}

}
