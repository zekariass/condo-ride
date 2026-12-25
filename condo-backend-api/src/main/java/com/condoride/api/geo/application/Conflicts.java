package com.condoride.api.geo.application;

import java.util.List;
import java.util.Map;

import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;

/** 409 answers for unique natural keys (route code, community slug): {@code INVALID_STATE} naming the field. */
final class Conflicts {

	private Conflicts() {
	}

	static ApiException taken(String field, String detailKey) {
		return new ApiException(ErrorCode.INVALID_STATE, detailKey, new Object[0],
				Map.of("errors", List.of(Map.of("field", field, "message", "already in use"))));
	}

}
