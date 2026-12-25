package com.condoride.api.geo.application;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.geo.application.GeoCommands.CommunityChanges;
import com.condoride.api.geo.application.GeoCommands.NewCommunity;
import com.condoride.api.geo.domain.GeoTypes.CommunityStatus;
import com.condoride.api.geo.domain.GeoTypes.MembershipMode;
import com.condoride.api.geo.infrastructure.CommunityStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Condominium communities (database design §6). Every admin change is audited in the same transaction. */
@Service
public class CommunityService {

	private static final List<CommunityStatus> PUBLIC = Arrays.stream(CommunityStatus.values())
		.filter(CommunityStatus::isPublic)
		.toList();

	private final CommunityStore communities;

	private final AuditTrail audit;

	private final TransactionTemplate tx;

	CommunityService(CommunityStore communities, AuditTrail audit, TransactionTemplate tx) {
		this.communities = communities;
		this.audit = audit;
		this.tx = tx;
	}

	/** Communities riders can pick: PILOT and ACTIVE. */
	public List<CommunityView> listPublic() {
		return communities.findAll(PUBLIC);
	}

	public List<CommunityView> listAll() {
		return communities.findAll(null);
	}

	public CommunityView get(UUID id) {
		return communities.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	public CommunityView create(Actor actor, NewCommunity request) {
		CommunityView community = new CommunityView(Ids.newId(), request.slug(), request.nameEn().strip(),
				request.nameAm().strip(), Strings.trimToNull(request.subcity()), Strings.trimToNull(request.woreda()),
				request.centroid(), request.status() == null ? CommunityStatus.PLANNED : request.status(),
				request.membershipMode() == null ? MembershipMode.OPEN : request.membershipMode());
		return inTransaction(() -> {
			if (communities.findBySlug(community.slug()).isPresent()) {
				throw slugTaken();
			}
			communities.insert(community);
			audit.record(actor.entry("GEO_COMMUNITY_CREATED", "COMMUNITY", community.id()).after(community));
			return community;
		});
	}

	public CommunityView update(Actor actor, UUID id, CommunityChanges changes) {
		return inTransaction(() -> {
			CommunityView before = communities.lock(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			CommunityView after = new CommunityView(id, Strings.or(changes.slug(), before.slug()),
					Strings.orStripped(changes.nameEn(), before.nameEn()),
					Strings.orStripped(changes.nameAm(), before.nameAm()),
					Strings.orStripped(changes.subcity(), before.subcity()),
					Strings.orStripped(changes.woreda(), before.woreda()),
					changes.centroid() == null ? before.centroid() : changes.centroid(),
					changes.status() == null ? before.status() : changes.status(),
					changes.membershipMode() == null ? before.membershipMode() : changes.membershipMode());
			if (!after.slug().equals(before.slug()) && communities.findBySlug(after.slug()).isPresent()) {
				throw slugTaken();
			}
			communities.update(after);
			audit.record(actor.entry("GEO_COMMUNITY_UPDATED", "COMMUNITY", id).before(before).after(after));
			return after;
		});
	}

	private <T> T inTransaction(java.util.function.Supplier<T> work) {
		try {
			return tx.execute(status -> work.get());
		}
		catch (DuplicateKeyException ex) {
			throw slugTaken();
		}
	}

	private static ApiException slugTaken() {
		return Conflicts.taken("slug", "problem.community.slugTaken");
	}

}
