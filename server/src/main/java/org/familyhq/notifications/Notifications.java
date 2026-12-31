package org.familyhq.notifications;

import java.time.Duration;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Sends notifications to people's devices. */
@Component
public class Notifications {

	/** After this, an undelivered notification is dropped. */
	private static final Duration LIFETIME = Duration.ofDays(1);

	private final JdbcClient jdbc;

	private final ObjectMapper json;

	Notifications(JdbcClient jdbc, ObjectMapper json) {
		this.jdbc = jdbc;
		this.json = json;
	}

	/**
	 * Queues a notification for every device where this person turned them on. Joins the
	 * caller's transaction, so a crash can neither lose it nor send it for work that was
	 * undone.
	 */
	public void notify(UUID memberId, Notification notification) {
		jdbc.sql("""
				INSERT INTO push_message (id, subscription_id, content, expires_at)
				SELECT gen_random_uuid(), id, ?, now() + make_interval(secs => ?)
				FROM push_subscription WHERE member_id = ?
				""").params(json.writeValueAsString(notification), LIFETIME.toSeconds(), memberId).update();
	}

}
