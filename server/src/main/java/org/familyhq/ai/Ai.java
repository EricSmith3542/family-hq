package org.familyhq.ai;

import java.util.List;

/**
 * Asks a model about food. Only the server calls it, and other features use nothing but
 * this interface, so that the model behind it can be replaced. See decision 0001.
 */
public interface Ai {

	/** Whether it is set up. Without that, the other methods fail. */
	boolean ready();

	/** The food on a photo of a receipt, which is a JPEG. */
	List<Food> readReceipt(byte[] image) throws AiFailed;

	/** A few recipes that make good use of what is in stock. */
	List<RecipeIdea> suggestRecipes(List<String> stock) throws AiFailed;

	/** @param quantity such as "2 tins", or null */
	record Food(String name, String quantity) {
	}

	record RecipeIdea(String title, List<Food> ingredients, String steps) {
	}

}
