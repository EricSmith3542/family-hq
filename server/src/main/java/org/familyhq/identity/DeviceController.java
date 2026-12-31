package org.familyhq.identity;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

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

/**
 * Everyone's signed-in devices. Anyone who is signed in can sign out any of them, so
 * that a stolen phone can be dealt with even if it was its owner's only device. They must
 * enter their own password, so that whoever has the stolen phone cannot do the same.
 */
@RestController
@RequestMapping("/api/devices")
class DeviceController {

	private final Accounts accounts;

	private final Devices devices;

	DeviceController(Accounts accounts, Devices devices) {
		this.accounts = accounts;
		this.devices = devices;
	}

	record Confirmation(@NotNull @Size(max = 200) String password) {

		/** Leaves out the password, in case this is ever logged. */
		@Override
		public String toString() {
			return "Confirmation";
		}

	}

	@GetMapping
	List<Devices.Device> all() {
		return devices.all();
	}

	@PostMapping("/{id}/sign-out")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void signOut(@PathVariable UUID id, @Valid @RequestBody Confirmation request, @AuthenticationPrincipal Jwt token) {
		if (!accounts.checkPassword(SignedIn.from(token).memberId(), request.password())) {
			// Not 401, which would tell the app that this device is no longer signed in.
			throw new ResponseStatusException(HttpStatus.FORBIDDEN);
		}
		devices.signOut(id);
	}

}
