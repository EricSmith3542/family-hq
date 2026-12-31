package org.familyhq.subscriptions;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.familyhq.reminders.Reminders;
import org.familyhq.subscriptions.SubscriptionsController.Details;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.SimplePropertyRowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * What people pay for regularly. Entries are shared unless marked private. Methods that
 * take a person only ever touch subscriptions that person can see.
 */
@Service
class Subscriptions {

	private static final String SELECT = """
			SELECT s.*, s.private_to IS NOT NULL AS is_private, s.cancelled_at IS NOT NULL AS is_cancelled,
				m.name AS added_by_name
			FROM subscription s JOIN household_member m ON m.id = s.added_by
			""";

	private static final Logger log = LoggerFactory.getLogger(Subscriptions.class);

	private static final RowMapper<Subscription> ROW = new SimplePropertyRowMapper<>(Subscription.class);

	private final JdbcClient jdbc;

	private final Reminders reminders;

	private final TransactionTemplate transaction;

	Subscriptions(JdbcClient jdbc, Reminders reminders, TransactionTemplate transaction) {
		this.jdbc = jdbc;
		this.reminders = reminders;
		this.transaction = transaction;
	}

	/** Leaves out any that cannot be read, so that the rest can still be seen. */
	List<Subscription> notCancelled(UUID memberId) {
		return jdbc.sql(SELECT + "WHERE s.cancelled_at IS NULL AND (s.private_to IS NULL OR s.private_to = ?)")
				.param(memberId)
				.query(Subscriptions::readOrNull)
				.list()
				.stream()
				.filter(Objects::nonNull)
				.toList();
	}

	private static Subscription readOrNull(ResultSet row, int number) throws SQLException {
		try {
			return ROW.mapRow(row, number);
		}
		catch (RuntimeException ex) {
			log.warn("Could not read subscription {}: {}", row.getObject("id"), ex.getClass().getName());
			return null;
		}
	}

	/**
	 * Sending the same one again has no effect. Refused if it was already added with other
	 * details, or has been cancelled since, because nothing would be saved.
	 */
	@Transactional
	public void add(UUID memberId, UUID id, Details details) {
		boolean added = jdbc.sql("""
				INSERT INTO subscription (id, name, cost, frequency, renewal_date, time_zone, remind_days_before,
					private_to, added_by)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
				""")
				.params(id, details.name().strip(), details.cost(), details.frequency().name(), details.renewalDate(),
						details.timeZone().getId(), details.remindDaysBefore(), details.isPrivate() ? memberId : null,
						memberId)
				.update() == 1;
		if (added) {
			planReminder(find(memberId, id));
			return;
		}
		// Only their own is compared. A different answer about someone else's would reveal
		// that a private one exists.
		Optional<Subscription> own = jdbc.sql(SELECT + "WHERE s.id = ? AND s.added_by = ?")
				.params(id, memberId)
				.query(Subscription.class)
				.optional();
		if (own.isPresent() && (own.get().isCancelled() || !hasDetails(own.get(), details))) {
			throw new ResponseStatusException(HttpStatus.CONFLICT);
		}
	}

	/** Compares the date that was entered, which stays the same when a renewal passes. */
	private static boolean hasDetails(Subscription saved, Details details) {
		return saved.name().equals(details.name().strip()) && saved.cost().compareTo(details.cost()) == 0
				&& saved.frequency() == details.frequency() && saved.renewalDate().equals(details.renewalDate())
				&& saved.timeZone().equals(details.timeZone())
				&& Objects.equals(saved.remindDaysBefore(), details.remindDaysBefore())
				&& saved.isPrivate() == details.isPrivate();
	}

