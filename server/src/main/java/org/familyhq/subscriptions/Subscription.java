package org.familyhq.subscriptions;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;

/**
 * Something people pay for regularly.
 *
 * @param renewalDate any one renewal, which may have passed
 * @param remindDaysBefore null for no reminder
 * @param remindedRenewal the renewal that the latest reminder is about, or null
 * @param isPrivate whether only the person who added it can see it
 */
record Subscription(UUID id, String name, BigDecimal cost, Frequency frequency, LocalDate renewalDate, ZoneId timeZone,
		Integer remindDaysBefore, LocalDate remindedRenewal, boolean isPrivate, UUID addedBy, String addedByName,
		boolean isCancelled, int version) {

	private static final LocalTime REMIND_AT = LocalTime.of(9, 0);

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);

	/** Today's, if it renews today. */
	LocalDate nextRenewal(Instant now) {
		return frequency.renewalOnOrAfter(today(now), renewalDate);
	}

	/** Whether the renewal that the latest reminder was about has passed. */
	boolean needsNextReminder(Instant now) {
		return remindedRenewal == null || remindedRenewal.isBefore(today(now));
	}

	/** May have passed, if the renewal is closer than the chosen number of days. */
	Instant remindAt(LocalDate renewal) {
		return renewal.minusDays(remindDaysBefore).atTime(REMIND_AT).atZone(timeZone).toInstant();
	}

	String reminderTitle(LocalDate renewal) {
		return name + " renews on " + DATE.format(renewal);
	}

	private LocalDate today(Instant now) {
		return now.atZone(timeZone).toLocalDate();
	}

}
