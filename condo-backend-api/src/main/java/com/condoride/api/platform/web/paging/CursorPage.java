package com.condoride.api.platform.web.paging;

import java.util.List;

/** A page of results: {@code {"items": [...], "nextCursor": "…"}} (API specification §1.2). */
public record CursorPage<T>(List<T> items, String nextCursor) {

	public CursorPage {
		items = List.copyOf(items);
	}

	public static <T> CursorPage<T> last(List<T> items) {
		return new CursorPage<>(items, null);
	}

}
