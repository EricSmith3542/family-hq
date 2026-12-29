package org.familyhq.ai;

/** The model cannot be used at the moment, whatever the text. */
public class AiUnavailableException extends RuntimeException {

	public enum Reason {
		NOT_SET_UP, KEY_REJECTED, LIMIT_REACHED, UNREACHABLE
	}

	private final Reason reason;

	public AiUnavailableException(Reason reason, Throwable cause) {
		super(reason.name(), cause);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}

}
