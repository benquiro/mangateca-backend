package com.mangateca.api.loadtest;

import static io.gatling.javaapi.core.CoreDsl.StringBody;
import static io.gatling.javaapi.core.CoreDsl.details;
import static io.gatling.javaapi.core.CoreDsl.exec;
import static io.gatling.javaapi.core.CoreDsl.exitHereIf;
import static io.gatling.javaapi.core.CoreDsl.feed;
import static io.gatling.javaapi.core.CoreDsl.global;
import static io.gatling.javaapi.core.CoreDsl.constantConcurrentUsers;
import static io.gatling.javaapi.core.CoreDsl.group;
import static io.gatling.javaapi.core.CoreDsl.jmesPath;
import static io.gatling.javaapi.core.CoreDsl.onCase;
import static io.gatling.javaapi.core.CoreDsl.pause;
import static io.gatling.javaapi.core.CoreDsl.repeat;
import static io.gatling.javaapi.core.CoreDsl.scenario;
import static io.gatling.javaapi.http.HttpDsl.http;
import static io.gatling.javaapi.http.HttpDsl.status;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.gatling.javaapi.core.Assertion;
import io.gatling.javaapi.core.ChainBuilder;
import io.gatling.javaapi.core.CheckBuilder;
import io.gatling.javaapi.core.PopulationBuilder;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;

/**
 * Prueba de carga del catalogo y de la compra (feature 025, FR-011 a FR-013). No es un test de la suite: su nombre
 * no termina en {@code Tests} ni {@code IT}, asi que surefire y failsafe no la ejecutan; se lanza con
 * {@code load-test/run.sh} (ver {@code docs/performance.md}).
 *
 * <p>
 * Parametros por propiedades del sistema: {@code baseUrl}, {@code users}, {@code duration}, {@code rampUp},
 * {@code buyers} y {@code seed}.
 *
 * <p>
 * En Gatling, una asercion sobre un grupo mide el <em>cumulated response time</em> de cada ejecucion del grupo, no
 * cada peticion. Por eso cada peticion va en su propia ejecucion de grupo: el tiempo de cada ejecucion es el de una
 * sola peticion y los percentiles de {@code browse}, {@code browse/repeat} y {@code purchase} son por peticion.
 *
 * <p>
 * Los identificadores y el vocabulario salen de la misma formula que {@code load-test/data/load-data.sql}: la
 * simulacion no consulta la base para saber que pedir.
 */
public final class CatalogAndPurchaseSimulation extends Simulation {

	private static final Pattern DURATION = Pattern.compile("(\\d+)(s|m|h)");

	private static final int PUBLISHED_PRODUCTS = 10_000;

	private static final int SCARCE_PRODUCTS = 20;

	private static final int POPULAR_PRODUCTS = 500;

	private static final int POPULAR_SERIES = 50;

	private static final int SERIES = 1_000;

	private static final int AUTHORS = 2_000;

	private static final int GENRES = 30;

	private static final int PUBLISHERS = 50;

	private static final int CUSTOMERS = 2_000;

	private static final int VOCABULARY = 200;

	private static final double POPULAR_SHARE = 0.8;

	private static final int STEPS_PER_VISIT = 5;

	private static final String[] SORTS = { "title,asc", "title,desc", "price,asc", "price,desc",
			"publicationDate,asc", "publicationDate,desc", "createdAt,asc", "createdAt,desc" };

	private static final String[] TYPES = { "MANGA", "LIBRO", "COMIC" };

	/** Problemas 409 que son el resultado esperado de competir por el stock escaso (US3-5). */
	private static final Set<String> EXPECTED_STOCK_CONFLICTS = Set.of("urn:mangateca:problem:cart-insufficient-stock",
			"urn:mangateca:problem:product-out-of-stock", "urn:mangateca:problem:insufficient-stock",
			"urn:mangateca:problem:cart-not-purchasable");

	/** Instante (ms) desde el que las peticiones se miden; antes es calentamiento. */
	private final AtomicLong measureFromMillis = new AtomicLong(Long.MAX_VALUE);

	private final Duration warmup;

	@Override
	public void before() {
		this.measureFromMillis.set(System.currentTimeMillis() + this.warmup.toMillis());
	}

