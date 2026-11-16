package com.mangateca.api.contact.scheduling;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import com.mangateca.api.contact.application.ContactMessageService;
import com.mangateca.api.contact.config.ContactRetentionProperties;

/**
 * Habilita {@link ContactRetentionProperties} y registra el trabajo de retención salvo que
 * {@code mangateca.contact.retention.enabled=false} (perfil {@code test}).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ContactRetentionProperties.class)
public class ContactSchedulingConfiguration {

	@Configuration(proxyBeanMethods = false)
	@EnableScheduling
	@ConditionalOnBooleanProperty(name = "mangateca.contact.retention.enabled", havingValue = true,
			matchIfMissing = true)
	static class Scheduling {

		@Bean
		ContactMessageRetentionJob contactMessageRetentionJob(ContactMessageService service) {
			return new ContactMessageRetentionJob(service);
		}

	}

}
