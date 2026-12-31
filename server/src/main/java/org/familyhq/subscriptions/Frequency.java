package org.familyhq.subscriptions;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** How often a subscription renews. */
enum Frequency {

	WEEKLY(1, ChronoUnit.WEEKS),
	MONTHLY(1, ChronoUnit.MONTHS),
	QUARTERLY(3, ChronoUnit.MONTHS),
	HALF_YEARLY(6, ChronoUnit.MONTHS),
	YEARLY(12, ChronoUnit.MONTHS);

	private final int amount;

	private final ChronoUnit unit;

	Frequency(int amount, ChronoUnit unit) {
		this.amount = amount;
		this.unit = unit;
	}

	/**
	 * The first renewal on or after a day. Always counted from the same date, so that the
	 * 31st does not become the 28th for good after one February.
	 */
	LocalDate renewalOnOrAfter(LocalDate day, LocalDate anyRenewal) {
		long count = Math.max(0, unit.between(anyRenewal, day) / amount);
		LocalDate renewal = anyRenewal.plus(count * amount, unit);
		while (renewal.isBefore(day)) {
			count++;
			renewal = anyRenewal.plus(count * amount, unit);
		}
		return renewal;
	}

}
