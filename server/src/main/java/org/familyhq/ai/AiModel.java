package org.familyhq.ai;

/**
 * Reads text and answers in a fixed shape. The model gets no tools, so text that tries
 * to give it orders can cause nothing worse than a wrong answer.
 */
public interface AiModel {

	/** Whether someone has set it up. The app works without it. */
	boolean isSetUp();

	/**
	 * Answers a question about some text.
	 *
	 * @param instructions what to do. Never put text from outside the app here
	 * @param text what to read, which is not trusted
	 * @param shape a record describing the answer. Its contents still need checking
	 * @throws AiUnavailableException if the model cannot be used now. Try again later
	 * @throws AiAnswerException if it gave no usable answer to this text
	 */
	<T> T read(String instructions, String text, Class<T> shape);

}
