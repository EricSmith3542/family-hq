package org.familyhq.subscriptions;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * What some emails said about one subscription, after checking. Details are null when the
 * emails did not say.
 *
 * @param renewalEstimated whether the date was worked out from a payment
 * @param active false if the emails say it was cancelled
 * @param lastEmailAt when the newest of those emails arrived
 */
record Finding(String name, BigDecimal cost, String currency, Frequency frequency, LocalDate renewalDate,
		boolean renewalEstimated, boolean active, String sender, Instant lastEmailAt) {
}
