package org.familyhq.subscriptions;

import java.time.Instant;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Remembers when each person's email should be scanned, and how the last scan went. */
@Component
class EmailScans {

	/** Matches the messages in EmailScan.tsx. */
	enum Problem {
		AI_NOT_SET_UP, AI_KEY_REJECTED, AI_LIMIT_REACHED, AI_UNREACHABLE, EMAIL_NOT_CONNECTED, EMAIL_MUST_RECONNECT,
		EMAIL_UNREACHABLE, INTERRUPTED, UNEXPECTED
	}

	/**
	 * @param skipped emails the AI gave no usable answer about
	 * @param moreWaiting whether it stopped at the limit
	 * @param problem why it stopped early, or null
	 */
	record Result(int emailsRead, int skipped, int found, boolean moreWaiting, Problem problem) {
	}

	record State(ScanSchedule schedule, Instant nextScanAt, boolean running, Instant finishedAt, Result lastResult) {
	}

	private final JdbcClient jdbc;

	EmailScans(JdbcClient jdbc) {
		this.jdbc = jdbc;
		// Only one server runs at a time, so a scan still marked as running at this point
		// was cut off when the server last stopped.
		jdbc.sql("UPDATE email_scan SET started_at = NULL, finished_at = now(), emails_read = 0, emails_skipped = 0, "
				+ "found = 0, more_waiting = false, problem = 'INTERRUPTED' WHERE started_at IS NOT NULL").update();
	}

	@Transactional
	public State state(UUID memberId) {
		addIfMissing(memberId);
		return find(memberId);
	}

	@Transactional
	public void setSchedule(UUID memberId, ScanSchedule schedule) {
		addIfMissing(memberId);
		jdbc.sql("""
				UPDATE email_scan SET repeats = ?, day_of_week = ?, time_of_day = ?, time_zone = ?, next_scan_at = ?
				WHERE member_id = ?
				""")
				.params(schedule.repeats().name(), schedule.dayOfWeek(), schedule.timeOfDay(),
						schedule.timeZone().getId(), utc(schedule.nextAfter(Instant.now())), memberId)
				.update();
	}

	/** Does nothing if a scan is already running. */
	@Transactional
	public void scanSoon(UUID memberId) {
		addIfMissing(memberId);
		jdbc.sql("UPDATE email_scan SET next_scan_at = now() WHERE member_id = ? AND started_at IS NULL")
				.param(memberId)
				.update();
	}

	/**
	 * Marks the longest overdue scan as running, and plans the one after it. A scan missed
	 * while the server was off happens once when it is back, however many were missed.
	 * Someone who is signed out everywhere is left out until they sign in again, because
	 * they could not see or stop it.
	 *
	 * @return whose email to scan
	 */
	@Transactional
	public Optional<UUID> startDue() {
		Optional<UUID> due = jdbc.sql("""
				SELECT member_id FROM email_scan WHERE next_scan_at <= now() AND started_at IS NULL
					AND EXISTS (SELECT FROM device WHERE device.member_id = email_scan.member_id)
				ORDER BY next_scan_at LIMIT 1 FOR UPDATE SKIP LOCKED
				""").query(UUID.class).optional();
		due.ifPresent(memberId -> jdbc
				.sql("UPDATE email_scan SET started_at = now(), next_scan_at = ? WHERE member_id = ?")
				.params(utc(find(memberId).schedule().nextAfter(Instant.now())), memberId)
				.update());
		return due;
	}

	void finish(UUID memberId, Result result) {
		jdbc.sql("""
				UPDATE email_scan SET started_at = NULL, finished_at = now(), emails_read = ?, emails_skipped = ?,
					found = ?, more_waiting = ?, problem = ?
				WHERE member_id = ?
				""")
				.params(result.emailsRead(), result.skipped(), result.found(), result.moreWaiting(),
						result.problem() == null ? null : result.problem().name(), memberId)
				.update();
	}

	private void addIfMissing(UUID memberId) {
		jdbc.sql("INSERT INTO email_scan (member_id) VALUES (?) ON CONFLICT DO NOTHING").param(memberId).update();
	}

	private State find(UUID memberId) {
		return jdbc.sql("SELECT * FROM email_scan WHERE member_id = ?").param(memberId).query((row, number) -> {
			String problem = row.getString("problem");
			return new State(
					new ScanSchedule(ScanSchedule.Repeats.valueOf(row.getString("repeats")), row.getInt("day_of_week"),
							row.getObject("time_of_day", LocalTime.class),
							ZoneId.of(row.getString("time_zone"))),
					instant(row.getObject("next_scan_at", OffsetDateTime.class)), row.getObject("started_at") != null,
					instant(row.getObject("finished_at", OffsetDateTime.class)),
					new Result(row.getInt("emails_read"), row.getInt("emails_skipped"), row.getInt("found"),
							row.getBoolean("more_waiting"), problem == null ? null : Problem.valueOf(problem)));
		}).single();
	}

	private static Instant instant(OffsetDateTime time) {
		return time == null ? null : time.toInstant();
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
	}

}
