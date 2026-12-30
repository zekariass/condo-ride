/** What else goes the same way, for somebody who has just lost this ride (Figma 46:203): the first one stands out. */
import { useState } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import type { Booking, RideResult } from '@/api/booking-types';
import { useRideSearch } from '@/api/bookings';
import { Loading, Notice } from '@/components/driver/parts';
import { AppText, Button } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime, isoDateInAddis } from '@/lib/format';
import { toParam } from '@/riding/params';
import { criteriaOf, newSearch, type RideSearch } from '@/riding/search';
import { conditionTitle, seatsFreeText } from '@/riding/texts';
import { colors, radius, spacing } from '@/theme/tokens';
import { dayText } from '@/trips/texts';

const SHOWN = 3;

type Place = Pick<Booking['pickup'], 'placeId' | 'nameEn' | 'nameAm'>;

/** The same trip again from now on, for the rest of today and tomorrow. */
export function sameTrip({ pickup, dropoff, seats }: { pickup: Place; dropoff: Place; seats: number }, now: Date, days = 2): RideSearch {
  const place = ({ placeId, nameEn, nameAm }: Place) => ({ id: placeId, nameEn, nameAm });
  return { ...newSearch(now), from: place(pickup), to: place(dropoff), seats, days };
}

export function useOtherRides(booking: Booking) {
  const router = useRouter();
  const [now] = useState(() => new Date());
  const [search] = useState(() => sameTrip(booking, now));
  const [criteria] = useState(() => criteriaOf(search, now));
  const query = useRideSearch(criteria);
  const page = query.data?.pages[0];
  return {
    query,
    page,
    now,
    rides: (page?.items ?? []).filter((ride) => ride.rideId !== booking.ride.id).slice(0, SHOWN),
    seeAll: () => router.push({ pathname: '/riding/results', params: { search: toParam(search) } }),
  };
}

/** `foot`: what leads to all of them is somewhere else on the screen. */
export function OtherRides({ booking, title, foot }: { booking: Booking; title?: string; foot?: boolean }) {
  const { m } = useI18n();
  const router = useRouter();
  const { query, page, now, rides, seeAll } = useOtherRides(booking);
  return (
    <View style={styles.rides}>
      <AppText variant="labelStrong" color={colors.gray} accessibilityRole="header">
        {title ?? m.join.others}
      </AppText>
      {rides.map((ride, i) => (
        <Choice
          key={ride.rideId}
          ride={ride}
          now={now}
          first={i === 0}
          onPress={() =>
            router.push({
              pathname: '/riding/ride/[id]',
              params: { id: ride.rideId, pickup: ride.pickup.placeId, dropoff: ride.dropoff.placeId, seats: String(booking.seats), searchId: page?.searchId ?? '' },
            })
          }
        />
      ))}
      {query.isPending ? (
        <Loading />
      ) : query.isError && !page ? (
        <Notice tone="warning" icon="wifiOff" body={m.join.othersFailed} />
      ) : rides.length === 0 ? (
        <AppText variant="body" color={colors.gray}>
          {m.join.noOthers}
        </AppText>
      ) : null}
      {foot ? null : <Button variant="soft" label={m.riding.seeAll} onPress={seeAll} />}
    </View>
  );
}

function Choice({ ride, now, first, onPress }: { ride: RideResult; now: Date; first: boolean; onPress: () => void }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const joining = ride.candidateType === 'EN_ROUTE_RIDE';
  const time = formatTime(ride.pickup.at, i18n);
  const day = isoDateInAddis(ride.pickup.at);
  const title = `${ride.driver.firstName} · ${joining ? m.join.onTheWayShort : m.join.scheduled}`;
  const detail = [
    day === isoDateInAddis(now) ? interpolate(m.join.arrivesAt, { time }) : `${dayText(day, now, m, i18n)}, ${time}`,
    seatsFreeText(ride.seatsAvailable, m),
    formatMoney(ride.farePerSeat, language),
  ].join(' · ');
  const condition = ride.conditionalDeparture ? conditionTitle(ride.conditionalDeparture, m) : null;
  const action = joining ? m.join.askTitle : m.join.book;
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={[title, detail, condition, action].filter(Boolean).join('. ')} onPress={onPress} style={({ pressed }) => [styles.choice, first && styles.first, pressed && styles.pressed]}>
      <View style={styles.flex}>
        <AppText variant="bodyStrong">{title}</AppText>
        <AppText variant="small" color={colors.gray}>
          {detail}
        </AppText>
        {condition ? (
          <AppText variant="small" color={colors.amberDark}>
            {condition}
          </AppText>
        ) : null}
      </View>
      <AppText variant="smallStrong" color={first ? colors.teal : colors.gray}>
        {action}
      </AppText>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1, gap: spacing.xxs },
  pressed: { opacity: 0.7 },
  rides: { gap: spacing.md },
  choice: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: 62, paddingHorizontal: spacing.lg, paddingVertical: spacing.md, borderRadius: radius.button, borderWidth: 1, borderColor: colors.line, backgroundColor: colors.white },
  first: { borderWidth: 1.5, borderColor: colors.teal, backgroundColor: colors.tealBg },
});
