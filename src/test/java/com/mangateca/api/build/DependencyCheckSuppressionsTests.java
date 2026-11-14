package com.mangateca.api.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * FR-019 / FR-019a (research R10): cada hallazgo aceptado lleva fecha de revision, aceptacion, justificacion,
 * identificador y dependencia, y la revision cae a mas tardar 90 dias despues de la aceptacion. No depende de la
 * fecha actual: la caducidad la aplica Dependency-Check.
 */
class DependencyCheckSuppressionsTests {

	private static final Path SUPPRESSIONS = Path.of("config", "dependency-check-suppressions.xml");

	private static final String NAMESPACE = "https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd";

	private static final Pattern UNTIL = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})Z$");

	private static final Pattern ACCEPTED = Pattern.compile("(?m)^\\s*Aceptado:\\s*(\\d{4}-\\d{2}-\\d{2})\\s*$");

	private static final Pattern JUSTIFICATION = Pattern.compile("(?m)^\\s*Justificación:\\s*(\\S.*)$");

	private static final long MAX_DAYS = 90;

	@Test
	@DisplayName("FR-019: el fichero real existe, es XML válido y no tiene violaciones")
	void shouldHaveAValidSuppressionsFile() throws Exception {
		assertThat(SUPPRESSIONS).exists();

		assertThat(violations(parse(Files.readString(SUPPRESSIONS, StandardCharsets.UTF_8)))).isEmpty();
	}

	@Test
	@DisplayName("FR-019a: una entrada completa con revisión a 81 días es válida")
	void shouldAcceptACompleteEntry() throws Exception {
		assertThat(violations(parse(entry("until=\"2027-02-01Z\"", "Aceptado: 2026-11-12", "Justificación: x",
				"<packageUrl>pkg:maven/a/b@1</packageUrl>", "<vulnerabilityName>CVE-2026-1</vulnerabilityName>"))))
			.isEmpty();
	}

	@Test
	@DisplayName("FR-019a: una raíz sin entradas es válida")
	void shouldAcceptAnEmptyFile() throws Exception {
		assertThat(violations(parse("<suppressions xmlns=\"" + NAMESPACE + "\"/>"))).isEmpty();
	}

	@Test
	@DisplayName("FR-019a: until a 91 días de la aceptación es una violación; a 90 días es válido")
	void shouldEnforceTheNinetyDayLimit() throws Exception {
		assertThat(violations(parse(entry("until=\"2027-02-10Z\"", "Aceptado: 2026-11-12", "Justificación: x",
				"<packageUrl>p</packageUrl>", "<cve>CVE-2026-1</cve>")))).isEmpty();
		assertThat(violations(parse(entry("until=\"2027-02-11Z\"", "Aceptado: 2026-11-12", "Justificación: x",
				"<packageUrl>p</packageUrl>", "<cve>CVE-2026-1</cve>")))).hasSize(1);
	}

	@Test
	@DisplayName("FR-019a: sin until, o con until sin Z o con otro formato, es una violación")
	void shouldRequireUntilInTheExpectedFormat() throws Exception {
		String[] bad = { "", "until=\"2027-02-01\"", "until=\"01/02/2027Z\"" };
		for (String until : bad) {
			assertThat(violations(parse(entry(until, "Aceptado: 2026-11-12", "Justificación: x",
					"<packageUrl>p</packageUrl>", "<cve>CVE-2026-1</cve>")))).as(until).hasSize(1);
		}
	}

	@Test
	@DisplayName("FR-019: sin Aceptado, con Justificación vacía, sin identificador o sin packageUrl es una violación")
	void shouldRequireTheRestOfTheFields() throws Exception {
		String until = "until=\"2027-02-01Z\"";
		assertThat(violations(parse(entry(until, "", "Justificación: x", "<packageUrl>p</packageUrl>",
				"<cve>CVE-2026-1</cve>")))).as("sin Aceptado").hasSize(1);
		assertThat(violations(parse(entry(until, "Aceptado: 2026-11-12", "Justificación:",
				"<packageUrl>p</packageUrl>", "<cve>CVE-2026-1</cve>")))).as("justificación vacía").hasSize(1);
		assertThat(violations(parse(entry(until, "Aceptado: 2026-11-12", "Justificación: x",
				"<packageUrl>p</packageUrl>", "")))).as("sin identificador").hasSize(1);
		assertThat(violations(parse(entry(until, "Aceptado: 2026-11-12", "Justificación: x", "",
				"<cve>CVE-2026-1</cve>")))).as("sin packageUrl").hasSize(1);
	}

	private static String entry(String untilAttribute, String accepted, String justification, String packageUrl,
			String identifier) {
		return "<suppressions xmlns=\"" + NAMESPACE + "\"><suppress " + untilAttribute + "><notes><![CDATA[\n"
				+ accepted + "\n" + justification + "\n]]></notes>" + packageUrl + identifier
				+ "</suppress></suppressions>";
	}

	private static Document parse(String xml) throws ParserConfigurationException, SAXException, IOException {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
	}

	/** Una violacion por cada entrada {@code <suppress>} que incumple alguna regla del contrato. */
	static List<String> violations(Document document) {
		List<String> violations = new ArrayList<>();
		NodeList entries = document.getElementsByTagNameNS(NAMESPACE, "suppress");
		for (int i = 0; i < entries.getLength(); i++) {
			Element entry = (Element) entries.item(i);
			List<String> problems = new ArrayList<>();
			check(entry, problems);
			if (!problems.isEmpty()) {
				violations.add("suppress #" + (i + 1) + ": " + String.join("; ", problems));
			}
		}
		return violations;
	}

	private static void check(Element entry, List<String> problems) {
		LocalDate until = null;
		Matcher untilMatcher = UNTIL.matcher(entry.getAttribute("until"));
		if (untilMatcher.matches()) {
			until = date(untilMatcher.group(1), problems, "until");
		}
		else {
			problems.add("until ausente o con formato distinto de YYYY-MM-DDZ");
		}
		String notes = text(entry, "notes");
		Matcher accepted = ACCEPTED.matcher(notes);
		LocalDate acceptedDate = null;
		if (accepted.find()) {
			acceptedDate = date(accepted.group(1), problems, "Aceptado");
		}
		else {
			problems.add("notes sin 'Aceptado: YYYY-MM-DD'");
		}
		if (!JUSTIFICATION.matcher(notes).find()) {
			problems.add("notes sin 'Justificación:' con texto");
		}
		if (entry.getElementsByTagNameNS(NAMESPACE, "vulnerabilityName").getLength() == 0
				&& entry.getElementsByTagNameNS(NAMESPACE, "cve").getLength() == 0) {
			problems.add("sin vulnerabilityName ni cve");
		}
		if (entry.getElementsByTagNameNS(NAMESPACE, "packageUrl").getLength() == 0) {
			problems.add("sin packageUrl");
		}
		if (until != null && acceptedDate != null && ChronoUnit.DAYS.between(acceptedDate, until) > MAX_DAYS) {
			problems.add("until supera la aceptación en más de " + MAX_DAYS + " días");
		}
	}

	private static String text(Element entry, String name) {
		NodeList nodes = entry.getElementsByTagNameNS(NAMESPACE, name);
		return (nodes.getLength() == 0) ? "" : nodes.item(0).getTextContent();
	}

	private static LocalDate date(String value, List<String> problems, String field) {
		try {
			return LocalDate.parse(value);
		}
		catch (DateTimeParseException ex) {
			problems.add(field + " no es una fecha válida: " + value);
			return null;
		}
	}

}
