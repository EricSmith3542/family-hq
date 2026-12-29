package org.familyhq.ai;

/** The model works, but gave no usable answer to this text. Other text may be fine. */
public class AiAnswerException extends RuntimeException {

	public AiAnswerException(String message) {
		super(message);
	}

}
