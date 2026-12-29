package org.familyhq.subscriptions;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;

import org.familyhq.subscriptions.ScanSchedule.Repeats;
import org.junit.jupiter.api.Test;

class ScanScheduleTests {

	private static final ZoneId DENVER = ZoneId.of("America/Denver");

	/** A Tuesday, 7:00 in Denver. */
	private static final Instant TUESDAY_7AM = Instant.parse("2026-12-29T14:00:00Z");

	@Test
	void offMeansNever() {
		assertThat(schedule(Repeats.OFF, 1, "07:00").nextAfter(TUESDAY_7AM)).isNull();
	}

	@Test
	void dailyIsLaterTodayOrTomorrow() {
		assertThat(schedule(Repeats.DAILY, 1, "08:00").nextAfter(TUESDAY_7AM)).isEqualTo("2026-12-29T15:00:00Z");
		assertThat(schedule(Repeats.DAILY, 1, "06:00").nextAfter(TUESDAY_7AM)).isEqualTo("2026-12-30T13:00:00Z");
		// Exactly now does not count, or a scan would start itself again.
		assertThat(schedule(Repeats.DAILY, 1, "07:00").nextAfter(TUESDAY_7AM)).isEqualTo("2026-12-30T14:00:00Z");
	}

	@Test
	void weeklyIsOnTheChosenDay() {
		assertThat(schedule(Repeats.WEEKLY, 2, "08:00").nextAfter(TUESDAY_7AM)).isEqualTo("2026-12-29T15:00:00Z");
		assertThat(schedule(Repeats.WEEKLY, 2, "07:00").nextAfter(TUESDAY_7AM)).isEqualTo("2027-01-05T14:00:00Z");
		assertThat(schedule(Repeats.WEEKLY, 1, "07:00").nextAfter(TUESDAY_7AM)).isEqualTo("2027-01-04T14:00:00Z");
	}

	@Test
	void theTimeStaysRightWhenClocksChange() {
		// Clocks go forward on Sunday, March 14, 2027. 2:30 does not exist that day.
		Instant saturday = Instant.parse("2027-03-13T14:00:00Z");
		assertThat(schedule(Repeats.DAILY, 1, "07:00").nextAfter(saturday)).isEqualTo("2027-03-14T13:00:00Z");
		assertThat(schedule(Repeats.DAILY, 1, "02:30").nextAfter(saturday)).isEqualTo("2027-03-14T09:30:00Z");
		assertThat(schedule(Repeats.DAILY, 1, "02:30").nextAfter(Instant.parse("2027-03-14T09:30:00Z")))
				.isEqualTo("2027-03-15T08:30:00Z");
	}

	private static ScanSchedule schedule(Repeats repeats, int day, String time) {
		return new ScanSchedule(repeats, day, LocalTime.parse(time), DENVER);
	}

}
