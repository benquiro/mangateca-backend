package com.mangateca.api.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;

/**
 * Un query string con percent-encoding inválido es un error del cliente: responde 400 Problem Details, no 500.
 * Se prueba contra el servidor real y con un socket crudo, porque el decodificado de parámetros lo hace Tomcat y
 * los clientes HTTP de Java rechazan de antemano esas URI.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MalformedQueryStringIT {

	@Value("${local.server.port}")
	private int port;

	@Test
	@DisplayName("q con bytes UTF-8 inválidos (%FF%FE) responde 400 Problem Details")
	void shouldReturn400WhenQueryHasInvalidUtf8() throws IOException {
		assertBadRequest(rawGet("/api/v1/products?q=%FF%FE"));
	}

	@Test
	@DisplayName("size con una secuencia %zz incompleta responde 400 Problem Details")
	void shouldReturn400WhenQueryHasBrokenPercentSequence() throws IOException {
		assertBadRequest(rawGet("/api/v1/products?size=%zz"));
	}

	private static void assertBadRequest(String response) {
		assertThat(response).startsWith("HTTP/1.1 400");
		assertThat(response.toLowerCase(Locale.ROOT)).contains("content-type: application/problem+json");
		assertThat(response).contains("\"status\":400").doesNotContain("InvalidParameterException", "Decode");
	}

	private String rawGet(String pathAndQuery) throws IOException {
		try (Socket socket = new Socket("localhost", this.port)) {
			socket.getOutputStream()
				.write(("GET " + pathAndQuery + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
					.getBytes(StandardCharsets.US_ASCII));
			socket.getOutputStream().flush();
			return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		}
	}

}
