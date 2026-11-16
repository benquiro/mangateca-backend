package com.mangateca.api.newsletter.scheduling;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import com.mangateca.api.newsletter.application.NewsletterService;
import com.mangateca.api.newsletter.config.NewsletterCleanupProperties;

/**
 * Habilita {@link NewsletterCleanupProperties} y registra el trabajo de limpieza salvo que
 * {@code mangateca.newsletter.cleanup.enabled=false} (perfil {@code test}).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(NewsletterCleanupProperties.class)
public class NewsletterSchedulingConfiguration {

	@Configuration(proxyBeanMethods = false)
	@EnableScheduling
	@ConditionalOnBooleanProperty(name = "mangateca.newsletter.cleanup.enabled", havingValue = true,
			matchIfMissing = true)
	static class Scheduling {

		@Bean
		NewsletterPendingCleanupJob newsletterPendingCleanupJob(NewsletterService service) {
			return new NewsletterPendingCleanupJob(service);
		}

	}

}