	public CatalogAndPurchaseSimulation() {
		String baseUrl = System.getProperty("baseUrl", "http://localhost:8080");
		int users = Integer.parseInt(System.getProperty("users", "100"));
		Duration duration = parseDuration(System.getProperty("duration", "10m"));
		Duration rampUp = parseDuration(System.getProperty("rampUp", "1m"));
		double buyerShare = Double.parseDouble(System.getProperty("buyers", "0.2"));
		long seed = Long.parseLong(System.getProperty("seed", "42"));

		int buyers = (int) Math.round(users * buyerShare);
		int browsers = users - buyers;

		HttpProtocolBuilder protocol = http.baseUrl(baseUrl).acceptHeader("application/json");

		// El calentamiento y la ventana medida son una sola poblacion cerrada de usuarios concurrentes: durante los
		// primeros rampUp sus peticiones van al grupo "warmup", que ninguna asercion mide; despues, a "browse" y
		// "purchase". Asi la concurrencia es constante y no hay hueco entre ambas fases.
		Duration total = rampUp.plus(duration);
		this.warmup = rampUp;

		List<PopulationBuilder> populations = new ArrayList<>();
		if (browsers > 0) {
			populations.add(scenario("browse").exec(browseVisit(new Generator(browseMix(seed))))
				.injectClosed(constantConcurrentUsers(browsers).during(total)));
		}
		if (buyers > 0) {
			populations.add(scenario("purchase").exec(purchaseFlow(new Generator(buyerSessions(seed + 2))))
				.injectClosed(constantConcurrentUsers(buyers).during(total)));
		}

		List<Assertion> assertions = new ArrayList<>();
		if (browsers > 0) {
			assertions.add(details("browse").responseTime().percentile(95.0).lt(300)); // SC-001
			assertions.add(details("browse").responseTime().percentile(99.0).lt(800)); // SC-001
			assertions.add(details("browse", "repeat").responseTime().percentile(95.0).lt(50)); // SC-003
		}
		if (buyers > 0) {
			assertions.add(details("purchase").responseTime().percentile(95.0).lt(1000)); // SC-008
		}
		assertions.add(global().failedRequests().percent().lt(0.1)); // SC-002

		setUp(populations).protocols(protocol).assertions(assertions);
	}

	// ---------------------------------------------------------------------------------------------------------
	// Navegacion
	// ---------------------------------------------------------------------------------------------------------

	/**
	 * Una visita: {@value #STEPS_PER_VISIT} peticiones con una pausa corta entre ellas. Cada peticion es una
	 * ejecucion propia de su grupo; el conjunto popular va en {@code <root>/repeat}.
	 */
	private ChainBuilder browseVisit(Iterator<Map<String, Object>> mix) {
		ChainBuilder request = exec(http("#{name}").get("#{path}").check(status().is(200)));
		return repeat(STEPS_PER_VISIT).on(feed(mix).exec(phase("browse"))
			.doSwitch("#{kind}")
			.on(onCase("popular").then(group("#{root}").on(group("repeat").on(request))),
					onCase("tail").then(group("#{root}").on(request)))
			.exec(pause(Duration.ofMillis(300), Duration.ofMillis(1_200))));
	}

	/** Guarda en la sesion el grupo raiz: {@code warmup} durante el calentamiento y {@code measured} despues. */
	private ChainBuilder phase(String measured) {
		return exec(session -> session.set("root",
				(System.currentTimeMillis() < this.measureFromMillis.get()) ? "warmup" : measured));
	}

	/**
	 * Mezcla de navegacion: 80 % del conjunto popular (R10, C2) y 20 % de cola larga uniforme. Los tipos de
	 * peticion se reparten igual en ambos.
	 */
	private static Supplier<Map<String, Object>> browseMix(long seed) {
		Random random = new Random(seed);
		return () -> {
			boolean popular = random.nextDouble() < POPULAR_SHARE;
			int roll = random.nextInt(100);
			Map<String, Object> entry = new HashMap<>();
			entry.put("kind", popular ? "popular" : "tail");
			String[] request = popular ? popularRequest(random, roll) : tailRequest(random, roll);
			entry.put("name", request[0]);
			entry.put("path", request[1]);
			return entry;
		};
	}

