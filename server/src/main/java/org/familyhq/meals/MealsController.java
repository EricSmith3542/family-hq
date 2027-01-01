package org.familyhq.meals;

import java.util.Base64;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.familyhq.ai.Ai.Food;
import org.familyhq.ai.Ai.RecipeIdea;
import org.familyhq.identity.SignedIn;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/meals")
class MealsController {

	/** Refuses the one character that the database cannot store. */
	private static final String STORABLE = "[^\\x00]*";

	private static final int MAX_IMAGE_BYTES = 5_000_000;

	/** Base64 takes 4 characters for every 3 bytes. */
	private static final int MAX_IMAGE_TEXT = (MAX_IMAGE_BYTES + 2) / 3 * 4;

	private final Meals meals;

	private final AiRequests ai;

	MealsController(Meals meals, AiRequests ai) {
		this.meals = meals;
		this.ai = ai;
	}

	/** @param isAiSetUp whether receipts can be read and recipes suggested */
	record Overview(boolean isAiSetUp, List<ListedStock> stock, List<ListedRecipe> recipes) {
	}

	record ListedStock(UUID id, String name, String quantity, boolean isPrivate, String addedBy, int version) {
	}

	record ListedRecipe(UUID id, String title, List<Food> ingredients, String steps, boolean isPrivate, String addedBy,
			int version) {
	}

	record NewStock(@NotNull UUID id, @NotBlank @Size(max = 100) @Pattern(regexp = STORABLE) String name,
			@Size(max = 50) @Pattern(regexp = STORABLE) String quantity) {
	}

	/** @param isPrivate for all of them. Never assumed when missing */
	record Batch(@NotEmpty @Size(max = 100) List<@NotNull @Valid NewStock> items, @NotNull Boolean isPrivate) {
	}

	record StockDetails(@NotBlank @Size(max = 100) @Pattern(regexp = STORABLE) String name,
			@Size(max = 50) @Pattern(regexp = STORABLE) String quantity, @NotNull Boolean isPrivate) {
	}

	/** @param version the one the person was looking at */
	record StockEdit(@NotNull Integer version, @NotNull @Valid StockDetails details) {
	}

	record Ingredient(@NotBlank @Size(max = 100) @Pattern(regexp = STORABLE) String name,
			@Size(max = 50) @Pattern(regexp = STORABLE) String quantity) {
	}

	record RecipeDetails(@NotBlank @Size(max = 100) @Pattern(regexp = STORABLE) String title,
			@NotNull @Size(max = 40) List<@NotNull @Valid Ingredient> ingredients,
			@NotNull @Size(max = 10_000) @Pattern(regexp = STORABLE) String steps, @NotNull Boolean isPrivate) {
	}

	record NewRecipe(@NotNull UUID id, @NotNull @Valid RecipeDetails details) {
	}

	record RecipeEdit(@NotNull Integer version, @NotNull @Valid RecipeDetails details) {
	}

	record Removal(@NotNull Integer version) {
	}

	/** @param image a JPEG as base64 */
	record Receipt(@NotNull @Size(max = MAX_IMAGE_TEXT) String image) {
	}

	record ReadReceipt(List<Food> items) {
	}

	record IdeasRequest(boolean fresh) {
	}

	record Ideas(List<RecipeIdea> recipes) {
	}

	@GetMapping
	Overview overview(@AuthenticationPrincipal Jwt token) {
		UUID memberId = memberId(token);
		return new Overview(ai.isSetUp(),
				meals.stock(memberId).stream()
						.map(one -> new ListedStock(one.id(), one.name(), one.quantity(), one.isPrivate(),
								one.addedByName(), one.version()))
						.toList(),
				meals.recipes(memberId).stream()
						.map(one -> new ListedRecipe(one.id(), one.title(), one.ingredients(), one.steps(),
								one.isPrivate(), one.addedBy(), one.version()))
						.toList());
	}

	@PostMapping("/stock")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void addStock(@Valid @RequestBody Batch request, @AuthenticationPrincipal Jwt token) {
		meals.addStock(memberId(token), request.items(), request.isPrivate());
	}

	@PostMapping("/stock/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void editStock(@PathVariable UUID id, @Valid @RequestBody StockEdit request,
			@AuthenticationPrincipal Jwt token) {
		meals.editStock(memberId(token), id, request.version(), request.details());
	}

	@PostMapping("/stock/{id}/remove")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void removeStock(@PathVariable UUID id, @Valid @RequestBody Removal request, @AuthenticationPrincipal Jwt token) {
		meals.removeStock(memberId(token), id, request.version());
	}

	@PostMapping("/recipes")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void addRecipe(@Valid @RequestBody NewRecipe request, @AuthenticationPrincipal Jwt token) {
		meals.addRecipe(memberId(token), request.id(), request.details());
	}

	@PostMapping("/recipes/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void editRecipe(@PathVariable UUID id, @Valid @RequestBody RecipeEdit request,
			@AuthenticationPrincipal Jwt token) {
		meals.editRecipe(memberId(token), id, request.version(), request.details());
	}

	@PostMapping("/recipes/{id}/delete")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void deleteRecipe(@PathVariable UUID id, @Valid @RequestBody Removal request,
			@AuthenticationPrincipal Jwt token) {
		meals.deleteRecipe(memberId(token), id, request.version());
	}

	/** Reads it and suggests what to add. Saves no food. */
	@PostMapping("/receipt")
	ReadReceipt receipt(@Valid @RequestBody Receipt request, @AuthenticationPrincipal Jwt token) {
		return new ReadReceipt(ai.readReceipt(memberId(token), jpeg(request.image())));
	}

	@PostMapping("/ideas")
	Ideas ideas(@RequestBody IdeasRequest request, @AuthenticationPrincipal Jwt token) {
		return new Ideas(ai.ideas(memberId(token), request.fresh()));
	}

	private static byte[] jpeg(String base64) {
		try {
			byte[] bytes = Base64.getDecoder().decode(base64);
			if (bytes.length >= 3 && bytes.length <= MAX_IMAGE_BYTES && bytes[0] == (byte) 0xFF
					&& bytes[1] == (byte) 0xD8 && bytes[2] == (byte) 0xFF) {
				return bytes;
			}
		}
		catch (IllegalArgumentException ex) {
			// Not base64.
		}
		throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
	}

	private static UUID memberId(Jwt token) {
		return SignedIn.from(token).memberId();
	}

}
