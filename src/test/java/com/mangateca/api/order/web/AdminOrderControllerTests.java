package com.mangateca.api.order.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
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

import com.mangateca.api.catalog.Money;
import com.mangateca.api.catalog.config.CatalogSecurityConfiguration;
import com.mangateca.api.identity.AccountEmails;
import com.mangateca.api.identity.config.IdentitySecurityConfiguration;
import com.mangateca.api.identity.config.JwtKeyConfiguration;
import com.mangateca.api.order.application.OrderDetail;
import com.mangateca.api.order.application.OrderNotFoundException;
import com.mangateca.api.order.application.OrderStatusConflictException;
import com.mangateca.api.order.application.OrderSummary;
import com.mangateca.api.order.application.admin.AdminOrderService;
import com.mangateca.api.order.application.admin.AdminStatusChangeCommand;
import com.mangateca.api.order.application.admin.CorrectShipmentCommand;
import com.mangateca.api.order.application.payment.PaymentGatewayUnavailableException;
import com.mangateca.api.order.application.query.OrderSearchCriteria;
import com.mangateca.api.order.domain.AdminActor;
import com.mangateca.api.order.domain.Carrier;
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

	private static final String ADMIN_EMAIL = "admin@example.com";

	private static final String ADMIN_ORDERS_URI = "/api/v1/admin/orders";

	private static final String CANCEL_PAID_BODY = "{\"status\":\"CANCELLED\",\"expectedStatus\":\"PAID\",\"note\":\"  Pedido fraudulento  \"}";

	private static final Instant NOW = Instant.parse("2026-11-11T12:00:00Z");

	@Autowired
	private MockMvcTester mvc;

	@MockitoBean
	private AdminOrderService adminOrderService;

	@MockitoBean
	private AccountEmails accountEmails;

	@BeforeEach
	void setUpAdminEmail() {
		Mockito.lenient().when(this.accountEmails.findEnabledEmailById(ADMIN_ID))
			.thenReturn(Optional.of(ADMIN_EMAIL));
	}

	// --- US6 «Estado destino no permitido» (008: CANCELLED pasa a ser un destino admitido, excepción de SC-006) ---

	static Stream<Arguments> invalidStatusBodies() {
		return Stream.of(Arguments.of("status PAID", "{\"status\":\"PAID\"}"),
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

	// --- 008 US1: cancelación administrativa ---

	static Stream<Arguments> cancelWithoutNote() {
		return Stream.of(Arguments.of("sin note", "{\"status\":\"CANCELLED\",\"expectedStatus\":\"PAID\"}"),
				Arguments.of("note vacía", "{\"status\":\"CANCELLED\",\"expectedStatus\":\"PAID\",\"note\":\"\"}"),
				Arguments.of("note en blanco",
						"{\"status\":\"CANCELLED\",\"expectedStatus\":\"PAID\",\"note\":\"   \"}"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("cancelWithoutNote")
	@DisplayName("008 US1 «Cancelar sin nota»: responde 400 con errors[].field = note sin invocar el servicio")
	void shouldRejectCancellationWithoutNote(String label, String body) {
		MvcTestResult result = changeStatus(ORDER_ID.toString(), body);

		assertValidationError(result, "note");
		Mockito.verifyNoInteractions(this.adminOrderService);
	}

	static Stream<Arguments> cancelWithoutValidExpectedStatus() {
		return Stream.of(Arguments.of("sin expectedStatus", "{\"status\":\"CANCELLED\",\"note\":\"Fraude\"}"),
				Arguments.of("expectedStatus SHIPPED",
						"{\"status\":\"CANCELLED\",\"expectedStatus\":\"SHIPPED\",\"note\":\"Fraude\"}"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("cancelWithoutValidExpectedStatus")
	@DisplayName("008 FR-001: CANCELLED sin expectedStatus o con un valor no admitido responde 400 en expectedStatus")
	void shouldRejectCancellationWithoutValidExpectedStatus(String label, String body) {
		MvcTestResult result = changeStatus(ORDER_ID.toString(), body);

		assertValidationError(result, "expectedStatus");
		Mockito.verifyNoInteractions(this.adminOrderService);
	}

	@Test
	@DisplayName("008 Edge Cases: un cuerpo inválido sobre un orderId inexistente responde 400 sin buscar la orden")
	void shouldValidateBodyBeforeLookingUpOrder() {
		MvcTestResult result = changeStatus(UUID.randomUUID().toString(), "{\"status\":\"CANCELLED\"}");

		assertValidationError(result, "note");
		assertValidationError(result, "expectedStatus");
		Mockito.verifyNoInteractions(this.adminOrderService);
	}

	@Test
	@DisplayName("008 Edge Cases: un orderId mal formado responde 400")
	void shouldRejectMalformedOrderId() {
		MvcTestResult result = changeStatus("no-es-un-uuid", CANCEL_PAID_BODY);

		assertThat(result).hasStatus(400);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		Mockito.verifyNoInteractions(this.adminOrderService);
	}

	@Test
	@DisplayName("008 VI.4 / FR-015: CANCELLED responde 200; el servicio recibe Cancel con la nota recortada, expectedStatus y el autor del token")
	void shouldCancelOrder() {
		given(this.adminOrderService.changeStatus(any(AdminStatusChangeCommand.class)))
			.willReturn(detail(OrderStatus.CANCELLED));

		MvcTestResult result = changeStatus(ORDER_ID.toString(), CANCEL_PAID_BODY);

		assertThat(result).hasStatus(200);
		assertThat(json(result).path("status").asString()).isEqualTo("CANCELLED");
		ArgumentCaptor<AdminStatusChangeCommand> command = ArgumentCaptor.forClass(AdminStatusChangeCommand.class);
		Mockito.verify(this.adminOrderService).changeStatus(command.capture());
		assertThat(command.getValue()).isEqualTo(new AdminStatusChangeCommand.Cancel(ORDER_ID, OrderStatus.PAID,
				"Pedido fraudulento", new AdminActor(ADMIN_ID, ADMIN_EMAIL)));
	}

	@Test
	@DisplayName("008 FR-005 / FR-016: si la pasarela no puede reembolsar responde 503 payment-gateway-unavailable")
	void shouldMapRefundGatewayUnavailable() {
		given(this.adminOrderService.changeStatus(any(AdminStatusChangeCommand.class)))
			.willThrow(new PaymentGatewayUnavailableException());

		MvcTestResult result = changeStatus(ORDER_ID.toString(), CANCEL_PAID_BODY);

		assertThat(result).hasStatus(503);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(json(result).path("type").asString())
			.isEqualTo("urn:mangateca:problem:payment-gateway-unavailable");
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
		Mockito.verify(this.adminOrderService)
			.list(new OrderSearchCriteria(EnumSet.of(OrderStatus.PAID), null, null, null), 0, 20);
	}

	@Test
	@DisplayName("Edge Cases / FR-020: status=FOO en el listado responde 400 con el campo status sin invocar el servicio")
	void shouldRejectUnknownStatusFilter() {
		MvcTestResult result = this.mvc.get().uri(ADMIN_ORDERS_URI + "?status=FOO").with(admin()).exchange();

		assertValidationError(result, "status");
		Mockito.verifyNoInteractions(this.adminOrderService);
	}

	// --- 008 US2: filtros combinables ---

	static Stream<Arguments> invalidFilters() {
		return Stream.of(Arguments.of("status=FOO", "status"), Arguments.of("from=2026-13-40", "from"),
				Arguments.of("from=2026-11-10&to=2026-11-01", "from"),
				Arguments.of("customer=" + "a".repeat(255), "customer"), Arguments.of("to=abc", "to"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidFilters")
	@DisplayName("008 US2 «Filtro inválido»: responde 400 con el campo del filtro sin invocar el servicio")
	void shouldRejectInvalidFilter(String query, String field) {
		MvcTestResult result = this.mvc.get().uri(ADMIN_ORDERS_URI + "?" + query).with(admin()).exchange();

		assertValidationError(result, field);
		Mockito.verifyNoInteractions(this.adminOrderService);
	}

	@Test
	@DisplayName("008 VI.4 / FR-007: con los 4 filtros el servicio recibe estados deduplicados, cliente y periodo")
	void shouldPassAllFiltersToService() {
		given(this.adminOrderService.list(any(), anyInt(), anyInt()))
			.willReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

		MvcTestResult result = this.mvc.get()
			.uri(ADMIN_ORDERS_URI
					+ "?status=PAID&status=SHIPPED&status=PAID&status=&customer=ana@&from=2026-11-01&to=2026-11-30")
			.with(admin())
			.exchange();

		assertThat(result).hasStatus(200);
		Mockito.verify(this.adminOrderService)
			.list(new OrderSearchCriteria(EnumSet.of(OrderStatus.PAID, OrderStatus.SHIPPED), "ana@",
					LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)), 0, 20);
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
	@DisplayName("VI.4 / FR-021: PUT status SHIPPED responde 200 con el detalle; el servicio recibe orderId, SHIPPED, ShipmentData y el autor")
	void shouldChangeStatus() {
		given(this.adminOrderService.changeStatus(any(AdminStatusChangeCommand.class)))
			.willReturn(detail(OrderStatus.SHIPPED));

		MvcTestResult result = changeStatus(ORDER_ID.toString(),
				"{\"status\":\"SHIPPED\",\"carrier\":\"CHILEXPRESS\",\"trackingNumber\":\"99123456789\"}");

		assertThat(result).hasStatus(200);
		JsonNode order = json(result);
		assertThat(order.path("status").asString()).isEqualTo("SHIPPED");
		assertThat(order.path("customerId").asString()).isEqualTo(CUSTOMER_ID.toString());
		ArgumentCaptor<AdminStatusChangeCommand> command = ArgumentCaptor.forClass(AdminStatusChangeCommand.class);
		Mockito.verify(this.adminOrderService).changeStatus(command.capture());
		assertThat(command.getValue()).isEqualTo(new AdminStatusChangeCommand.Advance(ORDER_ID, OrderStatus.SHIPPED,
				null, new com.mangateca.api.order.application.admin.ShipmentData(
						com.mangateca.api.order.domain.Carrier.CHILEXPRESS,
						new com.mangateca.api.order.domain.TrackingNumber("99123456789")),
				new AdminActor(ADMIN_ID, ADMIN_EMAIL)));
	}

	@Test
	@DisplayName("029 FR-009 / FR-013: SHIPPED sin carrier o trackingNumber y DELIVERED con carrier responden 400")
	void shouldRejectInvalidShipmentFieldsOnStatusChange() {
		MvcTestResult withoutCarrier = changeStatus(ORDER_ID.toString(),
				"{\"status\":\"SHIPPED\",\"trackingNumber\":\"99123456789\"}");
		assertValidationError(withoutCarrier, "carrier");

		MvcTestResult withoutTracking = changeStatus(ORDER_ID.toString(),
				"{\"status\":\"SHIPPED\",\"carrier\":\"CHILEXPRESS\"}");
		assertValidationError(withoutTracking, "trackingNumber");

		MvcTestResult deliveredWithCarrier = changeStatus(ORDER_ID.toString(),
				"{\"status\":\"DELIVERED\",\"carrier\":\"STARKEN\"}");
		assertValidationError(deliveredWithCarrier, "carrier");

		Mockito.verifyNoInteractions(this.adminOrderService);
	}

	// --- 008 US3: nota del despacho ---

	static Stream<Arguments> invalidShippingNotes() {
		return Stream.of(Arguments.of("nota de 501 caracteres", "a".repeat(501)), Arguments.of("nota en blanco", "   "));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidShippingNotes")
	@DisplayName("008 US3 «Nota demasiado larga» y nota en blanco: SHIPPED responde 400 con errors[].field = note sin invocar el servicio")
	void shouldRejectInvalidShippingNote(String label, String note) {
		MvcTestResult result = changeStatus(ORDER_ID.toString(),
				"{\"status\":\"SHIPPED\",\"carrier\":\"STARKEN\",\"trackingNumber\":\"ST-1234\",\"note\":\"" + note
						+ "\"}");

		assertValidationError(result, "note");
		Mockito.verifyNoInteractions(this.adminOrderService);
	}

	@Test
	@DisplayName("008 FR-011: SHIPPED con nota recibe Advance con la nota recortada")
	void shouldTrimShippingNote() {
		given(this.adminOrderService.changeStatus(any(AdminStatusChangeCommand.class)))
			.willReturn(detail(OrderStatus.SHIPPED));

		MvcTestResult result = changeStatus(ORDER_ID.toString(),
				"{\"status\":\"SHIPPED\",\"carrier\":\"STARKEN\",\"trackingNumber\":\" ST-1234 \",\"note\":\"  nota  \"}");

		assertThat(result).hasStatus(200);
		ArgumentCaptor<AdminStatusChangeCommand> command = ArgumentCaptor.forClass(AdminStatusChangeCommand.class);
		Mockito.verify(this.adminOrderService).changeStatus(command.capture());
		assertThat(command.getValue()).isEqualTo(new AdminStatusChangeCommand.Advance(ORDER_ID, OrderStatus.SHIPPED,
				"nota", new com.mangateca.api.order.application.admin.ShipmentData(
						com.mangateca.api.order.domain.Carrier.STARKEN,
						new com.mangateca.api.order.domain.TrackingNumber("ST-1234")),
				new AdminActor(ADMIN_ID, ADMIN_EMAIL)));
	}

	// --- rechazos ---

	@Test
	@DisplayName("FR-016: una transición no permitida responde 409 order-status-conflict")
	void shouldMapStatusConflict() {
		given(this.adminOrderService.changeStatus(any(AdminStatusChangeCommand.class))).willThrow(new OrderStatusConflictException());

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
		given(this.adminOrderService.changeStatus(any(AdminStatusChangeCommand.class))).willThrow(new OrderNotFoundException());

		MvcTestResult result = changeStatus(ORDER_ID.toString(),
				"{\"status\":\"SHIPPED\",\"carrier\":\"CHILEXPRESS\",\"trackingNumber\":\"99123456789\"}");

		assertThat(result).hasStatus(404);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
	}

	@Test
	@DisplayName("FR-022: corregir despacho recorta trackingNumber y construye CorrectShipmentCommand")
	void shouldBindValidShipmentCorrection() {
		given(this.adminOrderService.correctShipment(any(CorrectShipmentCommand.class)))
			.willReturn(detail(OrderStatus.SHIPPED));

		MvcTestResult result = this.mvc.put()
			.uri(ADMIN_ORDERS_URI + "/" + ORDER_ID + "/shipment")
			.with(admin())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"carrier\":\"STARKEN\",\"trackingNumber\":\" STK-123456 \"}")
			.exchange();

		assertThat(result).hasStatus(200);
		ArgumentCaptor<CorrectShipmentCommand> captor = ArgumentCaptor.forClass(CorrectShipmentCommand.class);
		Mockito.verify(this.adminOrderService).correctShipment(captor.capture());
		CorrectShipmentCommand cmd = captor.getValue();
		assertThat(cmd.orderId()).isEqualTo(ORDER_ID);
		assertThat(cmd.carrier()).isEqualTo(Carrier.STARKEN);
		assertThat(cmd.trackingNumber().value()).isEqualTo("STK-123456");
	}

	@Test
	@DisplayName("FR-022: corregir despacho con cuerpo inválido responde 400 sin llamar al servicio")
	void shouldRejectInvalidShipmentCorrectionBody() {
		MvcTestResult missingCarrier = this.mvc.put()
			.uri(ADMIN_ORDERS_URI + "/" + ORDER_ID + "/shipment")
			.with(admin())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"trackingNumber\":\"STK-123456\"}")
			.exchange();
		assertValidationError(missingCarrier, "carrier");

		MvcTestResult badTracking = this.mvc.put()
			.uri(ADMIN_ORDERS_URI + "/" + ORDER_ID + "/shipment")
			.with(admin())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"carrier\":\"STARKEN\",\"trackingNumber\":\"ab\"}")
			.exchange();
		assertValidationError(badTracking, "trackingNumber");
		Mockito.verifyNoInteractions(this.adminOrderService);
	}

	@Test
	@DisplayName("035 S4 (#10, #11): AdminOrderSummaryResponse expone customerName y cancellationReason, y AdminOrderDetailResponse expone customerName y customerOrderCount")
	void shouldExposeCustomerNameCancellationReasonAndOrderCountInAdminOrders() {
		Money total = Money.clp(2100);
		OrderSummary summary = new OrderSummary(ORDER_ID, NOW, OrderStatus.CANCELLED, total, Money.zero(), total, 2,
				CUSTOMER_ID, CUSTOMER_EMAIL, com.mangateca.api.order.domain.CancellationReason.ADMIN, "Ana Pérez",
				NOW.plusSeconds(86_400));
		given(this.adminOrderService.list(any(OrderSearchCriteria.class), anyInt(), anyInt()))
			.willReturn(new PageImpl<>(List.of(summary), PageRequest.of(0, 20), 1));
		given(this.adminOrderService.get(ORDER_ID))
			.willReturn(detail(OrderStatus.PAID).withCustomerMetadata("Ana Pérez", 4L));

		MvcTestResult listResult = this.mvc.get().uri(ADMIN_ORDERS_URI).with(admin()).exchange();
		assertThat(listResult).hasStatusOk();
		JsonNode first = json(listResult).path("content").path(0);
		assertThat(first.path("customerName").asString()).isEqualTo("Ana Pérez");
		assertThat(first.path("cancellationReason").asString()).isEqualTo("ADMIN");

		MvcTestResult detailResult = this.mvc.get().uri(ADMIN_ORDERS_URI + "/" + ORDER_ID).with(admin()).exchange();
		assertThat(detailResult).hasStatusOk();
		JsonNode detailBody = json(detailResult);
		assertThat(detailBody.path("customerName").asString()).isEqualTo("Ana Pérez");
		assertThat(detailBody.path("customerOrderCount").asLong()).isEqualTo(4L);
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
		return jwt().jwt(j -> j.subject(ADMIN_ID.toString()))
			.authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
	}

	/** Orden de P 1050 × 2 (subtotal 2100, envío 0, total 2100) en {@code status}, con historial PENDING_PAYMENT → status. */
	private static OrderDetail detail(OrderStatus status) {
		Money total = Money.clp(2100);
		OrderSummary summary = new OrderSummary(ORDER_ID, NOW, status, total, Money.zero(), total, 2, CUSTOMER_ID,
				CUSTOMER_EMAIL);
		return new OrderDetail(summary, null, NOW.plusSeconds(1800),
				new ShippingAddress("Ana Pérez", "Av. Siempre Viva 742", "Depto 5", "Providencia", "Metropolitana",
						"+56911111111"),
				List.of(new OrderDetail.Line(UUID.randomUUID(), UUID.randomUUID(), "One Piece Vol. 1", Money.clp(1050), 2, total)),
				List.of(new OrderDetail.StatusChange(OrderStatus.PENDING_PAYMENT, null, NOW, null, null),
						new OrderDetail.StatusChange(status, null, NOW, null, null)),
				List.of(), null, null, List.of());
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
