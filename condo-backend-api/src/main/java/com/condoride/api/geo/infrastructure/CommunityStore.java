package com.condoride.api.geo.infrastructure;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.geo.application.CommunityView;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.domain.GeoTypes.CommunityStatus;
import com.condoride.api.geo.domain.GeoTypes.MembershipMode;
import com.condoride.jooq.geo.tables.records.CommunitiesRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.geo.Tables.COMMUNITIES;

@Repository
public class CommunityStore {

	private final DSLContext db;

	CommunityStore(DSLContext db) {
		this.db = db;
	}

	/** @param statuses {@code null} for every status */
	public List<CommunityView> findAll(Collection<CommunityStatus> statuses) {
		Condition condition = statuses == null ? DSL.noCondition()
				: COMMUNITIES.STATUS.in(statuses.stream().map(Enum::name).toList());
		return db.selectFrom(COMMUNITIES)
			.where(condition)
			.orderBy(COMMUNITIES.NAME_EN, COMMUNITIES.ID)
			.fetch(CommunityStore::toView);
	}

	public Optional<CommunityView> find(UUID id) {
		return db.selectFrom(COMMUNITIES).where(COMMUNITIES.ID.eq(id)).fetchOptional().map(CommunityStore::toView);
	}

	public Optional<CommunityView> lock(UUID id) {
		return db.selectFrom(COMMUNITIES)
			.where(COMMUNITIES.ID.eq(id))
			.forUpdate()
			.fetchOptional()
			.map(CommunityStore::toView);
	}

	public Optional<CommunityView> findBySlug(String slug) {
		return db.selectFrom(COMMUNITIES)
			.where(COMMUNITIES.SLUG.eq(slug))
			.fetchOptional()
			.map(CommunityStore::toView);
	}

	public boolean exists(UUID id) {
		return db.fetchExists(COMMUNITIES, COMMUNITIES.ID.eq(id));
	}

	public void insert(CommunityView community) {
		db.insertInto(COMMUNITIES).set(record(community)).execute();
	}

	public void update(CommunityView community) {
		db.update(COMMUNITIES).set(record(community)).where(COMMUNITIES.ID.eq(community.id())).execute();
	}

	private CommunitiesRecord record(CommunityView community) {
		CommunitiesRecord record = db.newRecord(COMMUNITIES);
		record.setId(community.id())
			.setSlug(community.slug())
			.setNameEn(community.nameEn())
			.setNameAm(community.nameAm())
			.setSubcity(community.subcity())
			.setWoreda(community.woreda())
			.setCentroid(community.centroid().toPoint())
			.setStatus(community.status().name())
			.setMembershipMode(community.membershipMode().name());
		return record;
	}

	private static CommunityView toView(CommunitiesRecord row) {
		return new CommunityView(row.getId(), row.getSlug(), row.getNameEn(), row.getNameAm(), row.getSubcity(),
				row.getWoreda(), LatLng.of(row.getCentroid()), CommunityStatus.valueOf(row.getStatus()),
				MembershipMode.valueOf(row.getMembershipMode()));
	}

}
