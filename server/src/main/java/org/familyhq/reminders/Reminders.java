package org.familyhq.reminders;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.familyhq.notifications.Notification;
import org.familyhq.notifications.Notifications;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Prototype reminders, to test notifications on every device. They need a connection.
 * Offline use, repeats and presets come with the real reminders feature. Every method
 * takes the person, and only ever touches that person's reminders.
 */
@Service
class Reminders {

	private final JdbcClient jdbc;

	private final Notifications notifications;

	Reminders(JdbcClient jdbc, Notifications notifications) {
		this.jdbc = jdbc;
		this.notifications = notifications;
	}

	void add(UUID memberId, Reminder reminder) {
		// Sending the same one again has no effect.
		jdbc.sql("INSERT INTO reminder (id, member_id, title, due_at) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING")
				.params(reminder.id(), memberId, reminder.title(), utc(reminder.dueAt()))
				.update();
	}

	List<Reminder> notDone(UUID memberId) {
		return jdbc.sql("SELECT id, title, due_at FROM reminder WHERE member_id = ? AND done_at IS NULL "
				+ "ORDER BY due_at, id").param(memberId).query(Reminder.class).list();
	}

	/** Returns whether this person has such a reminder. */
	boolean snooze(UUID memberId, UUID id, Duration delay) {
		return jdbc.sql("UPDATE reminder SET due_at = ?, notified_at = NULL "
				+ "WHERE id = ? AND member_id = ? AND done_at IS NULL")
				.params(utc(Instant.now().plus(delay)), id, memberId)
				.update() == 1;
	}

	boolean markDone(UUID memberId, UUID id) {
		return jdbc.sql("UPDATE reminder SET done_at = coalesce(done_at, now()) WHERE id = ? AND member_id = ?")
				.params(id, memberId)
				.update() == 1;
	}

	record Due(UUID id, UUID memberId, String title, String name) {
	}

	/**
	 * Queues a notification for each reminder that is due. Ones that came due while the
	 * server was off are sent when it starts again.
	 */
	@Transactional
	@Scheduled(fixedDelayString = "${family-hq.reminders.check-every}")
	public void sendDue() {
		List<Due> due = jdbc.sql("""
				UPDATE reminder r SET notified_at = now() FROM household_member m
				WHERE m.id = r.member_id AND r.id IN (
					SELECT id FROM reminder
					WHERE due_at <= now() AND notified_at IS NULL AND done_at IS NULL
					FOR UPDATE SKIP LOCKED)
				RETURNING r.id, r.member_id, r.title, m.name
				""").query(Due.class).list();
		for (Due reminder : due) {
			// "as" chooses the made-up person. It goes away with real sign-in.
			String url = "/?as=" + reminder.name().toLowerCase() + "&reminder=" + reminder.id();
			notifications.notify(reminder.memberId(),
					new Notification(reminder.title(), "Tap to snooze or finish", reminder.id().toString(), url));
		}
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

}
