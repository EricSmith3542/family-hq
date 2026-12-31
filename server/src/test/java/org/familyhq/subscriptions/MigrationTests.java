package org.familyhq.subscriptions;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.familyhq.TestPeople;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Updates a database that is already in use. */
class MigrationTests {

	private static final String REMINDERS = "SELECT id, added_by, title, due_at, notified_at, done_at, private_to "
			+ "FROM reminder ORDER BY title";

	@Test
	void addingSubscriptionsLeavesRemindersUnchanged() {
		try (PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18")) {
			postgres.start();
			var database = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
					postgres.getPassword());
			JdbcClient jdbc = JdbcClient.create(database);
			Flyway.configure().dataSource(database).target("6").load().migrate();
			jdbc.sql("INSERT INTO household_member (id, name) VALUES (?, 'Alex')").param(TestPeople.ALEX).update();
			jdbc.sql("""
					INSERT INTO reminder (id, added_by, title, due_at, notified_at, done_at, private_to) VALUES
						(gen_random_uuid(), :alex, 'Done', now(), now(), now(), NULL),
						(gen_random_uuid(), :alex, 'Private', now(), NULL, NULL, :alex),
						(gen_random_uuid(), :alex, 'Sent', now(), now(), NULL, NULL)
					""").param("alex", TestPeople.ALEX).update();
			List<Map<String, Object>> before = jdbc.sql(REMINDERS).query().listOfRows();

			Flyway.configure().dataSource(database).target("7").load().migrate();
			assertThat(before).hasSize(3);
			assertThat(jdbc.sql(REMINDERS).query().listOfRows()).isEqualTo(before);
			assertThat(jdbc.sql("SELECT count(*) FROM reminder WHERE about IS NOT NULL").query(Integer.class).single())
					.isZero();
		}
	}

}
