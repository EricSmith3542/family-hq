package org.familyhq.identity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Browsers and phones that are signed in. */
@Component
class Devices {

	private static final int KEY_BYTES = 32;

	private final SecureRandom random = new SecureRandom();

	private final JdbcClient jdbc;

	Devices(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** The key is shown to the device once. Only a hash of it is stored. */
	record NewDevice(UUID id, String key) {
	}

	record Device(UUID id, String name, String personName, Instant signedInAt, Instant lastUsedAt) {
	}

	NewDevice signIn(UUID memberId, String name) {
		byte[] bytes = new byte[KEY_BYTES];
		random.nextBytes(bytes);
		NewDevice device = new NewDevice(UUID.randomUUID(), Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
		jdbc.sql("INSERT INTO device (id, member_id, name, key_hash) VALUES (?, ?, ?, ?)")
				.params(device.id(), memberId, name, hash(device.key()))
				.update();
		return device;
	}

	/** Whose key this is, or empty if that device was signed out. */
	Optional<SignedIn> use(String key) {
		return jdbc.sql("UPDATE device SET last_used_at = now() WHERE key_hash = ? "
				+ "RETURNING member_id, id AS device_id").param(hash(key)).query(SignedIn.class).optional();
	}

	boolean isSignedIn(SignedIn device) {
		return jdbc.sql("SELECT EXISTS (SELECT FROM device WHERE id = ? AND member_id = ?)")
				.params(device.deviceId(), device.memberId())
				.query(Boolean.class)
				.single();
	}

	List<Device> all() {
		return jdbc.sql("""
				SELECT d.id, d.name, m.name AS person_name, d.signed_in_at, d.last_used_at
				FROM device d JOIN household_member m ON m.id = d.member_id
				ORDER BY m.name, d.last_used_at DESC, d.id
				""").query(Device.class).list();
	}

	/** Its notifications stop too, because they belong to the device. */
	void signOut(UUID id) {
		jdbc.sql("DELETE FROM device WHERE id = ?").param(id).update();
	}

	void signOut(String key) {
		jdbc.sql("DELETE FROM device WHERE key_hash = ?").param(hash(key)).update();
	}

	/** A plain hash is enough: unlike a password, the key is random and cannot be guessed. */
	private static byte[] hash(String key) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
