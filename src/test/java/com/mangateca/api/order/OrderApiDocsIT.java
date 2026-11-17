package com.mangateca.api.order;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.mangateca.api.TestSecurityConfiguration;
import com.mangateca.api.TestcontainersConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * FR-026 / contrato {@code openapi.yaml}: el esquema {@code ShippingAddress}, compartido por el cuerpo de
 * {@code placeOrder} y el detalle de la orden, se publica una sola vez con las restricciones del contrato.
 */
@Import({ TestcontainersConfiguration.class, TestSecurityConfiguration.class })
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class OrderApiDocsIT {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@Autowired
	private RestTestClient client;

	@Test
	@DisplayName("Contrato: ShippingAddress tiene los obligatorios y máximos del contrato y lo usan request y response")
	void shippingAddressSchemaMatchesContract() {
		byte[] raw = this.client.get().uri("/v3/api-docs").exchange().expectStatus().isOk()
			.returnResult(byte[].class).getResponseBody();
		JsonNode docs = MAPPER.readTree(raw);
		JsonNode schemas = docs.path("components").path("schemas");
		JsonNode address = schemas.path("ShippingAddress");

		List<String> required = new ArrayList<>();
		address.path("required").forEach(name -> required.add(name.asString()));
		assertThat(required).containsExactlyInAnyOrder("recipient", "street", "commune", "region", "phone");
		Map<String, Integer> maxLengths = Map.of("recipient", 100, "street", 150, "additionalInfo", 150, "commune",
				80, "region", 80, "phone", 20);
		maxLengths.forEach((field, max) -> assertThat(address.path("properties").path(field).path("maxLength").asInt())
			.as(field + ".maxLength")
			.isEqualTo(max));
		assertThat(schemas.path("PlaceOrderRequest").path("properties").path("shippingAddress").path("$ref").asString())
			.isEqualTo("#/components/schemas/ShippingAddress");
		assertThat(schemas.path("OrderDetailResponse").path("properties").path("shippingAddress").path("$ref")
			.asString()).isEqualTo("#/components/schemas/ShippingAddress");
	}

	@Test
	@DisplayName("008 contrato: refund se publica como oneOf [$ref RefundResponse, null], sin type null junto al $ref (esquema satisfacible en 3.1)")
	void refundSchemaIsNullableReference() {
		byte[] raw = this.client.get().uri("/v3/api-docs").exchange().expectStatus().isOk()
			.returnResult(byte[].class).getResponseBody();
		JsonNode schemas = MAPPER.readTree(raw).path("components").path("schemas");

		for (String detail : List.of("OrderDetailResponse", "AdminOrderDetailResponse")) {
			JsonNode refund = schemas.path(detail).path("properties").path("refund");
			assertThat(refund.has("$ref")).as(detail + ".refund.$ref").isFalse();
			assertThat(refund.has("type")).as(detail + ".refund.type").isFalse();
			assertThat(refund.path("oneOf").get(0).path("$ref").asString()).as(detail + ".refund.oneOf[0]")
				.isEqualTo("#/components/schemas/RefundResponse");
			assertThat(refund.path("oneOf").get(1).path("type").asString()).as(detail + ".refund.oneOf[1]")
				.isEqualTo("null");
		}
	}

}
