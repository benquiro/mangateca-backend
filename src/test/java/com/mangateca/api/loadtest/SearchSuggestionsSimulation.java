package com.mangateca.api.loadtest;

import static io.gatling.javaapi.core.CoreDsl.constantConcurrentUsers;
import static io.gatling.javaapi.core.CoreDsl.details;
import static io.gatling.javaapi.core.CoreDsl.exec;
import static io.gatling.javaapi.core.CoreDsl.feed;
import static io.gatling.javaapi.core.CoreDsl.global;
import static io.gatling.javaapi.core.CoreDsl.group;
import static io.gatling.javaapi.core.CoreDsl.pause;
import static io.gatling.javaapi.core.CoreDsl.repeat;
import static io.gatling.javaapi.core.CoreDsl.scenario;
import static io.gatling.javaapi.http.HttpDsl.http;
import static io.gatling.javaapi.http.HttpDsl.status;

import io.gatling.javaapi.core.Assertion;
import io.gatling.javaapi.core.ChainBuilder;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sugerencias de búsqueda sobre la semilla (feature 034, SC-003): {@code GET /api/v1/search-suggestions?q=…} con
 * términos de la semilla (títulos, series, autores, con y sin tildes, prefijos cortos y un término sin resultados). No
 * es un test de la suite: su nombre no termina en {@code Tests} ni {@code IT}; se lanza con
 * {@code load-test/run-suggestions.sh} contra la aplicación con {@code mangateca.seed.enabled=true}.
 *
 * <p>
 * Parámetros por propiedades del sistema: {@code baseUrl}, {@code users}, {@code duration}, {@code rampUp} y
 * {@code seed}. El calentamiento ({@code rampUp}) corre en el grupo {@code warmup}, que ninguna aserción mide; la
 * ventana medida va en el grupo {@code suggestions}, una petición por ejecución del grupo (patrón de la feature 025).
 */
public final class SearchSuggestionsSimulation extends Simulation {

	private static final Pattern DURATION = Pattern.compile("(\\d+)(s|m|h)");

	private static final int REQUESTS_PER_VISIT = 5;

	/** Términos de la semilla: títulos y prefijos, una serie, autores y variantes con y sin tildes. */
	private static final List<String> TERMS = List.of("one", "one p", "ber", "berserc", "mon", "monster", "dra",
			"dragon ball", "ful", "fullmetal", "har", "harry", "ana", "ambar", "ámbar", "úrsula", "ursula", "nandu",
			"ñandú", "cron", "crónicas", "kentaro", "oda", "zzzzqx");

	/** Instante (ms) desde el que las peticiones se miden; antes es calentamiento. */
	private final AtomicLong measureFromMillis = new AtomicLong(Long.MAX_VALUE);

	private final Duration warmup;

	public SearchSuggestionsSimulation() {
		String baseUrl = System.getProperty("baseUrl", "http://localhost:8080");
		int users = Integer.parseInt(System.getProperty("users", "20"));
		Duration duration = parseDuration(System.getProperty("duration", "1m"));
		Duration rampUp = parseDuration(System.getProperty("rampUp", "15s"));
		long seed = Long.parseLong(System.getProperty("seed", "42"));
		this.warmup = rampUp;

		HttpProtocolBuilder protocol = http.baseUrl(baseUrl).acceptHeader("application/json");
		ChainBuilder visit = repeat(REQUESTS_PER_VISIT)
			.on(feed(terms(seed)).exec(session -> session.set("root",
					(System.currentTimeMillis() < this.measureFromMillis.get()) ? "warmup" : "suggestions"))
				.exec(group("#{root}").on(exec(http("search-suggestions").get("/api/v1/search-suggestions")
					.queryParam("q", "#{q}")
					.check(status().is(200)))))
				.exec(pause(Duration.ofMillis(200), Duration.ofMillis(800))));

		List<Assertion> assertions = List.of(details("suggestions").responseTime().percentile(95.0).lt(300), // SC-003
				global().failedRequests().percent().lt(0.1));
		setUp(scenario("suggestions").exec(visit)
			.injectClosed(constantConcurrentUsers(users).during(rampUp.plus(duration)))).protocols(protocol)
			.assertions(assertions);
	}

	@Override
	public void before() {
		this.measureFromMillis.set(System.currentTimeMillis() + this.warmup.toMillis());
	}

	private static java.util.Iterator<Map<String, Object>> terms(long seed) {
		Random random = new Random(seed);
		Supplier<Map<String, Object>> next = () -> Map.of("q", TERMS.get(random.nextInt(TERMS.size())));
		return java.util.stream.Stream.generate(next).iterator();
	}

	private static Duration parseDuration(String text) {
		Matcher matcher = DURATION.matcher(text);
		if (!matcher.matches()) {
			throw new IllegalArgumentException("Duración inválida: " + text + " (se espera 30s, 10m o 1h)");
		}
		long amount = Long.parseLong(matcher.group(1));
		return switch (matcher.group(2)) {
			case "s" -> Duration.ofSeconds(amount);
			case "m" -> Duration.ofMinutes(amount);
			default -> Duration.ofHours(amount);
		};
	}

}
