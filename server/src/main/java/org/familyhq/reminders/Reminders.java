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
 * Offline use, repeats and presets come with the real reminders feature. Reminders are
 * shared unless marked private. Methods that take a person only ever touch reminders that
 * person can see. The public ones are for other features, which check that themselves.
 */
@Service
public class Reminders {

	private final JdbcClient jdbc;

	private final Notifications notifications;

	Reminders(JdbcClient jdbc, Notifications notifications) {
		this.jdbc = jdbc;
		this.notifications = notifications;
	}

	void add(UUID memberId, UUID id, String title, Instant dueAt, boolean isPrivate) {
		// Sending the same one again has no effect.
		jdbc.sql("INSERT INTO reminder (id, added_by, title, due_at, private_to) VALUES (?, ?, ?, ?, ?) "
				+ "ON CONFLICT DO NOTHING")
				.params(id, memberId, title, utc(dueAt), isPrivate ? memberId : null)
				.update();
	}

	/**
	 * Adds a reminder for another feature.
	 *
	 * @param about the id of what it is about, used to find it again
	 * @param dueAt sent at once if this has passed
	 */
	public void addAbout(UUID about, UUID memberId, String title, Instant dueAt, boolean isPrivate) {
		UUID id = UUID.randomUUID();
		add(memberId, id, title, dueAt, isPrivate);
		jdbc.sql("UPDATE reminder SET about = ? WHERE id = ?").params(about, id).update();
	}

	/** Finishes every reminder about something. */
	public void finishAbout(UUID about) {
		jdbc.sql("UPDATE reminder SET done_at = now() WHERE about = ? AND done_at IS NULL").param(about).update();
	}

	/** The same, but leaves those still to be sent, such as one that someone snoozed. */
	public void finishSentAbout(UUID about) {
		jdbc.sql("UPDATE reminder SET done_at = now() WHERE about = ? AND done_at IS NULL AND notified_at IS NOT NULL")
				.param(about)
				.update();
	}

	List<Reminder> notDone(UUID memberId) {
		// Subscriptions are the only feature that adds reminders about something.
		return jdbc.sql("""
				SELECT r.id, r.title, r.due_at, r.private_to IS NOT NULL AS is_private, m.name AS added_by,
					r.about IS NOT NULL AS is_for_subscription
				FROM reminder r JOIN household_member m ON m.id = r.added_by
				WHERE (r.private_to IS NULL OR r.private_to = ?) AND r.done_at IS NULL
				ORDER BY r.due_at, r.id
				""").param(memberId).query(Reminder.class).list();
	}

	/** Returns whether this person can see such a reminder. */
	boolean snooze(UUID memberId, UUID id, Duration delay) {
		return jdbc.sql("UPDATE reminder SET due_at = ?, notified_at = NULL "
				+ "WHERE id = ? AND (private_to IS NULL OR private_to = ?) AND done_at IS NULL")
				.params(utc(Instant.now().plus(delay)), id, memberId)
				.update() == 1;
	}

	boolean markDone(UUID memberId, UUID id) {
		return jdbc.sql("UPDATE reminder SET done_at = coalesce(done_at, now()) "
				+ "WHERE id = ? AND (private_to IS NULL OR private_to = ?)")
				.params(id, memberId)
				.update() == 1;
	}

	record Due(UUID id, UUID memberId, String title) {
	}

	/**
	 * Queues a notification for everyone who can see a reminder that is due. Ones that came due while the
	 * server was off are sent when it starts again.
	 */
	@Transactional
	@Scheduled(fixedDelayString = "${family-hq.reminders.check-every}")
	public void sendDue() {
		List<Due> due = jdbc.sql("""
				WITH due AS (
					UPDATE reminder SET notified_at = now() WHERE id IN (
						SELECT id FROM reminder
						WHERE due_at <= now() AND notified_at IS NULL AND done_at IS NULL
						FOR UPDATE SKIP LOCKED)
					RETURNING id, title, private_to)
				SELECT due.id, m.id AS member_id, due.title
				FROM due JOIN household_member m ON due.private_to IS NULL OR due.private_to = m.id
				""").query(Due.class).list();
		for (Due reminder : due) {
			String url = "/?reminder=" + reminder.id();
			notifications.notify(reminder.memberId(),
					new Notification(reminder.title(), "Tap to snooze or finish", reminder.id().toString(), url));
		}
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

}
