package org.familyhq.subscriptions;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.familyhq.ai.AiModel;
import org.familyhq.email.Email;
import org.familyhq.subscriptions.EmailReader.Answer;
import org.familyhq.subscriptions.EmailReader.Item;
import org.familyhq.subscriptions.EmailReader.Status;
import org.junit.jupiter.api.Test;

/** The AI's answers are not trusted, because the emails it read could say anything. */
class EmailReaderTests {

	private static final List<Email> EMAILS = List.of(
			new Email("1", "billing@streamly.example", "Receipt", Instant.parse("2026-11-01T12:00:00Z"), "First"),
			new Email("2", "billing@streamly.example", "Receipt", Instant.parse("2026-12-01T12:00:00Z"), "Second"));

	private final List<String> sentText = new ArrayList<>();

	@Test
	void keepsGoodDetails() {
		assertThat(read(item("Streamly", 15.99, "usd", Frequency.MONTHLY, "2027-01-01", null, 2)))
				.satisfies(found -> {
					assertThat(found.cost()).isEqualByComparingTo("15.99");
					assertThat(found.currency()).isEqualTo("USD");
					assertThat(found.renewalDate()).isEqualTo("2027-01-01");
					assertThat(found.renewalEstimated()).isFalse();
					assertThat(found.lastEmailAt()).isEqualTo("2026-12-01T12:00:00Z");
				});
	}

	@Test
	void worksOutTheRenewalFromTheLastPayment() {
		Finding found = read(item("Streamly", 15.99, "USD", Frequency.QUARTERLY, null, "2026-11-30", 2));

		assertThat(found.renewalDate()).isEqualTo("2027-02-28");
		assertThat(found.renewalEstimated()).isTrue();
	}

	@Test
	void leavesOutDetailsThatMakeNoSense() {
		Finding found = read(item("Streamly", -1.0, "USD", null, "2199-01-01", "soon", 99));

		assertThat(found.cost()).isNull();
		assertThat(found.currency()).isNull();
		assertThat(found.renewalDate()).isNull();
		assertThat(found.lastEmailAt()).isEqualTo("2026-12-01T12:00:00Z");
		assertThat(read(item("Streamly", 5.0, "DOLLARS", null, "2026-13-45", null, 1)).cost()).isNull();
		assertThat(read(item("Streamly", Double.NaN, "USD", null, null, null, 1)).cost()).isNull();
	}

	@Test
	void tidiesNamesAndIgnoresEmptyOnes() {
		assertThat(read(item(" Stream\n\u202Ely\0 ", null, null, null, null, null, 1)).name()).isEqualTo("Stream ly");
		assertThat(read(item("x".repeat(500), null, null, null, null, null, 1)).name()).hasSize(100);
		assertThat(reader(item(" \n ", null, null, null, null, null, 1)).read(EMAILS, List.of())).isEmpty();
	}

	@Test
	void sendsNumberedEmailsAndKnownNames() {
		reader().read(EMAILS, List.of("Streamly", "Tunebox"));

		assertThat(sentText).singleElement().asString().startsWith("Known names: Streamly; Tunebox")
				.containsSubsequence("=== Email 1", "Received: 2026-11-01", "First", "=== Email 2", "Second");
	}

	@Test
	void shortensVeryLongEmailsAndSaysSo() {
		reader().read(List.of(new Email("1", "a@b.example", "Long", Instant.EPOCH, "x".repeat(50_000))), List.of());

		assertThat(sentText.getFirst()).hasSizeLessThan(21_000).endsWith("[The rest was left out.]");
	}

	private Finding read(Item item) {
		return reader(item).read(EMAILS, List.of()).getFirst();
	}

	private EmailReader reader(Item... items) {
		return new EmailReader(new AiModel() {

			@Override
			public boolean isSetUp() {
				return true;
			}

			@Override
			public <T> T read(String instructions, String text, Class<T> shape) {
				sentText.add(text);
				return shape.cast(new Answer(List.of(items)));
			}

		});
	}

	private static Item item(String name, Double cost, String currency, Frequency frequency, String renewal,
			String paid, int latestEmail) {
		return new Item(name, Status.ACTIVE, Optional.ofNullable(cost), Optional.ofNullable(currency),
				Optional.ofNullable(frequency), Optional.ofNullable(renewal), Optional.ofNullable(paid), latestEmail);
	}

}
