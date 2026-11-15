package com.mangateca.api.order.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.zone.ZoneOffsetTransition;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.mangateca.api.order.domain.OrderStatus;

class OrderSearchCriteriaTests {

	private static final ZoneId SANTIAGO = ZoneId.of("America/Santiago");

	private static final LocalDate DAY = LocalDate.of(2026, 11, 5);

	@Test
	@DisplayName("FR-007 / research R9: from es inclusivo desde las 00:00 y to exclusivo desde las 00:00 del día siguiente en America/Santiago")
	void shouldResolvePeriodInStoreZone() {
		OrderSearchCriteria criteria = new OrderSearchCriteria(Set.of(), null, DAY, DAY.plusDays(2));

		assertThat(OrderSearchCriteria.STORE_ZONE).isEqualTo(SANTIAGO);
		assertThat(criteria.createdFrom()).isEqualTo(DAY.atStartOfDay(SANTIAGO).toInstant());
		assertThat(criteria.createdToExclusive()).isEqualTo(DAY.plusDays(3).atStartOfDay(SANTIAGO).toInstant());
	}

	@Test
	@DisplayName("Edge Cases: from = to cubre el día completo")
	void shouldCoverWholeDayWhenFromEqualsTo() {
		OrderSearchCriteria criteria = new OrderSearchCriteria(Set.of(), null, DAY, DAY);

		assertThat(Duration.between(criteria.createdFrom(), criteria.createdToExclusive())).isEqualTo(Duration.ofHours(24));
		Instant lastInstant = DAY.atTime(23, 59, 59, 999_999_999).atZone(SANTIAGO).toInstant();
		assertThat(lastInstant).isBefore(criteria.createdToExclusive());
	}

	@Test
	@DisplayName("Edge Cases: solo from o solo to deja abierto el otro extremo")
	void shouldLeaveMissingBoundOpen() {
		OrderSearchCriteria onlyFrom = new OrderSearchCriteria(Set.of(), null, DAY, null);
		OrderSearchCriteria onlyTo = new OrderSearchCriteria(Set.of(), null, null, DAY);

		assertThat(onlyFrom.createdFrom()).isNotNull();
		assertThat(onlyFrom.createdToExclusive()).isNull();
		assertThat(onlyTo.createdFrom()).isNull();
		assertThat(onlyTo.createdToExclusive()).isNotNull();
	}

	@Test
	@DisplayName("FR-008: from posterior a to se rechaza")
	void shouldRejectFromAfterTo() {
		assertThatThrownBy(() -> new OrderSearchCriteria(Set.of(), null, DAY.plusDays(1), DAY))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("data-model §5: el conjunto de estados se copia y vacío significa todos")
	void shouldCopyStatuses() {
		Set<OrderStatus> statuses = new HashSet<>(EnumSet.of(OrderStatus.PAID));
		OrderSearchCriteria criteria = new OrderSearchCriteria(statuses, null, null, null);
		statuses.add(OrderStatus.SHIPPED);

		assertThat(criteria.statuses()).containsExactly(OrderStatus.PAID);
		assertThat(new OrderSearchCriteria(Set.of(), null, null, null).statuses()).isEmpty();
	}

	static Stream<ZoneOffsetTransition> transitions() {
		Instant from = Instant.now();
		ZoneOffsetTransition first = SANTIAGO.getRules().nextTransition(from);
		ZoneOffsetTransition second = SANTIAGO.getRules().nextTransition(first.getInstant());
		return Stream.of(first, second);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("transitions")
	@DisplayName("Edge Cases (DST): el día de 23 o 25 horas de America/Santiago queda completo")
	void shouldCoverDaylightSavingDays(ZoneOffsetTransition transition) {
		Duration expected = transition.isGap() ? Duration.ofHours(23) : Duration.ofHours(25);
		LocalDate around = transition.getDateTimeBefore().toLocalDate();
		List<LocalDate> candidates = List.of(around.minusDays(1), around, around.plusDays(1));

		LocalDate transitionDay = candidates.stream()
			.filter(day -> !length(day).equals(Duration.ofHours(24)))
			.findFirst()
			.orElseThrow();

		assertThat(length(transitionDay)).isEqualTo(expected);
		OrderSearchCriteria criteria = new OrderSearchCriteria(Set.of(), null, transitionDay, transitionDay);
		for (Instant instant = criteria.createdFrom(); instant.isBefore(criteria.createdToExclusive());
				instant = instant.plus(Duration.ofMinutes(30))) {
			assertThat(instant.atZone(SANTIAGO).toLocalDate()).isEqualTo(transitionDay);
		}
		assertThat(criteria.createdFrom().minusNanos(1).atZone(SANTIAGO).toLocalDate()).isEqualTo(transitionDay.minusDays(1));
		assertThat(criteria.createdToExclusive().atZone(SANTIAGO).toLocalDate()).isEqualTo(transitionDay.plusDays(1));
	}

	private static Duration length(LocalDate day) {
		OrderSearchCriteria criteria = new OrderSearchCriteria(Set.of(), null, day, day);
		return Duration.between(criteria.createdFrom(), criteria.createdToExclusive());
	}

}
