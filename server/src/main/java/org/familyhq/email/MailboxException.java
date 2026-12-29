package org.familyhq.email;

/** The person's email cannot be read. */
public class MailboxException extends RuntimeException {

	private final boolean mustReconnect;

	MailboxException(boolean mustReconnect, Throwable cause) {
		super(mustReconnect ? "Permission has ended" : "Email could not be reached", cause);
		this.mustReconnect = mustReconnect;
	}

	/** Whether the person has to give permission again, rather than wait. */
	public boolean mustReconnect() {
		return mustReconnect;
	}

}
