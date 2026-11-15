package com.mangateca.api.platform.sharedstore;

import io.lettuce.core.ClientOptions;
import java.net.URI;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.data.redis.autoconfigure.DataRedisConnectionDetails;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.util.StringUtils;

/**
 * Configuracion del almacen compartido (Redis): exige conexion y contrasena antes de conectar a la base de
 * datos o a Redis (FR-012a, FR-012b) y hace que Lettuce rechace comandos de inmediato cuando no hay conexion.
 */
@Configuration(proxyBeanMethods = false)
public class SharedStoreConfiguration {

	private static final String BOOT_PROPERTIES_CONFIG =
			"org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration";

	/**
	 * Valida las propiedades de Redis antes de instanciar ningun bean cuando la conexion proviene de
	 * {@code spring.data.redis.*} (FR-012a, FR-012b).
	 */
	@Bean
	static BeanFactoryPostProcessor sharedStorePropertiesValidator(Environment environment) {
		return beanFactory -> {
			if (usesPropertiesConnection(beanFactory)) {
				validateFromEnvironment(environment);
			}
		};
	}

	/**
	 * Valida una conexion de servicio programatica antes de inicializar {@link DataSource} o
	 * {@link RedisConnectionFactory}.
	 */
	@Bean
	static BeanPostProcessor sharedStoreStartupValidator(ObjectProvider<DataRedisConnectionDetails> detailsProvider,
			Environment environment) {
		return new BeanPostProcessor() {
			private final AtomicBoolean validated = new AtomicBoolean();

			@Override
			public Object postProcessBeforeInitialization(Object bean, String beanName) {
				if ((bean instanceof DataSource || bean instanceof RedisConnectionFactory)
						&& this.validated.compareAndSet(false, true)) {
					DataRedisConnectionDetails details = detailsProvider.getIfAvailable();
					if (details == null) {
						throw new IllegalStateException(
								"Falta configurar la conexion al almacen compartido (MANGATECA_REDIS_HOST).");
					}
					if (!environment.acceptsProfiles(Profiles.of("dev"))
							&& !StringUtils.hasText(details.getPassword())) {
						throw new IllegalStateException(
								"Falta configurar la contrasena del almacen compartido fuera del perfil dev (MANGATECA_REDIS_PASSWORD).");
					}
				}
				return bean;
			}
		};
	}

	@Bean
	LettuceClientOptionsBuilderCustomizer rejectCommandsWhenDisconnected() {
		return builder -> builder.disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS);
	}

	private static boolean usesPropertiesConnection(ConfigurableListableBeanFactory beanFactory) {
		String[] names = beanFactory.getBeanNamesForType(DataRedisConnectionDetails.class, true, false);
		if (names.length == 0) {
			return beanFactory.getBeanNamesForType(DataSource.class, true, false).length > 0
					|| beanFactory.getBeanNamesForType(RedisConnectionFactory.class, true, false).length > 0;
		}
		for (String name : names) {
			BeanDefinition definition = beanFactory.containsBeanDefinition(name)
					? beanFactory.getBeanDefinition(name)
					: null;
			if (definition == null || !BOOT_PROPERTIES_CONFIG.equals(definition.getFactoryBeanName())) {
				return false;
			}
		}
		return true;
	}

	static void validateFromEnvironment(Environment environment) {
		String host = environment.getProperty("spring.data.redis.host");
		String url = environment.getProperty("spring.data.redis.url");
		if (!StringUtils.hasText(host) && !StringUtils.hasText(url)) {
			throw new IllegalStateException(
					"Falta configurar el host o URL del almacen compartido (MANGATECA_REDIS_HOST).");
		}
		if (!environment.acceptsProfiles(Profiles.of("dev")) && !hasPassword(environment, url)) {
			throw new IllegalStateException(
					"Falta configurar la contrasena del almacen compartido fuera del perfil dev (MANGATECA_REDIS_PASSWORD).");
		}
	}

	private static boolean hasPassword(Environment environment, @Nullable String url) {
		if (StringUtils.hasText(environment.getProperty("spring.data.redis.password"))) {
			return true;
		}
		if (!StringUtils.hasText(url)) {
			return false;
		}
		try {
			String userInfo = URI.create(url.trim()).getUserInfo();
			if (!StringUtils.hasText(userInfo)) {
				return false;
			}
			int colon = userInfo.indexOf(':');
			String urlPassword = (colon >= 0) ? userInfo.substring(colon + 1) : userInfo;
			return StringUtils.hasText(urlPassword);
		}
		catch (IllegalArgumentException ignored) {
			return false;
		}
	}

}