	/** Conjunto popular fijo: 3 primeras paginas por orden, 20 filtros, 10 terminos, productos y series populares. */
	private static String[] popularRequest(Random random, int roll) {
		if (roll < 25) {
			return new String[] { "list", list(SORTS[random.nextInt(SORTS.length)], random.nextInt(3)) };
		}
		if (roll < 40) {
			return new String[] { "filter", filter(random.nextInt(20), 0) };
		}
		if (roll < 50) {
			return new String[] { "search", search(searchTerm(random, 10), 0) };
		}
		if (roll < 80) {
			return new String[] { "detail", "/api/v1/products/" + product(1 + random.nextInt(POPULAR_PRODUCTS)) };
		}
		if (roll < 85) {
			return new String[] { "series", "/api/v1/series/" + series(1 + random.nextInt(POPULAR_SERIES)) };
		}
		if (roll < 90) {
			return new String[] { "volumes",
					"/api/v1/series/" + series(1 + random.nextInt(POPULAR_SERIES)) + "/volumes?page=0" };
		}
		return new String[] { "menus", menu(random.nextInt(4), 0) };
	}

	/** Cola larga: eleccion uniforme sobre todo lo publicado. Nunca se piden los productos 10.001 a 10.500. */
	private static String[] tailRequest(Random random, int roll) {
		if (roll < 25) {
			return new String[] { "list", list(SORTS[random.nextInt(SORTS.length)], random.nextInt(500)) };
		}
		if (roll < 40) {
			return new String[] { "filter", filter(random.nextInt(1_000), random.nextInt(5)) };
		}
		if (roll < 50) {
			return new String[] { "search", search(searchTerm(random, VOCABULARY), random.nextInt(3)) };
		}
		if (roll < 80) {
			return new String[] { "detail", "/api/v1/products/" + product(1 + random.nextInt(PUBLISHED_PRODUCTS)) };
		}
		if (roll < 85) {
			return new String[] { "series", "/api/v1/series/" + series(1 + random.nextInt(SERIES)) };
		}
		if (roll < 90) {
			return new String[] { "volumes",
					"/api/v1/series/" + series(1 + random.nextInt(SERIES)) + "/volumes?page=" + random.nextInt(1) };
		}
		return new String[] { "menus", menu(random.nextInt(4), random.nextInt(4)) };
	}

	private static String list(String sort, int page) {
		return "/api/v1/products?page=" + page + "&size=20&sort=" + sort;
	}

	/** Filtro numero {@code k}: genero, autor, editorial, tipo o rango de precio, rotando por {@code k % 5}. */
	private static String filter(int k, int page) {
		String criteria = switch (k % 5) {
			case 0 -> "genreId=" + uuid("load:genre:" + ((k % GENRES) + 1));
			case 1 -> "authorId=" + uuid("load:author:" + (((k * 53) % AUTHORS) + 1));
			case 2 -> "publisherId=" + uuid("load:publisher:" + ((k % PUBLISHERS) + 1));
			case 3 -> "type=" + TYPES[k % TYPES.length];
			default -> "minPrice=" + (5_000 + (k % 20) * 500) + "&maxPrice=" + (10_000 + (k % 20) * 500);
		};
		return "/api/v1/products?page=" + page + "&size=20&" + criteria;
	}

	private static String search(String term, int page) {
		return "/api/v1/products?page=" + page + "&size=20&q=" + term;
	}

	/** Mezcla terminos del vocabulario con una palabra comun ({@code de}) y un error de escritura ({@code berserc}). */
	private static String searchTerm(Random random, int vocabularyPool) {
		int pick = random.nextInt(12);
		if (pick == 10) {
			return "de";
		}
		if (pick == 11) {
			return "berserc";
		}
		return word(random.nextInt(vocabularyPool));
	}

	/** Menus de filtros: generos, autores, editoriales y series. */
	private static String menu(int which, int page) {
		return switch (which) {
			case 0 -> "/api/v1/genres?page=0";
			case 1 -> "/api/v1/authors?page=" + (page == 0 ? 0 : page * 10);
			case 2 -> "/api/v1/publishers?page=" + Math.min(page, 2);
			default -> "/api/v1/series?page=" + (page == 0 ? 0 : page * 10);
		};
	}

