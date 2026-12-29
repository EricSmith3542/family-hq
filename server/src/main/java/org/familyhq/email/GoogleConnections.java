package org.familyhq.email;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.encrypt.AesBytesEncryptor;
import org.springframework.security.crypto.encrypt.AesBytesEncryptor.CipherAlgorithm;
import org.springframework.security.crypto.encrypt.BytesEncryptor;
import org.springframework.security.crypto.keygen.KeyGenerators;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/** Remembers who has let the app read their Gmail. The permission is saved encrypted. */
@Component
class GoogleConnections {

	private static final Logger log = LoggerFactory.getLogger(GoogleConnections.class);

	private static final int NONCE_BYTES = 16;

	private final GoogleClient google;

	private final JdbcClient jdbc;

	/** Null when Google is not set up. */
	private final BytesEncryptor encryptor;

	GoogleConnections(GoogleClient google, GoogleSettings settings, JdbcClient jdbc) {
		this.google = google;
		this.jdbc = jdbc;
		this.encryptor = !settings.isSetUp() ? null
				: new AesBytesEncryptor(new SecretKeySpec(HexFormat.of().parseHex(settings.tokenKey()), "AES"),
						KeyGenerators.secureRandom(NONCE_BYTES), CipherAlgorithm.GCM);
	}

	boolean canConnect() {
		return encryptor != null;
	}

	/** Swaps the code from Google's page for lasting permission. Returns false if it was not given. */
	boolean connect(UUID memberId, String code, String redirectUri) {
		GoogleClient.Permission permission = google.exchange(code, redirectUri);
		if (!permission.lastsAndCanReadEmail()) {
			return false;
		}
		String address = GmailMailbox.address(google, permission.accessToken());
		jdbc.sql("""
				INSERT INTO google_connection (member_id, email_address, refresh_token) VALUES (?, ?, ?)
				ON CONFLICT (member_id) DO UPDATE SET email_address = EXCLUDED.email_address,
					refresh_token = EXCLUDED.refresh_token, connected_at = now()
				""")
				.params(memberId, address, encryptor.encrypt(permission.refreshToken().getBytes(StandardCharsets.UTF_8)))
				.update();
		return true;
	}

	Optional<String> address(UUID memberId) {
		return jdbc.sql("SELECT email_address FROM google_connection WHERE member_id = ?")
				.param(memberId)
				.query(String.class)
				.optional();
	}

	Optional<Mailbox> mailbox(UUID memberId) {
		return refreshToken(memberId).map(token -> new GmailMailbox(google, google.accessToken(token)));
	}

	void disconnect(UUID memberId) {
		Optional<String> token;
		try {
			token = refreshToken(memberId);
		}
		catch (MailboxException ex) {
			token = Optional.empty(); // Saved with a different key, so it is useless anyway.
		}
		jdbc.sql("DELETE FROM google_connection WHERE member_id = ?").param(memberId).update();
		try {
			token.ifPresent(google::revoke);
		}
		catch (RestClientException ex) {
			// Our copy is gone either way. The person can also remove access at Google.
			log.warn("Google could not be told that a connection has ended");
		}
	}

	private Optional<String> refreshToken(UUID memberId) {
		Optional<byte[]> saved = jdbc.sql("SELECT refresh_token FROM google_connection WHERE member_id = ?")
				.param(memberId)
				.query((row, number) -> row.getBytes(1))
				.optional();
		if (saved.isEmpty()) {
			return Optional.empty();
		}
		if (encryptor == null) {
			throw new MailboxException(true, null);
		}
		try {
			return Optional.of(new String(encryptor.decrypt(saved.get()), StandardCharsets.UTF_8));
		}
		catch (IllegalStateException ex) {
			throw new MailboxException(true, ex); // The key has changed.
		}
	}

}
