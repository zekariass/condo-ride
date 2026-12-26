package com.condoride.api.reward.api;

import java.util.List;
import java.util.UUID;

import com.condoride.api.admin.application.ApprovalViews.Approval;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.idempotency.Idempotent;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.reward.application.GivenRewards;
import com.condoride.api.reward.application.ProgrammeInput;
import com.condoride.api.reward.application.Programmes;
import com.condoride.api.reward.application.RewardRequests;
import com.condoride.api.reward.application.RewardTypes.Audience;
import com.condoride.api.reward.application.RewardViews.Given;
import com.condoride.api.reward.application.RewardViews.Programme;
import com.condoride.api.reward.application.RewardViews.ProgrammeDetail;
import com.condoride.api.reward.application.RewardViews.Summary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Programmes for drivers, campaigns for passengers, and what they cost (API specification §2.9.12). */
@Tag(name = "Admin: rewards")
@RestController
@RequestMapping("/admin/v1/rewards")
@PreAuthorize("hasAnyRole('FINANCE_OFFICER','FINANCE_APPROVER','OPERATIONS_MANAGER')")
class AdminRewardController {

	private static final String MANAGE = "hasAnyRole('FINANCE_OFFICER','OPERATIONS_MANAGER')";

	/** The request is decided by a FINANCE_APPROVER, who must be somebody else. */
	private static final String REQUEST = "hasRole('FINANCE_OFFICER')";

	private final Programmes programmes;

	private final RewardRequests requests;

	private final GivenRewards given;

	AdminRewardController(Programmes programmes, RewardRequests requests, GivenRewards given) {
		this.programmes = programmes;
		this.requests = requests;
		this.given = given;
	}

	@Operation(operationId = "adminRewardSummary", summary = "What rewards cost in a month, against the commission")
	@GetMapping("/summary")
	Summary summary(@Parameter(description = "2026-12; default the current month in Addis Ababa") @RequestParam(
			required = false) String month) {
		return given.summary(month);
	}

	@Operation(operationId = "adminListRewardProgrammes", summary = "Newest first; discarded drafts are left out")
	@GetMapping("/programmes")
	List<Programme> list(@RequestParam Audience audience) {
		return programmes.list(CurrentUser.id(), audience);
	}

	@Operation(operationId = "adminGetRewardProgramme", summary = "One programme with its state and open requests")
	@GetMapping("/programmes/{id}")
	ProgrammeDetail get(@PathVariable UUID id) {
		return programmes.get(CurrentUser.id(), id);
	}

	@Operation(operationId = "adminListGivenRewards", summary = "Who received something from a programme, newest first")
	@GetMapping("/programmes/{id}/given")
	CursorPage<Given> given(@PathVariable UUID id, @RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit) {
		return given.list(CurrentUser.id(), id, cursor, limit);
	}

	@Operation(operationId = "adminCreateRewardProgramme", summary = "Writes a draft; nothing is given yet")
	@PostMapping("/programmes")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize(MANAGE)
	@Idempotent
	ProgrammeDetail create(@Valid @RequestBody ProgrammeInput request) {
		return programmes.create(CurrentUser.id(), request);
	}

	@Operation(operationId = "adminUpdateRewardProgramme", summary = "Replaces a draft that nobody was asked to approve")
	@PutMapping("/programmes/{id}")
	@PreAuthorize(MANAGE)
	ProgrammeDetail update(@PathVariable UUID id,
			@Parameter(description = "The version that was read") @RequestParam int version,
			@Valid @RequestBody ProgrammeInput request) {
		return programmes.update(CurrentUser.id(), id, version, request);
	}

	@Operation(operationId = "adminDiscardRewardProgramme", summary = "Throws a draft away")
	@DeleteMapping("/programmes/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize(MANAGE)
	void discard(@PathVariable UUID id) {
		programmes.discard(CurrentUser.id(), id);
	}

	@Operation(operationId = "adminRequestRewardStart", summary = "Asks a finance approver to start a draft")
	@PostMapping("/programmes/{id}/start-requests")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@PreAuthorize(REQUEST)
	@Idempotent
	Approval requestStart(@PathVariable UUID id, @Valid @RequestBody StartRequest request) {
		return requests.start(CurrentUser.id(), id, request.version(), request.reason());
	}

	@Operation(operationId = "adminRequestRewardBudget",
			summary = "Asks for a higher budget; a programme that had used up its budget then goes on")
	@PostMapping("/programmes/{id}/budget-requests")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@PreAuthorize(REQUEST)
	@Idempotent
	Approval requestBudget(@PathVariable UUID id, @Valid @RequestBody BudgetRequest request) {
		return requests.raiseBudget(CurrentUser.id(), id, request.budget(), request.reason());
	}

	@Operation(operationId = "adminPauseRewardProgramme", summary = "Rides in the meantime do not count")
	@PostMapping("/programmes/{id}/pause")
	@PreAuthorize(MANAGE)
	ProgrammeDetail pause(@PathVariable UUID id, @Valid @RequestBody Reason request) {
		return programmes.pause(CurrentUser.id(), id, request.reason());
	}

	@Operation(operationId = "adminResumeRewardProgramme", summary = "Goes on with a paused programme")
	@PostMapping("/programmes/{id}/resume")
	@PreAuthorize(MANAGE)
	ProgrammeDetail resume(@PathVariable UUID id, @Valid @RequestBody Reason request) {
		return programmes.resume(CurrentUser.id(), id, request.reason());
	}

	@Operation(operationId = "adminEndRewardProgramme", summary = "Ends a programme for good; what was given stays")
	@PostMapping("/programmes/{id}/end")
	@PreAuthorize(MANAGE)
	ProgrammeDetail end(@PathVariable UUID id, @Valid @RequestBody Reason request) {
		return programmes.end(CurrentUser.id(), id, request.reason());
	}

	@Operation(operationId = "adminRequestRewardTakeBack",
			summary = "Asks to take back what somebody received and has not used")
	@PostMapping("/given/{id}/take-back-requests")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@PreAuthorize(REQUEST)
	@Idempotent
	Approval requestTakeBack(@PathVariable UUID id, @Valid @RequestBody Reason request) {
		return requests.takeBack(CurrentUser.id(), id, request.reason());
	}

	@Schema(name = "RewardStartRequest")
	record StartRequest(@NotNull Integer version, @NotBlank @Size(max = 500) String reason) {
	}

	@Schema(name = "RewardBudgetRequest")
	record BudgetRequest(@Schema(description = "The whole new budget") @NotNull Money budget,
			@NotBlank @Size(max = 500) String reason) {
	}

	@Schema(name = "RewardReason")
	record Reason(@NotBlank @Size(max = 500) String reason) {
	}

}