	// ---------------------------------------------------------------------------------------------------------
	// Compra
	// ---------------------------------------------------------------------------------------------------------

	/**
	 * Un comprador: login, vaciar el carrito, agregar 1 o 2 productos, leer el total, crear la orden y pagarla. Cada
	 * peticion es una ejecucion propia del grupo {@code purchase}. Un 409 por stock es esperado (US3-5) y termina
	 * el recorrido del usuario; cualquier otro 409 es un fallo.
	 */
	private ChainBuilder purchaseFlow(Iterator<Map<String, Object>> sessions) {
		ChainBuilder login = exec(http("login").post("/api/v1/auth/login")
			.header("Content-Type", "application/json")
			.body(StringBody("{\"email\":\"#{email}\",\"password\":\"Mangateca2026!\"}"))
			.check(status().is(200), jmesPath("access_token").saveAs("token")));

		ChainBuilder clearCart = exec(
				http("cart-clear").delete("/api/v1/carts/me/items").header("Authorization", "Bearer #{token}")
					.check(status().is(200)));

		ChainBuilder addMain = exec(http("cart-add").post("/api/v1/carts/me/items")
			.header("Authorization", "Bearer #{token}")
			.header("Content-Type", "application/json")
			.body(StringBody("{\"productId\":\"#{mainProduct}\",\"quantity\":#{mainQuantity}}"))
			.check(status().in(200, 409).saveAs("lastStatus"))
			.checkIf((response, session) -> response.status().code() == 409)
			.then(conflictType()));

		ChainBuilder addScarce = exec(http("cart-add").post("/api/v1/carts/me/items")
			.header("Authorization", "Bearer #{token}")
			.header("Content-Type", "application/json")
			.body(StringBody("{\"productId\":\"#{scarceProduct}\",\"quantity\":#{scarceQuantity}}"))
			.check(status().in(200, 409).saveAs("lastStatus"))
			.checkIf((response, session) -> response.status().code() == 409)
			.then(conflictType()));

		ChainBuilder readCart = exec(http("cart-get").get("/api/v1/carts/me")
			.header("Authorization", "Bearer #{token}")
			.check(status().is(200), jmesPath("total").ofLong().saveAs("cartTotal")));

		ChainBuilder placeOrder = exec(http("order-place").post("/api/v1/orders")
			.header("Authorization", "Bearer #{token}")
			.header("Content-Type", "application/json")
			.body(StringBody("{\"expectedTotal\":#{cartTotal},\"shippingAddress\":{\"recipient\":\"#{recipient}\","
					+ "\"street\":\"#{street}\",\"commune\":\"Santiago\",\"region\":\"RM\",\"phone\":\"#{phone}\"}}"))
			.check(status().in(201, 409).saveAs("lastStatus"))
			.checkIf((response, session) -> response.status().code() == 409)
			.then(conflictType())
			.checkIf((response, session) -> response.status().code() == 201)
			.then(jmesPath("id").saveAs("orderId")));

		ChainBuilder pay = exec(session -> session.set("idempotencyKey", java.util.UUID.randomUUID().toString()))
			.exec(http("order-pay").post("/api/v1/orders/#{orderId}/payments")
				.header("Authorization", "Bearer #{token}")
				.header("Content-Type", "application/json")
				.header("Idempotency-Key", "#{idempotencyKey}")
				.body(StringBody("{\"paymentToken\":\"tok_load_test\"}"))
				.check(status().is(202)));

		ChainBuilder abandonAfterConflict = exitHereIf(session -> session.getInt("lastStatus") == 409);

		return feed(sessions).exec(phase("purchase"))
			.exec(inPurchase(login))
			.exec(pause(Duration.ofMillis(200), Duration.ofMillis(600)))
			.exec(inPurchase(clearCart))
			.exec(inPurchase(addMain))
			.exec(abandonAfterConflict)
			.doIf(session -> session.getBoolean("hasScarce"))
			.then(exec(inPurchase(addScarce)).exec(abandonAfterConflict))
			.exec(inPurchase(readCart))
			.exec(inPurchase(placeOrder))
			.exec(abandonAfterConflict)
			.exec(pause(Duration.ofMillis(200), Duration.ofMillis(600)))
			.exec(inPurchase(pay));
	}

