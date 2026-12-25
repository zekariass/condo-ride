package com.condoride.api.geo.domain;

/** Value lists of the geo schema (database design §6). The {@code CHECK} constraints hold the same lists. */
public final class GeoTypes {

	private GeoTypes() {
	}

	public enum CommunityStatus {

		PLANNED, PILOT, ACTIVE, PAUSED;

		/** Communities passengers can see and pick. */
		public boolean isPublic() {
			return this == PILOT || this == ACTIVE;
		}

	}

	public enum MembershipMode {

		OPEN, INVITE_CODE, ADMIN_APPROVAL, RESIDENCY_EVIDENCE

	}

	public enum PlaceType {

		HUB, LANDMARK, DESTINATION, STOP

	}

	/** Status of places and pickup zones. */
	public enum PlaceStatus {

		DRAFT, ACTIVE, SUSPENDED, RETIRED

	}

	public enum DirectionType {

		OUTBOUND, RETURN, OTHER

	}

	/** Alias languages: {@code am-Latn} is Amharic written in Latin letters ("Megenagna"). */
	public static final String ALIAS_LANGS = "^(en|am|am-Latn)$";

}
