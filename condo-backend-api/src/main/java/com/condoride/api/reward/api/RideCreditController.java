package com.condoride.api.reward.api;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.reward.application.PassengerWallets;
import com.condoride.api.reward.application.Referrals;
import com.condoride.api.reward.application.RewardViews.RideCredit;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A passenger's ride credit and invitations (API specification §2.4). */
@Tag(name = "Ride credit")
@RestController
@RequestMapping("/v1")
class RideCreditController {

	private final PassengerWallets wallets;

	private final Referrals referrals;

	RideCreditController(PassengerWallets wallets, Referrals referrals) {
		this.wallets = wallets;
		this.referrals = referrals;
	}

	@Operation(operationId = "getRideCredit", summary = "My ride credit, how to get more, and my invitation code")
	@GetMapping("/wallet")
	RideCredit wallet() {
		return wallets.wallet(CurrentUser.id());
	}

	@Operation(operationId = "enterInvitationCode",
			summary = "Says who invited me; once, before the first ride. Returns my ride credit as it is then")
	@PostMapping("/referrals")
	RideCredit claim(@Valid @RequestBody InvitationCode request) {
		referrals.claim(CurrentUser.id(), request.code());
		return wallets.wallet(CurrentUser.id());
	}

	@Schema(name = "InvitationCode")
	record InvitationCode(@NotBlank @Size(max = 40) String code) {
	}

}
