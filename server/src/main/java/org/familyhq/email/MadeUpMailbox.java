package org.familyhq.email;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.springframework.core.io.ClassPathResource;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Emails from made-up companies, for trying out the prototype. */
class MadeUpMailbox implements Mailbox {

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US);

	/** Such as {-3} for three days before the email arrived, or {30} for 30 days after. */
	private static final Pattern DAYS = Pattern.compile("\\{(-?\\d+)}");

	private static final List<MadeUpEmail> EMAILS = readEmails();

	private record MadeUpEmail(String id, String sender, String subject, int daysAgo, String text) {

		private Email toEmail() {
			Instant receivedAt = Instant.now().minus(Duration.ofDays(daysAgo));
			LocalDate day = receivedAt.atZone(ZoneOffset.UTC).toLocalDate();
			String dated = DAYS.matcher(text)
					.replaceAll(match -> day.plusDays(Integer.parseInt(match.group(1))).format(DATE));
			return new Email(id, sender, subject, receivedAt, dated);
		}

	}

	private static List<MadeUpEmail> readEmails() {
		try (InputStream file = new ClassPathResource("made-up-emails.json").getInputStream()) {
			return JsonMapper.shared().readValue(file, new TypeReference<>() {
			});
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	@Override
	public Stream<String> search(Collection<String> phrases, Instant since) {
		return EMAILS.stream()
				.map(MadeUpEmail::toEmail)
				.filter(email -> email.receivedAt().isAfter(since))
				.filter(email -> phrases.stream().anyMatch(phrase -> contains(email, phrase)))
				.sorted((a, b) -> b.receivedAt().compareTo(a.receivedAt()))
				.map(Email::id);
	}

	private static boolean contains(Email email, String phrase) {
		return (email.subject() + " " + email.text()).toLowerCase(Locale.ROOT).contains(phrase);
	}

	@Override
	public Email open(String id) {
		return EMAILS.stream().filter(email -> email.id().equals(id)).findFirst().orElseThrow().toEmail();
	}

}
