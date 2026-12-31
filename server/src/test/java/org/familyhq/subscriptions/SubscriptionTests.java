package org.familyhq.subscriptions;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SubscriptionTests {

	@ParameterizedTest
	@CsvSource({
			"WEEKLY,      2026-01-01, 2026-01-09, 2026-01-15",
			"MONTHLY,     2026-01-31, 2026-02-10, 2026-02-28",
			// Not the 28th, even though February's was.
			"MONTHLY,     2026-01-31, 2026-03-01, 2026-03-31",
			"QUARTERLY,   2025-11-30, 2026-01-01, 2026-02-28",
			"HALF_YEARLY, 2026-01-15, 2026-01-16, 2026-07-15",
			"YEARLY,      2024-02-29, 2026-01-01, 2026-02-28",
			"YEARLY,      2024-02-29, 2027-03-01, 2028-02-29",
			// Today counts, and one still to come is not moved earlier.
			"MONTHLY,     2026-01-05, 2026-03-05, 2026-03-05",
			"MONTHLY,     2026-09-05, 2026-03-05, 2026-09-05" })
	void countsOnFromAnyRenewal(Frequency frequency, LocalDate anyRenewal, LocalDate today, LocalDate expected) {
		assertThat(frequency.renewalOnOrAfter(today, anyRenewal)).isEqualTo(expected);
	}

	@Test
	void usesThePersonsOwnDayAndMorning() {
		Subscription netflix = new Subscription(UUID.randomUUID(), "Netflix", BigDecimal.TEN, Frequency.MONTHLY,
				LocalDate.parse("2026-07-10"), ZoneId.of("America/New_York"), 3, LocalDate.parse("2026-07-10"), false,
				UUID.randomUUID(), "Alex", false, 1);

		// Still the 10th in New York, though the 11th in UTC.
		Instant lateEvening = Instant.parse("2026-07-11T02:00:00Z");
		assertThat(netflix.nextRenewal(lateEvening)).isEqualTo("2026-07-10");
		assertThat(netflix.needsNextReminder(lateEvening)).isFalse();

		Instant nextDay = Instant.parse("2026-07-11T05:00:00Z");
		assertThat(netflix.nextRenewal(nextDay)).isEqualTo("2026-08-10");
		assertThat(netflix.needsNextReminder(nextDay)).isTrue();
		assertThat(netflix.remindAt(LocalDate.parse("2026-08-10"))).isEqualTo("2026-08-07T13:00:00Z");
	}

}
