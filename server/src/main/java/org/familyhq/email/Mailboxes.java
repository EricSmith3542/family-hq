package org.familyhq.email;

import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Finds the email a person has connected. */
@Service
public class Mailboxes {

	private final GoogleConnections google;

	private final boolean madeUpPeople;

	Mailboxes(GoogleConnections google, @Value("${family-hq.made-up-people}") boolean madeUpPeople) {
		this.google = google;
		this.madeUpPeople = madeUpPeople;
	}

	/**
	 * Empty if this person has not connected any email.
	 *
	 * @throws MailboxException if they have, but it cannot be opened
	 */
	public Optional<Mailbox> of(UUID memberId) {
		Optional<Mailbox> gmail = google.mailbox(memberId);
		// Made-up people have made-up email until a real mailbox is connected.
		return gmail.isEmpty() && madeUpPeople ? Optional.of(new MadeUpMailbox()) : gmail;
	}

	enum Kind {
		GMAIL, MADE_UP, NONE
	}

	Kind kindFor(UUID memberId) {
		if (google.address(memberId).isPresent()) {
			return Kind.GMAIL;
		}
		return madeUpPeople ? Kind.MADE_UP : Kind.NONE;
	}

}
