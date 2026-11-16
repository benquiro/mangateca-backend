package com.mangateca.api.platform;

import com.mangateca.api.platform.sharedstore.SharedStoreAvailability;
import com.mangateca.api.platform.sharedstore.SharedStoreAvailability.Operation;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/**
 * Generaciones de cache compartidas entre instancias usando Redis (T027, FR-010, FR-013, FR-014).
 *
 * <p>
 * Es parte de la API publica del modulo {@code platform} para que los modulos {@code catalog} y {@code review}
 * compartan generaciones sin conocer Redis directamente. Cuando Redis no esta disponible {@link #current(Region)}
 * devuelve {@link #UNAVAILABLE} y las invalidaciones se encolan hasta que Redis vuelve, momento en que primero se
 * vacian las caches locales y despues se ejecutan los {@code INCR} pendientes.
 */
@Component
public class SharedGenerations {

	/** Valor devuelto por {@link #current(Region)} cuando el almacen compartido no esta disponible. */
	public static final long UNAVAILABLE = -1L;

	private static final DefaultRedisScript<String> INITIALIZE_SCRIPT = initializeScript();

	/** Regiones de cache coordinadas entre instancias. */
	public enum Region {

		CATALOG("mangateca:cache:generation:catalog"),
		RATINGS("mangateca:cache:generation:ratings"),
		SALES("mangateca:cache:generation:sales");

		private final String key;

		Region(String key) {
			this.key = key;
		}

		public String key() {
			return this.key;
		}

	}

	private final @Nullable StringRedisTemplate redis;

	private final @Nullable SharedStoreAvailability availability;

	private final @Nullable Map<Region, AtomicLong> localCounters;

	private final CopyOnWriteArrayList<Runnable> clearHooks = new CopyOnWriteArrayList<>();

	private final Set<Region> pendingInvalidations = ConcurrentHashMap.newKeySet();

	@Autowired
	public SharedGenerations(ObjectProvider<StringRedisTemplate> redisProvider,
			ObjectProvider<SharedStoreAvailability> availabilityProvider) {
		this(redisProvider.getIfAvailable(), availabilityProvider.getIfAvailable(), false);
	}

	private SharedGenerations(@Nullable StringRedisTemplate redis, @Nullable SharedStoreAvailability availability,
			boolean inMemory) {
		this.redis = redis;
		this.availability = availability;
		if (inMemory || redis == null || availability == null) {
			EnumMap<Region, AtomicLong> counters = new EnumMap<>(Region.class);
			for (Region region : Region.values()) {
				counters.put(region, new AtomicLong());
			}
			this.localCounters = counters;
		}
		else {
			this.localCounters = null;
			availability.registerRecoveryHook(this::onSharedStoreRecovered);
		}
	}

	/** Instancia en memoria sin Redis, pensada exclusivamente para tests unitarios aislados. */
	public static SharedGenerations inMemory() {
		return new SharedGenerations(null, null, true);
	}

	/** Registra la accion que vacia las caches locales de la region al recuperar Redis. */
	public void onLocalCacheClear(Runnable clearAction) {
		this.clearHooks.add(clearAction);
	}

	/**
	 * Generacion vigente de {@code region}, o {@link #UNAVAILABLE} si el almacen compartido no esta disponible (en cuyo
	 * caso las lecturas deben ir a base de datos sin consultar ni llenar la cache local).
	 */
	public long current(Region region) {
		if (this.localCounters != null) {
			return this.localCounters.get(region).get();
		}
		StringRedisTemplate template = this.redis;
		SharedStoreAvailability store = this.availability;
		if (template == null || store == null) {
			return UNAVAILABLE;
		}
		return store.execute(Operation.CACHE_GENERATION, () -> readOrInitialize(template, region), () -> UNAVAILABLE);
	}

	/** Incrementa la generacion compartida tras un cambio confirmado, o deja la invalidacion pendiente si Redis cae. */
	public void invalidate(Region region) {
		if (this.localCounters != null) {
			this.localCounters.get(region).incrementAndGet();
			return;
		}
		StringRedisTemplate template = this.redis;
		SharedStoreAvailability store = this.availability;
		if (template == null || store == null) {
			return;
		}
		boolean executed = store.execute(Operation.CACHE_INVALIDATION, () -> {
			template.opsForValue().increment(region.key());
			return Boolean.TRUE;
		}, () -> Boolean.FALSE);
		if (!executed) {
			this.pendingInvalidations.add(region);
		}
	}

	private static long readOrInitialize(StringRedisTemplate template, Region region) {
		String raw = template.opsForValue().get(region.key());
		if (raw == null) {
			raw = template.execute(INITIALIZE_SCRIPT, List.of(region.key()));
		}
		if (raw == null) {
			throw new IllegalStateException("Script de generacion sin resultado para " + region.key());
		}
		return Long.parseLong(raw);
	}

	private void onSharedStoreRecovered() {
		// 1. Vaciar caches locales primero para impedir cualquier lectura vieja durante la transicion.
		for (Runnable clear : this.clearHooks) {
			clear.run();
		}
		// 2. Reproducir los INCR pendientes en Redis mientras estuvo caido.
		StringRedisTemplate template = this.redis;
		if (template == null || this.pendingInvalidations.isEmpty()) {
			return;
		}
		for (Region region : Region.values()) {
			if (this.pendingInvalidations.remove(region)) {
				try {
					template.opsForValue().increment(region.key());
				}
				catch (RuntimeException ex) {
					this.pendingInvalidations.add(region);
					throw ex;
				}
			}
		}
	}

	private static DefaultRedisScript<String> initializeScript() {
		DefaultRedisScript<String> script = new DefaultRedisScript<>();
		script.setLocation(new ClassPathResource("redis/cache-generation.lua"));
		script.setResultType(String.class);
		return script;
	}

}
