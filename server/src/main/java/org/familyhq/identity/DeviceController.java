package org.familyhq.identity;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Everyone's signed-in devices. Anyone who is signed in can sign out any of them, so
 * that a stolen phone can be dealt with even if it was its owner's only device.
 */
@RestController
@RequestMapping("/api/devices")
class DeviceController {

	private final Devices devices;

	DeviceController(Devices devices) {
		this.devices = devices;
	}

	@GetMapping
	List<Devices.Device> all() {
		return devices.all();
	}

	@PostMapping("/{id}/sign-out")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void signOut(@PathVariable UUID id) {
		devices.signOut(id);
	}

}
