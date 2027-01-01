package org.familyhq.ai;

/**
 * No usable answer came back. The message never holds anything that was sent or
 * received, so that it is safe to log.
 */
public class AiFailed extends Exception {

	public AiFailed(String message) {
		super(message);
	}

}
