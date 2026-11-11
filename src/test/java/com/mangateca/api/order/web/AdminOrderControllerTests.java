package com.mangateca.api.order.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.mangateca.api.catalog.config.CatalogSecurityConfiguration;
import com.mangateca.api.identity.config.IdentitySecurityConfiguration;
import com.mangateca.api.identity.config.JwtKeyConfiguration;
import com.mangateca.api.order.application.AdminOrderService;
import com.mangateca.api.order.application.OrderDetail;
import com.mangateca.api.order.application.OrderNotFoundException;
import com.mangateca.api.order.application.OrderStatusConflictException;
import com.mangateca.api.order.application.OrderSummary;
import com.mangateca.api.order.domain.OrderStatus;
import com.mangateca.api.order.domain.ShippingAddress;
import com.mangateca.api.platform.security.ProblemDetailsAccessDeniedHandler;
import com.mangateca.api.platform.security.ProblemDetailsAuthenticationEntryPoint;
import com.mangateca.api.platform.security.ProblemDetailsResponseWriter;
import com.mangateca.api.platform.security.SecurityConfiguration;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(AdminOrderController.class)
@ActiveProfiles("test")
@Import({ SecurityConfiguration.class, IdentitySecurityConfiguration.class, JwtKeyConfiguration.class,
		ProblemDetailsResponseWriter.class, ProblemDetailsAuthenticationEntryPoint.class,
		ProblemDetailsAccessDeniedHandler.class, CatalogSecurityConfiguration.class, OrderMapperImpl.class })
class AdminOrderControllerTests {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final UUID ADMIN_ID = UUID.randomUUID();

	private static final UUID CUSTOMER_ID = UUID.randomUUID();

	private static final UUID ORDER_ID = UUID.randomUUID();

	private static final String CUSTOMER_EMAIL = "cliente@example.com";

	private static final String ADMIN_ORDERS_URI = "/api/v1/admin/orders";

	private static final Instant NOW = Instant.parse("2026-11-11T12:00:00Z");

	@Autowired
	private MockMvcTester mvc;

	@MockitoBean
	private AdminOrderService adminOrderService;

	// --- US6 «Estado destino no permitido» ---

