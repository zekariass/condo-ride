package com.condoride.api.driver.application;

import java.util.List;
import java.util.UUID;

import com.condoride.api.driver.application.Checklists.Checklist;
import com.condoride.api.driver.application.Checklists.VehicleDocuments;
import com.condoride.api.driver.application.DriverViews.DriverChecklistItem;
import com.condoride.api.driver.application.DriverViews.DriverProfileView;
import com.condoride.api.driver.application.DriverViews.OperatorTypeView;
import com.condoride.api.driver.domain.DriverProfile;
import com.condoride.api.driver.domain.DriverStatus;
import com.condoride.api.driver.infrastructure.DriverProfileStore;
import com.condoride.api.fleet.application.VehicleDetails.Vehicle;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.identity.application.AccountDirectory.Contact;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** The driver's own application (API specification §2.5). Every method works on the caller's profile only. */
@Service
public class DriverOnboarding {

	private final DriverProfileStore profiles;

	private final OperatorTypes operatorTypes;

	private final Checklists checklists;

	private final DriverStatusChanges statusChanges;

	private final DriverCapabilities capabilities;

	private final AccountDirectory accounts;

	private final DriverPhotos photos;

	private final TransactionTemplate tx;

	DriverOnboarding(DriverProfileStore profiles, OperatorTypes operatorTypes, Checklists checklists,
			DriverStatusChanges statusChanges, DriverCapabilities capabilities, AccountDirectory accounts,
			DriverPhotos photos, TransactionTemplate tx) {
		this.profiles = profiles;
		this.operatorTypes = operatorTypes;
		this.checklists = checklists;
		this.statusChanges = statusChanges;
		this.capabilities = capabilities;
		this.accounts = accounts;
		this.photos = photos;
		this.tx = tx;
	}

	public List<OperatorTypeView> operatorTypes() {
		return operatorTypes.enabled();
	}

	public DriverProfileView apply(UUID userId, String operatorType) {
		if (!operatorTypes.isEnabled(operatorType)) {
			throw FieldErrors.of("operatorType", "unknown operator type");
		}
		return tx.execute(status -> {
			Contact account = accounts.contacts(List.of(userId)).get(userId);
			if (account == null) {
				throw new ApiException(ErrorCode.UNAUTHENTICATED);
			}
			if (!profiles.insert(userId, operatorType, account.firstName(), account.lastName())) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.driver.applicationExists");
			}
			statusChanges.applied(userId);
			return view(profiles.find(userId).orElseThrow());
		});
	}

	public DriverProfileView profile(UUID userId) {
		return view(profiles.find(userId).orElseThrow(DriverOnboarding::notApplied));
	}

	/** Null fields keep their value. */
	public DriverProfileView update(UUID userId, String firstName, String lastName, String licenceGrade) {
		return tx.execute(status -> {
			DriverProfile current = profiles.lock(userId).orElseThrow(DriverOnboarding::notApplied);
			if (!current.status().profileEditable()) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.driver.notEditable");
			}
			profiles.updateDetails(userId, firstName == null ? current.firstName() : firstName,
					lastName == null ? current.lastName() : lastName,
					licenceGrade == null ? current.licenceGrade() : licenceGrade);
			return view(profiles.find(userId).orElseThrow());
		});
	}

	public DriverProfileView submit(UUID userId) {
		return tx.execute(status -> {
			DriverProfile current = profiles.lock(userId).orElseThrow(DriverOnboarding::notApplied);
			if (!current.status().canMoveTo(DriverStatus.SUBMITTED)) {
				throw DriverStatusChanges.notAllowed(current, DriverStatus.SUBMITTED);
			}
			if (!operatorTypes.isEnabled(current.operatorType())) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.driver.operatorTypeDisabled");
			}
			if (!checklists.of(current).missing().isEmpty()) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.driver.incomplete");
			}
			return view(statusChanges.move(current, DriverStatus.SUBMITTED, null, Actor.driver(userId)));
		});
	}

	static ApiException notApplied() {
		return new ApiException(ErrorCode.NOT_FOUND, "problem.driver.notApplied");
	}

	private DriverProfileView view(DriverProfile profile) {
		Checklist checklist = checklists.of(profile);
		List<String> missing = checklist.missing();
		boolean canSubmit = profile.status().canMoveTo(DriverStatus.SUBMITTED) && missing.isEmpty()
				&& operatorTypes.isEnabled(profile.operatorType());
		return new DriverProfileView(profile.status(), profile.operatorType(),
				photos.shown(List.of(profile.userId())).get(profile.userId()), profile.firstName(), profile.lastName(),
				profile.licenceGrade(), profile.reviewNote(), profile.suspensionReason(), profile.submittedAt(),
				profile.approvedAt(), canSubmit, missing,
				checklist.ownSlots()
					.stream()
					.map(slot -> new DriverChecklistItem(slot.type(), slot.type().ownerType(), slot.vehicleId(),
							slot.required(),
							slot.current() == null ? null : DriverDocuments.view(slot.current(), checklist.today())))
					.toList(),
				checklist.vehicles().stream().map(VehicleDocuments::vehicle).map(vehicle -> Vehicle.of(vehicle, profile.userId())).toList(),
				List.copyOf(capabilities.capabilitiesOf(profile.userId())));
	}

}
