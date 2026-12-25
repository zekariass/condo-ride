package com.condoride.api.identity.api;

import java.util.List;
import java.util.UUID;

import com.condoride.api.identity.application.StaffManagement;
import com.condoride.api.identity.application.StaffManagement.CreatedStaff;
import com.condoride.api.identity.application.StaffManagement.RoleInput;
import com.condoride.api.identity.application.StaffManagement.StaffMember;
import com.condoride.api.identity.application.StaffRole;
import com.condoride.api.identity.application.StaffRole.ScopeType;
import com.condoride.api.platform.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Staff accounts and roles, for platform administrators (API specification §2.9.3). */
@Tag(name = "Admin: staff")
@RestController
@RequestMapping("/admin/v1/staff")
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
class StaffManagementController {

	private final StaffManagement management;

	StaffManagementController(StaffManagement management) {
		this.management = management;
	}

	@Operation(operationId = "adminListStaff", summary = "All staff accounts, by name")
	@GetMapping
	List<StaffMember> list() {
		return management.list(CurrentUser.id());
	}

	@Operation(operationId = "adminGetStaff", summary = "One staff account")
	@GetMapping("/{id}")
	StaffMember get(@PathVariable UUID id) {
		return management.get(CurrentUser.id(), id);
	}

	@Operation(operationId = "adminCreateStaff",
			summary = "Create an account; the temporary password is returned once and must be changed at first sign-in")
	@PostMapping
	ResponseEntity<CreatedStaff> create(@Valid @RequestBody NewStaff request) {
		CreatedStaff created = management.create(CurrentUser.id(), request.email(), request.fullName(),
				request.roles().stream().map(StaffRoleInput::toInput).toList());
		return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(created);
	}

	@Operation(operationId = "adminReplaceStaffRoles",
			summary = "Replace all roles; ends the person's sessions. Not for the caller's own account")
	@PutMapping("/{id}/roles")
	StaffMember replaceRoles(@PathVariable UUID id,
			@RequestBody @NotNull @Size(max = 50) List<@NotNull @Valid StaffRoleInput> roles) {
		return management.replaceRoles(CurrentUser.id(), id, roles.stream().map(StaffRoleInput::toInput).toList());
	}

	@Operation(operationId = "adminDisableStaff", summary = "Disable the account and end its sessions")
	@PostMapping("/{id}/disable")
	StaffMember disable(@PathVariable UUID id) {
		return management.disable(CurrentUser.id(), id);
	}

	@Operation(operationId = "adminEnableStaff", summary = "Enable a disabled account")
	@PostMapping("/{id}/enable")
	StaffMember enable(@PathVariable UUID id) {
		return management.enable(CurrentUser.id(), id);
	}

	@Operation(operationId = "adminRevokeStaffSessions", summary = "Sign the person out everywhere")
	@PostMapping("/{id}/revoke-sessions")
	StaffMember revokeSessions(@PathVariable UUID id) {
		return management.revokeSessions(CurrentUser.id(), id);
	}

	@Operation(operationId = "adminResetStaffMfa", summary = "Forget the authenticator app; the next sign-in enrols again")
	@PostMapping("/{id}/reset-mfa")
	StaffMember resetMfa(@PathVariable UUID id) {
		return management.resetMfa(CurrentUser.id(), id);
	}

	@Operation(operationId = "adminResetStaffPassword", summary = "Set a new temporary password, returned once")
	@PostMapping("/{id}/reset-password")
	ResponseEntity<TemporaryPassword> resetPassword(@PathVariable UUID id) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(new TemporaryPassword(management.resetPassword(CurrentUser.id(), id)));
	}

	@Schema(name = "NewStaff")
	record NewStaff(@NotBlank @Email @Size(max = 254) String email,
			@NotBlank @Pattern(regexp = "^(?=.*\\S)[^\\p{Cntrl}<>]{1,120}$") String fullName,
			@NotNull @Size(max = 50) List<@NotNull @Valid StaffRoleInput> roles) {
	}

	@Schema(name = "StaffRoleInput")
	record StaffRoleInput(@NotNull StaffRole role, @NotNull ScopeType scopeType,
			@Schema(types = { "string", "null" }, format = "uuid",
					description = "The community, for COMMUNITY scope only") UUID scopeId) {

		RoleInput toInput() {
			return new RoleInput(role, scopeType, scopeId);
		}

	}

	@Schema(name = "StaffTemporaryPassword")
	record TemporaryPassword(String temporaryPassword) {

		@Override
		public String toString() {
			return "TemporaryPassword[REDACTED]";
		}

	}

}