	/**
	 * Refused if someone else edited it first. Following decision 0004, an edit by someone
	 * who had not seen that it was cancelled brings it back.
	 */
	@Transactional
	public void edit(UUID memberId, UUID id, int seenVersion, Details details) {
		Subscription old = find(memberId, id);
		requireSeen(old.isCancelled() ? old.version() - 1 : old.version(), seenVersion);
		// It can become shared, but never private. See decision 0005.
		jdbc.sql("""
				UPDATE subscription SET name = ?, cost = ?, frequency = ?, renewal_date = ?, time_zone = ?,
					remind_days_before = ?, private_to = CASE WHEN ? THEN private_to END,
					cancelled_at = NULL, cancelled_by = NULL, version = version + 1
				WHERE id = ?
				""")
				.params(details.name().strip(), details.cost(), details.frequency().name(), details.renewalDate(),
						details.timeZone().getId(), details.remindDaysBefore(), details.isPrivate(), id)
				.update();
		Subscription edited = find(memberId, id);
		// Otherwise a new cost, for example, would repeat a reminder that was finished.
		if (old.isCancelled() || remindsDifferently(old, edited)) {
			reminders.finishAbout(id);
			planReminder(edited);
		}
	}

	private static boolean remindsDifferently(Subscription a, Subscription b) {
		return !a.name().equals(b.name()) || a.frequency() != b.frequency() || !a.renewalDate().equals(b.renewalDate())
				|| !Objects.equals(a.remindDaysBefore(), b.remindDaysBefore()) || a.isPrivate() != b.isPrivate();
	}

	/** Refused if someone else edited it first, because they may still use it. */
	@Transactional
	public void cancel(UUID memberId, UUID id, int seenVersion) {
		Subscription subscription = find(memberId, id);
		if (subscription.isCancelled()) {
			return;
		}
		requireSeen(subscription.version(), seenVersion);
		jdbc.sql("UPDATE subscription SET cancelled_at = now(), cancelled_by = ?, version = version + 1 WHERE id = ?")
				.params(memberId, id)
				.update();
		reminders.finishAbout(id);
	}

	/**
	 * Once a renewal has passed, its reminder is out of date and the next one is planned.
	 * Each has its own transaction, so that one that fails does not stop the others.
	 */
	@Scheduled(fixedDelayString = "${family-hq.subscriptions.check-every}")
	public void planNextReminders() {
		List<UUID> ids = jdbc.sql("SELECT id FROM subscription WHERE cancelled_at IS NULL AND remind_days_before IS NOT NULL")
				.query(UUID.class)
				.list();
		for (UUID id : ids) {
			try {
				transaction.executeWithoutResult(status -> planNextReminder(id));
			}
			catch (RuntimeException ex) {
				log.warn("Could not plan the next reminder for subscription {}: {}", id, ex.getClass().getName());
			}
		}
	}

	/** Checks again once it is locked, because it may have been edited or cancelled. */
	private void planNextReminder(UUID id) {
		jdbc.sql(SELECT + "WHERE s.id = ? AND s.cancelled_at IS NULL AND s.remind_days_before IS NOT NULL FOR UPDATE OF s")
				.param(id)
				.query(Subscription.class)
				.optional()
				.filter(subscription -> subscription.needsNextReminder(Instant.now()))
				.ifPresent(subscription -> {
					reminders.finishSentAbout(id);
					planReminder(subscription);
				});
	}

	private void planReminder(Subscription subscription) {
		if (subscription.remindDaysBefore() == null) {
			return;
		}
		LocalDate renewal = subscription.nextRenewal(Instant.now());
		reminders.addAbout(subscription.id(), subscription.addedBy(), subscription.reminderTitle(renewal),
				subscription.remindAt(renewal), subscription.isPrivate());
		jdbc.sql("UPDATE subscription SET reminded_renewal = ? WHERE id = ?")
				.params(renewal, subscription.id())
				.update();
	}

	/** Locks it, so that two people cannot change it at once. */
	private Subscription find(UUID memberId, UUID id) {
		// Someone else's private one looks the same as one that does not exist.
		return jdbc.sql(SELECT + "WHERE s.id = ? AND (s.private_to IS NULL OR s.private_to = ?) FOR UPDATE OF s")
				.params(id, memberId)
				.query(Subscription.class)
				.optional()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	private static void requireSeen(int version, int seenVersion) {
		if (version != seenVersion) {
			throw new ResponseStatusException(HttpStatus.CONFLICT);
		}
	}

}