	static Stream<Arguments> invalidStatusBodies() {
		return Stream.of(Arguments.of("status CANCELLED", "{\"status\":\"CANCELLED\"}"),
				Arguments.of("status PAID", "{\"status\":\"PAID\"}"),
				Arguments.of("status desconocido", "{\"status\":\"FOO\"}"), Arguments.of("sin status", "{}"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidStatusBodies")
	@DisplayName("US6 «Estado destino no permitido»: responde 400 con errors[].field = status sin invocar el servicio")
	void shouldRejectNotAllowedTargetStatus(String label, String body) {
		MvcTestResult result = changeStatus(ORDER_ID.toString(), body);

		assertValidationError(result, "status");
		Mockito.verifyNoInteractions(this.adminOrderService);
	}

	// --- flujo feliz (VI.4) ---

	@Test
	@DisplayName("VI.4 / FR-020: el listado responde 200 con customerId y customerEmail; el servicio recibe filtro y página")
	void shouldListAllOrdersWithCustomer() {
		given(this.adminOrderService.list(any(), anyInt(), anyInt()))
			.willReturn(new PageImpl<>(List.of(detail(OrderStatus.PAID).summary()), PageRequest.of(0, 20), 1));

		MvcTestResult result = this.mvc.get().uri(ADMIN_ORDERS_URI + "?status=PAID").with(admin()).exchange();

		assertThat(result).hasStatus(200);
		JsonNode page = json(result);
		JsonNode item = page.path("content").get(0);
		assertThat(item.path("id").asString()).isEqualTo(ORDER_ID.toString());
		assertThat(item.path("status").asString()).isEqualTo("PAID");
		assertThat(item.path("total").asLong()).isEqualTo(2100);
		assertThat(item.path("totalQuantity").asInt()).isEqualTo(2);
		assertThat(item.path("customerId").asString()).isEqualTo(CUSTOMER_ID.toString());
		assertThat(item.path("customerEmail").asString()).isEqualTo(CUSTOMER_EMAIL);
		assertThat(page.path("page").path("totalElements").asLong()).isEqualTo(1);
		Mockito.verify(this.adminOrderService).list(OrderStatus.PAID, 0, 20);
	}

	@Test
	@DisplayName("Edge Cases / FR-020: status=FOO en el listado responde 400 con el campo status sin invocar el servicio")
	void shouldRejectUnknownStatusFilter() {
		MvcTestResult result = this.mvc.get().uri(ADMIN_ORDERS_URI + "?status=FOO").with(admin()).exchange();

		assertValidationError(result, "status");
		Mockito.verifyNoInteractions(this.adminOrderService);
	}

	@Test
	@DisplayName("VI.4 / FR-020: el detalle de cualquier orden responde 200 con customerId y customerEmail")
	void shouldGetAnyOrderWithCustomer() {
		given(this.adminOrderService.get(ORDER_ID)).willReturn(detail(OrderStatus.PAID));

		MvcTestResult result = this.mvc.get().uri(ADMIN_ORDERS_URI + "/" + ORDER_ID).with(admin()).exchange();

		assertThat(result).hasStatus(200);
		JsonNode order = json(result);
		assertThat(order.path("id").asString()).isEqualTo(ORDER_ID.toString());
		assertThat(order.path("customerId").asString()).isEqualTo(CUSTOMER_ID.toString());
		assertThat(order.path("customerEmail").asString()).isEqualTo(CUSTOMER_EMAIL);
		assertThat(order.path("lines")).hasSize(1);
		assertThat(order.path("statusHistory")).hasSize(2);
		assertThat(order.has("cancellationReason")).isTrue();
	}

	@Test
	@DisplayName("VI.4 / FR-021: PUT status SHIPPED responde 200 con el detalle; el servicio recibe orderId y SHIPPED")
	void shouldChangeStatus() {
		given(this.adminOrderService.changeStatus(ORDER_ID, OrderStatus.SHIPPED)).willReturn(detail(OrderStatus.SHIPPED));

		MvcTestResult result = changeStatus(ORDER_ID.toString(), "{\"status\":\"SHIPPED\"}");

		assertThat(result).hasStatus(200);
		JsonNode order = json(result);
		assertThat(order.path("status").asString()).isEqualTo("SHIPPED");
		assertThat(order.path("customerId").asString()).isEqualTo(CUSTOMER_ID.toString());
		Mockito.verify(this.adminOrderService).changeStatus(ORDER_ID, OrderStatus.SHIPPED);
	}

	// --- rechazos ---

	@Test
	@DisplayName("FR-016: una transición no permitida responde 409 order-status-conflict")
	void shouldMapStatusConflict() {
		given(this.adminOrderService.changeStatus(any(), any())).willThrow(new OrderStatusConflictException());

		MvcTestResult result = changeStatus(ORDER_ID.toString(), "{\"status\":\"DELIVERED\"}");

		assertThat(result).hasStatus(409);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(json(result).path("type").asString()).isEqualTo("urn:mangateca:problem:order-status-conflict");
	}

	@Test
	@DisplayName("FR-020: el detalle de una orden inexistente responde 404")
	void shouldReturnNotFoundForMissingOrder() {
		given(this.adminOrderService.get(any())).willThrow(new OrderNotFoundException());

		MvcTestResult result = this.mvc.get().uri(ADMIN_ORDERS_URI + "/" + ORDER_ID).with(admin()).exchange();

		assertThat(result).hasStatus(404);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
	}

	@Test
	@DisplayName("FR-021: cambiar el estado de una orden inexistente responde 404")
	void shouldReturnNotFoundOnChangeStatusOfMissingOrder() {
		given(this.adminOrderService.changeStatus(any(), any())).willThrow(new OrderNotFoundException());

		MvcTestResult result = changeStatus(ORDER_ID.toString(), "{\"status\":\"SHIPPED\"}");

		assertThat(result).hasStatus(404);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
	}

	// --- helpers ---

	private MvcTestResult changeStatus(String orderId, String body) {
		return this.mvc.put()
			.uri(ADMIN_ORDERS_URI + "/" + orderId + "/status")
			.with(admin())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body)
			.exchange();
	}

	private static JwtRequestPostProcessor admin() {
		return jwt().jwt(j -> j.subject(ADMIN_ID.toString()).claim("email", "admin@example.com"))
			.authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
	}

	/** Orden de P 1050 × 2 (total 2100) en {@code status}, con historial PENDING_PAYMENT → status. */
	private static OrderDetail detail(OrderStatus status) {
		BigDecimal total = new BigDecimal("2100");
		OrderSummary summary = new OrderSummary(ORDER_ID, NOW, status, total, 2, CUSTOMER_ID, CUSTOMER_EMAIL);
		return new OrderDetail(summary, null, NOW.plusSeconds(1800),
				new ShippingAddress("Ana Pérez", "Av. Siempre Viva 742", "Depto 5", "Providencia", "Metropolitana",
						"+56911111111"),
				List.of(new OrderDetail.Line(UUID.randomUUID(), "One Piece Vol. 1", new BigDecimal("1050"), 2, total)),
				List.of(new OrderDetail.StatusChange(OrderStatus.PENDING_PAYMENT, null, NOW),
						new OrderDetail.StatusChange(status, null, NOW)),
				List.of());
	}

	private static void assertValidationError(MvcTestResult result, String field) {
		assertThat(result).hasStatus(400);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		List<String> fields = new ArrayList<>();
		for (JsonNode error : json(result).path("errors")) {
			fields.add(error.path("field").asString());
		}
		assertThat(fields).as("errors[].field").contains(field);
	}

	private static JsonNode json(MvcTestResult result) {
		return MAPPER.readTree(result.getResponse().getContentAsByteArray());
	}

}
