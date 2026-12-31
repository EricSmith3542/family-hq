package org.familyhq.email;

import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Finds the email a person has connected. */
@Service
public class Mailboxes {

	private final GoogleConnections google;

	/** Never in the real app, where people would mistake it for their own email. */
	private final boolean madeUpEmail;

	Mailboxes(GoogleConnections google, @Value("${family-hq.email.made-up}") boolean madeUpEmail) {
		this.google = google;
		this.madeUpEmail = madeUpEmail;
	}

	/**
	 * Empty if this person has not connected any email.
	 *
	 * @throws MailboxException if they have, but it cannot be opened
	 */
	public Optional<Mailbox> of(UUID memberId) {
		Optional<Mailbox> gmail = google.mailbox(memberId);
		return gmail.isEmpty() && madeUpEmail ? Optional.of(new MadeUpMailbox()) : gmail;
	}

	enum Kind {
		GMAIL, MADE_UP, NONE
	}

	Kind kindFor(UUID memberId) {
		if (google.address(memberId).isPresent()) {
			return Kind.GMAIL;
		}
		return madeUpEmail ? Kind.MADE_UP : Kind.NONE;
	}

}
