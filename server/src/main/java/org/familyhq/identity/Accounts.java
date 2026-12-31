package org.familyhq.identity;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** People's names and passwords. */
@Component
class Accounts {

	static final int MIN_PASSWORD_LENGTH = 12;

	/** bcrypt ignores anything after this. */
	static final int MAX_PASSWORD_BYTES = 72;

	static final int MAX_NAME_LENGTH = 40;

	private static final int TRIES_BEFORE_WAITING = 10;

	private static final PasswordEncoder ENCODER = new BCryptPasswordEncoder(12);

	/** Checked when the name is unknown, so that the reply takes just as long. */
	private static final String NOBODYS_HASH = ENCODER.encode("nobody has this password");

	private final JdbcClient jdbc;

	Accounts(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Where wrong passwords are counted. The two are separate, so that someone guessing on
	 * the sign-in page cannot stop a signed-in person from signing out a lost device.
	 */
	private enum Counter {

		/** One count for each name. */
		SIGN_IN("password", "member_id", "hash"),

		/** One count for each signed-in device, which checks its own person's password. */
		DEVICE("device", "id", "(SELECT hash FROM password WHERE password.member_id = device.member_id)");

		private final String table;

		private final String idColumn;

		private final String hash;

		Counter(String table, String idColumn, String hash) {
			this.table = table;
			this.idColumn = idColumn;
			this.hash = hash;
		}

	}

	/** Too many wrong passwords. Even the right one is refused until the wait is over. */
	static class MustWait extends RuntimeException {

		private final transient Duration wait;

		MustWait(Duration wait) {
			super("Too many tries", null, false, false);
			this.wait = wait;
		}

		Duration timeLeft() {
			return wait;
		}

	}

	Optional<HouseholdMember> checkPassword(String name, String password) {
		Optional<HouseholdMember> member = find(name);
		boolean matches = checkPassword(Counter.SIGN_IN, member.map(HouseholdMember::id).orElse(null), password);
		return matches ? member : Optional.empty();
	}

	/** Confirms that a signed-in person is really the one holding the device. */
	boolean confirmPassword(SignedIn device, String password) {
		return checkPassword(Counter.DEVICE, device.deviceId(), password);
	}

	private boolean checkPassword(Counter counter, UUID id, String password) {
		String hash = id == null ? null : startTry(counter, id);
		boolean matches = ENCODER.matches(password, hash == null ? NOBODYS_HASH : hash);
		if (hash == null || !matches) {
			return false;
		}
		jdbc.sql("UPDATE %s SET failed_attempts = 0, locked_until = NULL WHERE %s = ?"
				.formatted(counter.table, counter.idColumn)).param(id).update();
		return true;
	}

	/**
	 * Counts the try before checking it, so that sending many at once gains nothing.
	 * Returns the stored hash, or null if there is none to check against.
	 */
	private String startTry(Counter counter, UUID id) {
		Optional<String> hash = jdbc.sql("""
				UPDATE %s SET
					failed_attempts = failed_attempts + 1,
					locked_until = CASE WHEN failed_attempts + 1 >= :limit THEN
						now() + make_interval(mins => least(15, 2 ^ least(failed_attempts + 1 - :limit, 4))::integer) END
				WHERE %s = :id AND (locked_until IS NULL OR locked_until <= now())
				RETURNING %s
				""".formatted(counter.table, counter.idColumn, counter.hash))
				.param("limit", TRIES_BEFORE_WAITING)
				.param("id", id)
				.query(String.class)
				.optional();
		if (hash.isPresent()) {
			return hash.get();
		}
		jdbc.sql("SELECT ceil(extract(epoch FROM locked_until - now()))::bigint FROM %s WHERE %s = ?"
				.formatted(counter.table, counter.idColumn))
				.param(id)
				.query(Long.class)
				.optional()
				.ifPresent(seconds -> {
					throw new MustWait(Duration.ofSeconds(Math.max(1, seconds)));
				});
		return null;
	}

	Optional<HouseholdMember> find(String name) {
		return jdbc.sql("SELECT id, name FROM household_member WHERE lower(name) = lower(?)")
				.param(name.strip())
				.query(HouseholdMember.class)
				.optional();
	}

	List<String> names() {
		return jdbc.sql("SELECT name FROM household_member ORDER BY name").query(String.class).list();
	}

	/**
	 * Creates the account if the name is new. Otherwise replaces its password and signs
	 * out all of its devices, in case the old password was known to someone else. Call
	 * inside a transaction.
	 */
	void setPassword(String name, String password) {
		String problem = problemWith(name, password);
		if (problem != null) {
			throw new IllegalArgumentException(problem);
		}
		UUID memberId = find(name).map(HouseholdMember::id).orElseGet(() -> create(name.strip()));
		jdbc.sql("""
				INSERT INTO password (member_id, hash) VALUES (?, ?)
				ON CONFLICT (member_id) DO UPDATE SET hash = EXCLUDED.hash, failed_attempts = 0, locked_until = NULL
				""").params(memberId, ENCODER.encode(password)).update();
		jdbc.sql("DELETE FROM device WHERE member_id = ?").param(memberId).update();
	}

	private UUID create(String name) {
		UUID id = UUID.randomUUID();
		jdbc.sql("INSERT INTO household_member (id, name) VALUES (?, ?)").params(id, name).update();
		return id;
	}

	/** What to tell the person, or null if both are fine. */
	static String problemWith(String name, String password) {
		if (name.isBlank() || name.strip().length() > MAX_NAME_LENGTH || name.chars().anyMatch(Character::isISOControl)) {
			return "The name must have 1 to " + MAX_NAME_LENGTH + " characters.";
		}
		if (password.length() < MIN_PASSWORD_LENGTH) {
			return "The password must have at least " + MIN_PASSWORD_LENGTH + " characters.";
		}
		if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
			return "The password is too long. Use at most " + MAX_PASSWORD_BYTES + " characters.";
		}
		return null;
	}

}