	private static ChainBuilder inPurchase(ChainBuilder request) {
		return group("#{root}").on(request);
	}

	/** Un 409 solo es correcto si su {@code type} es uno de los de stock insuficiente (US3-5). */
	private static CheckBuilder conflictType() {
		return jmesPath("type").in(EXPECTED_STOCK_CONFLICTS.toArray(new String[0]));
	}

	/**
	 * Sesiones de compra: cliente de carga circular, un producto con mucho stock y, con probabilidad 0,3, uno de los
	 * 20 escasos (5 unidades) que provoca los conflictos esperados.
	 */
	private static Supplier<Map<String, Object>> buyerSessions(long seed) {
		Random random = new Random(seed);
		AtomicInteger next = new AtomicInteger();
		return () -> {
			int customer = (next.getAndIncrement() % CUSTOMERS) + 1;
			String number = String.format("%04d", customer);
			Map<String, Object> entry = new HashMap<>();
			entry.put("email", "load-customer-" + number + "@example.com");
			entry.put("recipient", "Cliente de carga " + number);
			entry.put("street", "Calle de carga " + customer);
			entry.put("phone", "+56911" + String.format("%06d", customer));
			entry.put("mainProduct", product(SCARCE_PRODUCTS + 1 + random.nextInt(PUBLISHED_PRODUCTS - SCARCE_PRODUCTS)));
			entry.put("mainQuantity", 1 + random.nextInt(2));
			boolean scarce = random.nextDouble() < 0.3;
			entry.put("hasScarce", scarce);
			entry.put("scarceProduct", product(1 + random.nextInt(SCARCE_PRODUCTS)));
			entry.put("scarceQuantity", 1 + random.nextInt(3));
			return entry;
		};
	}

	// ---------------------------------------------------------------------------------------------------------
	// Datos deterministas (misma formula que load-test/data/load-data.sql)
	// ---------------------------------------------------------------------------------------------------------

	/** Palabra {@code i} del vocabulario de titulos (4 letras): c1[i % 10] v[(i / 10) % 5] c2[(i / 50) % 4] a. */
	static String word(int i) {
		return "" + "bdgkmnrstz".charAt(i % 10) + "aeiou".charAt((i / 10) % 5) + "lnrs".charAt((i / 50) % 4) + "a";
	}

	private static String product(int n) {
		return uuid("load:product:" + n);
	}

	private static String series(int n) {
		return uuid("load:series:" + n);
	}

	/** Equivale a {@code md5(text)::uuid} de PostgreSQL. */
	static String uuid(String text) {
		try {
			byte[] digest = MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8));
			StringBuilder hex = new StringBuilder();
			for (byte b : digest) {
				hex.append(String.format("%02x", b));
			}
			return hex.substring(0, 8) + "-" + hex.substring(8, 12) + "-" + hex.substring(12, 16) + "-"
					+ hex.substring(16, 20) + "-" + hex.substring(20);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static Duration parseDuration(String value) {
		Matcher matcher = DURATION.matcher(value.trim());
		if (!matcher.matches()) {
			throw new IllegalArgumentException("Duracion invalida: " + value + " (se espera, por ejemplo, 90s, 10m o 1h)");
		}
		long amount = Long.parseLong(matcher.group(1));
		return switch (matcher.group(2)) {
			case "s" -> Duration.ofSeconds(amount);
			case "m" -> Duration.ofMinutes(amount);
			default -> Duration.ofHours(amount);
		};
	}

	/** Alimentador infinito y seguro entre hilos: los usuarios virtuales lo consumen a la vez. */
	private static final class Generator implements Iterator<Map<String, Object>> {

		private final Supplier<Map<String, Object>> supplier;

		Generator(Supplier<Map<String, Object>> supplier) {
			this.supplier = supplier;
		}

		@Override
		public boolean hasNext() {
			return true;
		}

		@Override
		public synchronized Map<String, Object> next() {
			return this.supplier.get();
		}

	}

}
