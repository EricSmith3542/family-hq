package org.familyhq.reminders;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import org.familyhq.reminders.Repeat.Unit;
import org.junit.jupiter.api.Test;

class RepeatTests {

	@Test
	void repeatsInEachUnit() {
		assertThat(after("2030-01-01T00:00:00Z", 1, Unit.DAYS, "2030-01-01T09:00")).isEqualTo("2030-01-01T09:00:00Z");
		assertThat(after("2030-01-01T09:00:00Z", 1, Unit.DAYS, "2030-01-01T09:00")).isEqualTo("2030-01-02T09:00:00Z");
		assertThat(after("2030-01-01T09:00:00Z", 1, Unit.WEEKS, "2030-01-01T09:00")).isEqualTo("2030-01-08T09:00:00Z");
		assertThat(after("2030-01-01T09:00:00Z", 1, Unit.MONTHS, "2030-01-01T09:00")).isEqualTo("2030-02-01T09:00:00Z");
		assertThat(after("2030-01-01T09:00:00Z", 1, Unit.YEARS, "2030-01-01T09:00")).isEqualTo("2031-01-01T09:00:00Z");
	}

	@Test
	void countsCustomIntervalsFromTheStart() {
		assertThat(after("2030-01-05T00:00:00Z", 3, Unit.DAYS, "2030-01-01T09:00")).isEqualTo("2030-01-07T09:00:00Z");
		assertThat(after("2030-01-16T00:00:00Z", 2, Unit.WEEKS, "2030-01-01T09:00")).isEqualTo("2030-01-29T09:00:00Z");
		assertThat(after("2030-08-01T00:00:00Z", 5, Unit.MONTHS, "2030-01-01T09:00")).isEqualTo("2030-11-01T09:00:00Z");
	}

	@Test
	void usesTheLastDayOfShorterMonthsAndThenReturns() {
		assertThat(after("2030-02-01T00:00:00Z", 1, Unit.MONTHS, "2030-01-31T09:00")).isEqualTo("2030-02-28T09:00:00Z");
		assertThat(after("2030-03-01T00:00:00Z", 1, Unit.MONTHS, "2030-01-31T09:00")).isEqualTo("2030-03-31T09:00:00Z");
	}

	@Test
	void keepsALeapDayForLeapYears() {
		assertThat(after("2028-03-01T00:00:00Z", 1, Unit.YEARS, "2028-02-29T09:00")).isEqualTo("2029-02-28T09:00:00Z");
		assertThat(after("2031-03-01T00:00:00Z", 1, Unit.YEARS, "2028-02-29T09:00")).isEqualTo("2032-02-29T09:00:00Z");
	}

	@Test
	void keepsTheTimeOfDayAcrossDaylightSaving() {
		Repeat daily = new Repeat(1, Unit.DAYS, LocalDateTime.parse("2030-03-30T09:00"), ZoneId.of("Europe/London"));

		assertThat(daily.firstAtOrAfter(Instant.parse("2030-03-30T00:00:00Z"))).isEqualTo("2030-03-30T09:00:00Z");
		assertThat(daily.firstAfter(Instant.parse("2030-03-30T09:00:00Z"))).isEqualTo("2030-03-31T08:00:00Z");
		assertThat(daily.firstAfter(Instant.parse("2030-10-27T00:00:00Z"))).isEqualTo("2030-10-27T09:00:00Z");
	}

	@Test
	void movesATimeThatTheClocksSkipForThatDayOnly() {
		Repeat daily = new Repeat(1, Unit.DAYS, LocalDateTime.parse("2030-03-30T01:30"), ZoneId.of("Europe/London"));

		assertThat(daily.firstAfter(Instant.parse("2030-03-30T12:00:00Z"))).isEqualTo("2030-03-31T01:30:00Z");
		assertThat(daily.firstAfter(Instant.parse("2030-03-31T12:00:00Z"))).isEqualTo("2030-04-01T00:30:00Z");
	}

	@Test
	void startsAFirstTimeInThePastAtTheNextMatchingTime() {
		assertThat(after("2030-06-12T10:00:00Z", 1, Unit.WEEKS, "2030-01-01T09:00")).isEqualTo("2030-06-18T09:00:00Z");
	}

	@Test
	void findsTheLatestRoundThatHasPassed() {
		Repeat daily = repeat(1, Unit.DAYS, "2030-01-01T09:00");

		assertThat(daily.latestAtOrBefore(Instant.parse("2030-01-10T08:00:00Z"))).isEqualTo("2030-01-09T09:00:00Z");
		assertThat(daily.latestAtOrBefore(Instant.parse("2030-01-10T09:00:00Z"))).isEqualTo("2030-01-10T09:00:00Z");
		assertThat(daily.latestAtOrBefore(Instant.parse("2029-01-01T00:00:00Z"))).isEqualTo("2030-01-01T09:00:00Z");
	}

	private static Instant after(String moment, int every, Unit unit, String startsAt) {
		return repeat(every, unit, startsAt).firstAfter(Instant.parse(moment));
	}

	private static Repeat repeat(int every, Unit unit, String startsAt) {
		return new Repeat(every, unit, LocalDateTime.parse(startsAt), ZoneId.of("UTC"));
	}

}
