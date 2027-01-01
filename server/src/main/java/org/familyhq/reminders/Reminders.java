package org.familyhq.reminders;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.familyhq.notifications.Notification;
import org.familyhq.notifications.Notifications;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Prototype reminders, to test notifications on every device. They need a connection.
 * Offline use and presets come with the real reminders feature. Reminders are shared unless
 * marked private. Methods that take a person only ever touch reminders that person can see.
 * The public ones are for other features, which check that themselves.
 * <p>
 * A repeating reminder is one row, which moves from round to round. Its due_at is when the
 * current round is sent, and next_at is when the following one starts.
 */
@Service
public class Reminders {

	private static final Logger log = LoggerFactory.getLogger(Reminders.class);

	/** Those already warned about, so that the log is not filled every second. */
	private final Set<UUID> unreadable = ConcurrentHashMap.newKeySet();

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

	/** Starts with the first round that has not passed. */
	void addRepeating(UUID memberId, UUID id, String title, Repeat repeat, boolean isPrivate) {
		Instant dueAt = repeat.firstAtOrAfter(Instant.now());
		// Sending the same one again has no effect.
		jdbc.sql("""
				INSERT INTO reminder (id, added_by, title, due_at, private_to, repeat_every, repeat_unit, starts_at,
					time_zone, next_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
				""")
				.params(id, memberId, title, utc(dueAt), isPrivate ? memberId : null, repeat.every(),
						repeat.unit().name(), repeat.startsAt(), repeat.timeZone().getId(),
						utc(repeat.firstAfter(dueAt)))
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
					r.about IS NOT NULL AS is_for_subscription, r.repeat_every, r.repeat_unit, r.next_at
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

	/**
	 * Finishes a one-off reminder. A repeating one moves on to its next round, but only if the
	 * person saw the current one, so that two people pressing Done move it on only once.
	 * Returns whether this person can see such a reminder.
	 */
	@Transactional
	boolean markDone(UUID memberId, UUID id, Instant seenNextAt) {
		var found = jdbc.sql("SELECT repeat_every IS NOT NULL AS repeats, done_at IS NOT NULL AS done, next_at "
				+ "FROM reminder WHERE id = ? AND (private_to IS NULL OR private_to = ?) FOR UPDATE")
				.params(id, memberId)
				.query((row, number) -> new State(row.getBoolean("repeats"), row.getBoolean("done"),
						instant(row, "next_at")))
				.optional();
		if (found.isEmpty()) {
			return false;
		}
		State state = found.get();
		if (!state.repeats()) {
			return stop(memberId, id);
		}
		if (!state.done() && Objects.equals(state.nextAt(), seenNextAt)) {
			Repeat repeat = jdbc.sql("SELECT repeat_every, repeat_unit, starts_at, time_zone FROM reminder WHERE id = ?")
					.param(id)
					.query((row, number) -> repeatFrom(row))
					.single();
			Instant now = Instant.now();
			Instant dueAt = seenNextAt.isAfter(now) ? repeat.firstAtOrAfter(seenNextAt) : repeat.firstAfter(now);
			moveTo(id, dueAt, repeat.firstAfter(dueAt));
		}
		return true;
	}

	/** Finishes it for good, however it repeats. */
	boolean stop(UUID memberId, UUID id) {
		return jdbc.sql("UPDATE reminder SET done_at = coalesce(done_at, now()) "
				+ "WHERE id = ? AND (private_to IS NULL OR private_to = ?)")
				.params(id, memberId)
				.update() == 1;
	}

	private record State(boolean repeats, boolean done, Instant nextAt) {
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
		startNewRounds();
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

	/**
	 * Moves each repeating reminder whose next round has come on to the latest one that has,
	 * even if the one before was ignored. Rounds missed while the server was off count once.
	 */
	private void startNewRounds() {
		List<Round> rounds = jdbc.sql("""
				SELECT id, repeat_every, repeat_unit, starts_at, time_zone, now() AS now FROM reminder
				WHERE next_at <= now() AND done_at IS NULL
				FOR UPDATE SKIP LOCKED
				""").query((row, number) -> roundOrNull(row)).list();
		for (Round round : rounds) {
			if (round != null) {
				moveTo(round.id(), round.dueAt(), round.nextAt());
			}
		}
	}

	private record Round(UUID id, Instant dueAt, Instant nextAt) {
	}

	/** Leaves out any that cannot be read, so that the others are still sent. */
	private Round roundOrNull(ResultSet row) throws SQLException {
		UUID id = row.getObject("id", UUID.class);
		try {
			Repeat repeat = repeatFrom(row);
			Instant now = instant(row, "now");
			return new Round(id, repeat.latestAtOrBefore(now), repeat.firstAfter(now));
		}
		catch (RuntimeException ex) {
			if (unreadable.add(id)) {
				log.warn("Could not repeat reminder {}: {}", id, ex.getClass().getName());
			}
			return null;
		}
	}

	private static Repeat repeatFrom(ResultSet row) throws SQLException {
		return new Repeat(row.getInt("repeat_every"), Repeat.Unit.valueOf(row.getString("repeat_unit")),
				row.getObject("starts_at", LocalDateTime.class), ZoneId.of(row.getString("time_zone")));
	}

	/** Starts a round, which is sent when it is due. */
	private void moveTo(UUID id, Instant dueAt, Instant nextAt) {
		jdbc.sql("UPDATE reminder SET due_at = ?, next_at = ?, notified_at = NULL WHERE id = ?")
				.params(utc(dueAt), utc(nextAt), id)
				.update();
	}

	private static Instant instant(ResultSet row, String column) throws SQLException {
		OffsetDateTime time = row.getObject(column, OffsetDateTime.class);
		return time == null ? null : time.toInstant();
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

}
