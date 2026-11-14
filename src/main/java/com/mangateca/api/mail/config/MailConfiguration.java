package com.mangateca.api.mail.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Registra las propiedades {@code mangateca.mail.*} y comprueba al arrancar que hay servidor de correo (FR-025,
 * research R8): sin {@code spring.mail.host} la aplicación no arranca y el mensaje nombra la configuración que falta.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MailProperties.class)
public class MailConfiguration {

  /** Nombre del bean de la comprobación: {@code EmailSender} depende de él para que su error llegue primero. */
  public static final String HOST_CHECK_BEAN = "mailHostCheck";

  @Bean(HOST_CHECK_BEAN)
  InitializingBean mailHostCheck(Environment environment) {
    return () -> {
      String host = environment.getProperty("spring.mail.host");
      if (host == null || host.isBlank()) {
        throw new IllegalStateException("mangateca.mail: spring.mail.host no está configurado");
      }
    };
  }
}
