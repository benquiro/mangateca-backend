package com.mangateca.api.platform.scheduling;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.Optional;
import javax.sql.DataSource;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Configuracion de bloqueo distribuido para tareas programadas mediante ShedLock y PostgreSQL (T035, FR-015, ADR-016).
 */
@Configuration(proxyBeanMethods = false)
@EnableSchedulerLock(interceptMode = EnableSchedulerLock.InterceptMode.PROXY_METHOD, defaultLockAtMostFor = "PT10M")
class SchedulerLockConfiguration {

	@Bean
	LockProvider lockProvider(ObjectProvider<DataSource> dataSourceProvider, ObjectProvider<MeterRegistry> registry) {
		DataSource dataSource = dataSourceProvider.getIfAvailable();
		if (dataSource == null) {
			// Slices web (@WebMvcTest) arrancan sin DataSource ni tareas programadas.
			return configuration -> Optional.empty();
		}
		LockProvider delegate = new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
			.withJdbcTemplate(new JdbcTemplate(dataSource))
			.usingDbTime()
			.build());
		return new MeteredLockProvider(delegate, registry.getIfAvailable());
	}

}
