package com.condoride.api.driver.application;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.condoride.api.driver.application.DriverProperties.OperatorTypeSettings;
import com.condoride.api.driver.application.DriverViews.OperatorTypeView;
import com.condoride.api.driver.application.DriverViews.RequiredDocument;
import com.condoride.api.driver.domain.DocumentType;

import org.springframework.stereotype.Component;

/** The configured operator types. */
@Component
class OperatorTypes {

	private final DriverProperties properties;

	OperatorTypes(DriverProperties properties) {
		this.properties = properties;
	}

	List<OperatorTypeView> enabled() {
		List<OperatorTypeView> types = new ArrayList<>();
		properties.operatorTypes().forEach((code, type) -> {
			if (type.enabled()) {
				types.add(new OperatorTypeView(code, type.nameEn(), type.nameAm(), type.vehicleCategories(),
						type.requiredDocuments().stream().map(RequiredDocument::of).toList()));
			}
		});
		return types;
	}

	boolean isEnabled(String code) {
		return get(code).enabled();
	}

	/** A type that was removed from the configuration asks for everything and allows no vehicle: nobody can drive as it. */
	OperatorTypeSettings get(String code) {
		OperatorTypeSettings type = properties.operatorTypes().get(code);
		return type != null ? type
				: new OperatorTypeSettings(false, code, code, List.of(), Arrays.asList(DocumentType.values()));
	}

}
