package com.condoride.api.admin.api;

import java.util.List;
import java.util.Map;

import com.condoride.api.admin.application.RuleBook;
import com.condoride.api.admin.application.RuleBook.RuleVersion;
import com.condoride.api.admin.application.RuleBook.RuleView;
import com.condoride.api.platform.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Rules that staff change without a release (API specification §2.9.14). */
@Tag(name = "Admin: settings")
@RestController
@RequestMapping("/admin/v1/rules")
@PreAuthorize("hasAnyRole('PLATFORM_ADMIN','OPERATIONS_MANAGER')")
class AdminRuleController {

	private final RuleBook rules;

	AdminRuleController(RuleBook rules) {
		this.rules = rules;
	}

	@Operation(operationId = "adminListRules", summary = "All rules with what counts now, the usual values and the limits")
	@GetMapping
	List<RuleView> list() {
		return rules.list();
	}

	@Operation(operationId = "adminListRuleVersions", summary = "Changes of one rule, newest first, at most 50")
	@GetMapping("/{key}/versions")
	List<RuleVersion> versions(@PathVariable String key) {
		return rules.versions(key);
	}

	@Operation(operationId = "adminChangeRule", summary = "Counts at once. Bookings already made keep their cancellation "
			+ "policy. INVALID_STATE when somebody else changed the rule since version")
	@PutMapping("/{key}")
	@PreAuthorize("hasRole('PLATFORM_ADMIN')")
	RuleView change(@PathVariable String key, @Valid @RequestBody RuleChange request) {
		return rules.change(CurrentUser.id(), key, request.version(), request.values(), request.reason());
	}

	/** @param values every field of the rule */
	@Schema(name = "RuleChange")
	record RuleChange(@NotNull Integer version, @NotNull @Size(max = 50) Map<String, @NotNull Integer> values,
			@NotBlank @Size(min = 5, max = 500) String reason) {

		/** Before the length is checked, so that spaces do not count. */
		RuleChange {
			reason = reason == null ? null : reason.strip();
		}

	}

}
