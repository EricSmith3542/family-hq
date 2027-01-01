package org.familyhq.reminders;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * How a reminder repeats. Each round is at the same time on the clock in one time zone, so
 * daylight saving does not move it.
 *
 * @param startsAt the first round, from which all the others are counted
 */
record Repeat(int every, Unit unit, LocalDateTime startsAt, ZoneId timeZone) {

	enum Unit {

		DAYS(ChronoUnit.DAYS),
		WEEKS(ChronoUnit.WEEKS),
		MONTHS(ChronoUnit.MONTHS),
		YEARS(ChronoUnit.YEARS);

		private final ChronoUnit length;

		Unit(ChronoUnit length) {
			this.length = length;
		}

	}

	/** The first round later than a moment. */
	Instant firstAfter(Instant moment) {
		return round(countUntil(moment));
	}

	/** The first round at a moment or later. */
	Instant firstAtOrAfter(Instant moment) {
		return firstAfter(moment.minusNanos(1));
	}

	/** The last round at a moment or earlier, or the first round if none has come yet. */
	Instant latestAtOrBefore(Instant moment) {
		return round(Math.max(0, countUntil(moment) - 1));
	}

	/** How many rounds there are up to and including a moment. */
	private long countUntil(Instant moment) {
		LocalDateTime local = LocalDateTime.ofInstant(moment, timeZone);
		// Starts one short, because a change of clocks can put the estimate one too far.
		long count = Math.max(0, unit.length.between(startsAt, local) / every - 1);
		while (!round(count).isAfter(moment)) {
			count++;
		}
		return count;
	}

	/**
	 * Counted from the start each time, so that the 31st does not become the 28th for good
	 * after one February. A time that the clocks skip over is moved later for that day only.
	 */
	private Instant round(long number) {
		return startsAt.plus(number * every, unit.length).atZone(timeZone).toInstant();
	}

}
