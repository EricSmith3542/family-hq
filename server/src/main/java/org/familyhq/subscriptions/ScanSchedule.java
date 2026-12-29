package org.familyhq.subscriptions;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * When to look through someone's email by itself.
 *
 * @param dayOfWeek 1 for Monday to 7 for Sunday. Used only for WEEKLY
 * @param timeZone the person's own, so the time stays right when clocks change
 */
record ScanSchedule(@NotNull Repeats repeats, @Min(1) @Max(7) int dayOfWeek, @NotNull LocalTime timeOfDay,
		@NotNull ZoneId timeZone) {

	enum Repeats {
		OFF, DAILY, WEEKLY
	}

	/** The first time after the given moment, or null if this is off. */
	Instant nextAfter(Instant moment) {
		if (repeats == Repeats.OFF) {
			return null;
		}
		ZonedDateTime from = moment.atZone(timeZone);
		// Each date is combined with the time afresh, or a clock change would shift it.
		var day = from.toLocalDate();
		if (repeats == Repeats.WEEKLY) {
			day = day.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(dayOfWeek)));
		}
		while (!day.atTime(timeOfDay).atZone(timeZone).isAfter(from)) {
			day = day.plusDays(repeats == Repeats.WEEKLY ? 7 : 1);
		}
		return day.atTime(timeOfDay).atZone(timeZone).toInstant();
	}

}
