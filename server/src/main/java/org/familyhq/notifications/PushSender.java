package org.familyhq.notifications;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Sends queued notifications, and tries again later when that does not work. */
@Component
class PushSender {

	private static final Logger log = LoggerFactory.getLogger(PushSender.class);

	private static final Duration TIMEOUT = Duration.ofSeconds(10);

	private final JdbcClient jdbc;

	private final PushKey key;

	private final PushServices services;

	private final HttpClient http = HttpClient.newBuilder()
			.connectTimeout(TIMEOUT)
			.followRedirects(HttpClient.Redirect.NEVER)
			.build();

	PushSender(JdbcClient jdbc, PushKey key, PushServices services) {
		this.jdbc = jdbc;
		this.key = key;
		this.services = services;
	}

	record Message(UUID id, UUID subscriptionId, String content, int attempts, long secondsLeft, String endpoint,
			byte[] deviceKey, byte[] auth) {
	}

	@Scheduled(fixedDelayString = "${family-hq.push.check-every}")
	void sendWaiting() {
		jdbc.sql("DELETE FROM push_message WHERE expires_at <= now()").update();
		for (Message message : claim()) {
			send(message);
		}
	}

	/**
	 * Sets the next attempt before sending: 30 seconds later, then 1 minute, 2 minutes and
	 * so on, up to an hour. If the server stops halfway, the message is sent again. No
	 * database lock is held while waiting for the push service.
	 */
	private List<Message> claim() {
		return jdbc.sql("""
				UPDATE push_message m
				SET attempts = attempts + 1,
					next_attempt_at = now() + make_interval(secs => least(3600, 30 * 2 ^ least(attempts, 10)))
				FROM push_subscription s
				WHERE s.id = m.subscription_id AND m.id IN (
					SELECT id FROM push_message WHERE next_attempt_at <= now()
					ORDER BY next_attempt_at LIMIT 20 FOR UPDATE SKIP LOCKED)
				RETURNING m.id, m.subscription_id, m.content, m.attempts,
					ceil(extract(epoch FROM m.expires_at - now()))::bigint AS seconds_left,
					s.endpoint, s.device_key, s.auth
				""").query(Message.class).list();
	}

	private void send(Message message) {
		URI endpoint = URI.create(message.endpoint());
		// The address itself is never logged: anyone who has it could abuse it.
		String host = endpoint.getHost();
		try {
			if (!services.isAllowed(endpoint)) {
				throw new IOException("not a known push service");
			}
			int status = http.send(requestFor(message, endpoint), HttpResponse.BodyHandlers.discarding()).statusCode();
			if (status >= 200 && status < 300) {
				jdbc.sql("DELETE FROM push_message WHERE id = ?").param(message.id()).update();
			}
			else if (status == 404 || status == 410) {
				log.info("A device at {} no longer accepts notifications, so it was removed", host);
				jdbc.sql("DELETE FROM push_subscription WHERE id = ?").param(message.subscriptionId()).update();
			}
			else {
				log.warn("{} answered {} on attempt {}", host, status, message.attempts());
			}
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
		catch (Exception ex) {
			log.warn("Could not send to {} on attempt {}: {}", host, message.attempts(), ex.toString());
		}
	}

	private HttpRequest requestFor(Message message, URI endpoint) throws Exception {
		byte[] body = WebPushEncryption.encrypt(message.content().getBytes(StandardCharsets.UTF_8),
				message.deviceKey(), message.auth());
		return HttpRequest.newBuilder(endpoint)
				.timeout(TIMEOUT)
				.header("Authorization", key.authorizationFor(endpoint))
				.header("Content-Encoding", "aes128gcm")
				.header("Content-Type", "application/octet-stream")
				// How long the push service keeps it for a device that is switched off.
				.header("TTL", Long.toString(Math.max(0, message.secondsLeft())))
				// Reminders should wake a sleeping phone.
				.header("Urgency", "high")
				.POST(HttpRequest.BodyPublishers.ofByteArray(body))
				.build();
	}

}
