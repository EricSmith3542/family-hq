package org.familyhq.subscriptions;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.familyhq.ai.AiAnswerException;
import org.familyhq.ai.AiModel;
import org.familyhq.ai.AiUnavailableException;
import org.familyhq.email.Email;
import org.familyhq.email.Mailbox;
import org.familyhq.email.MailboxException;
import org.familyhq.email.Mailboxes;
import org.familyhq.subscriptions.EmailScans.Problem;
import org.familyhq.subscriptions.EmailScans.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Looks through people's email for subscriptions, one person at a time. */
@Service
class EmailScanner {

	private static final Logger log = LoggerFactory.getLogger(EmailScanner.class);

	/** Only emails containing one of these are ever sent to the AI. */
	static final List<String> PHRASES = List.of("subscription", "subscribed", "membership", "receipt", "invoice",
			"renewal", "renews", "renew", "recurring", "billing", "free trial");

	/** Long enough to include the last payment for something paid yearly. */
	private static final Duration LOOK_BACK = Duration.ofDays(400);

	private static final int EMAILS_PER_QUESTION = 10;

	private final Mailboxes mailboxes;

	private final AiModel ai;

	private final EmailReader reader;

	private final Subscriptions subscriptions;

	private final EmailScans scans;

	private final JdbcClient jdbc;

	private final int maxEmails;

	EmailScanner(Mailboxes mailboxes, AiModel ai, EmailReader reader, Subscriptions subscriptions, EmailScans scans,
			JdbcClient jdbc, @Value("${family-hq.subscriptions.max-emails-per-scan}") int maxEmails) {
		this.mailboxes = mailboxes;
		this.ai = ai;
		this.reader = reader;
		this.subscriptions = subscriptions;
		this.scans = scans;
		this.jdbc = jdbc;
		this.maxEmails = maxEmails;
	}

	@Scheduled(fixedDelayString = "${family-hq.subscriptions.check-every}")
	void scanDue() {
		Optional<UUID> memberId;
		while ((memberId = scans.startDue()).isPresent()) {
			scans.finish(memberId.get(), scan(memberId.get()));
		}
	}

	/** Counts as it goes, so that a scan that stops early still says what it did. */
	private static class Progress {

		private int read;

		private int skipped;

		private int found;

		private boolean moreWaiting;

		private Result result(Problem problem) {
			return new Result(read, skipped, found, moreWaiting, problem);
		}

	}

	private Result scan(UUID memberId) {
		Progress progress = new Progress();
		try {
			if (!ai.isSetUp()) {
				return progress.result(Problem.AI_NOT_SET_UP);
			}
			Mailbox mailbox = mailboxes.of(memberId).orElse(null);
			if (mailbox == null) {
				return progress.result(Problem.EMAIL_NOT_CONNECTED);
			}
			for (List<Email> emails : inGroups(unread(memberId, mailbox, progress))) {
				read(memberId, emails, progress);
			}
			return progress.result(null);
		}
		catch (AiUnavailableException ex) {
			return progress.result(switch (ex.reason()) {
				case NOT_SET_UP -> Problem.AI_NOT_SET_UP;
				case KEY_REJECTED -> Problem.AI_KEY_REJECTED;
				case LIMIT_REACHED -> Problem.AI_LIMIT_REACHED;
				case UNREACHABLE -> Problem.AI_UNREACHABLE;
			});
		}
		catch (MailboxException ex) {
			return progress.result(ex.mustReconnect() ? Problem.EMAIL_MUST_RECONNECT : Problem.EMAIL_UNREACHABLE);
		}
		catch (RuntimeException ex) {
			// Caught so that this person's scan does not stay marked as running.
			log.error("An email scan failed", ex);
			return progress.result(Problem.UNEXPECTED);
		}
	}

	private List<Email> unread(UUID memberId, Mailbox mailbox, Progress progress) {
		Set<String> alreadyRead = new HashSet<>(jdbc.sql("SELECT email_id FROM scanned_email WHERE member_id = ?")
				.param(memberId)
				.query(String.class)
				.list());
		List<String> ids;
		try (Stream<String> matches = mailbox.search(PHRASES, Instant.now().minus(LOOK_BACK))) {
			ids = matches.filter(id -> !alreadyRead.contains(id)).limit(maxEmails + 1L).toList();
		}
		progress.moreWaiting = ids.size() > maxEmails;
		List<Email> emails = new ArrayList<>();
		for (String id : ids.subList(0, Math.min(ids.size(), maxEmails))) {
			try {
				emails.add(mailbox.open(id));
			}
			catch (MailboxException ex) {
				throw ex;
			}
			catch (RuntimeException ex) {
				// Counts as read. Otherwise, one badly formed email would stop every scan.
				log.warn("An email could not be opened", ex);
				subscriptions.markRead(memberId, id);
				progress.skipped++;
			}
		}
		return emails;
	}

	/**
	 * Emails from one sender are read together, oldest first, so that a receipt and a later
	 * cancellation make sense. Different senders are kept apart, so that nobody's email can
	 * change what is read from someone else's.
	 */
	private static List<List<Email>> inGroups(List<Email> emails) {
		List<List<Email>> groups = new ArrayList<>();
		emails.stream()
				.sorted(Comparator.comparing(Email::receivedAt))
				.collect(Collectors.groupingBy(Email::sender, TreeMap::new, Collectors.toList()))
				.values()
				.forEach(sameSender -> {
					for (int from = 0; from < sameSender.size(); from += EMAILS_PER_QUESTION) {
						groups.add(sameSender.subList(from, Math.min(from + EMAILS_PER_QUESTION, sameSender.size())));
					}
				});
		return groups;
	}

	private void read(UUID memberId, List<Email> emails, Progress progress) {
		List<Finding> findings = List.of();
		try {
			findings = reader.read(emails, subscriptions.names(memberId));
			progress.read += emails.size();
		}
		catch (AiAnswerException ex) {
			// These still count as read. Otherwise, they would fail and be paid for each time.
			log.warn("{} emails were skipped: {}", emails.size(), ex.getMessage());
			progress.skipped += emails.size();
		}
		progress.found += subscriptions.save(memberId, emails, findings);
	}

}
