package org.familyhq.subscriptions;

import java.time.LocalDate;
import java.time.Period;

/** How often a subscription is paid for. Matches the database and subscription.ts. */
enum Frequency {

	WEEKLY(Period.ofWeeks(1)), MONTHLY(Period.ofMonths(1)), QUARTERLY(Period.ofMonths(3)),
	HALF_YEARLY(Period.ofMonths(6)), YEARLY(Period.ofYears(1));

	private final Period period;

	Frequency(Period period) {
		this.period = period;
	}

	LocalDate after(LocalDate payment) {
		return payment.plus(period);
	}

}
