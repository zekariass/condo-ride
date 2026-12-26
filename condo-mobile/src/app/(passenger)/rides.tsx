import { useState } from 'react';
import { RefreshControl, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import type { Booking } from '@/api/booking-types';
import { usePastBookings, useUpcomingBookings } from '@/api/bookings';
import { useRepeats } from '@/api/repeats';
import { Loading, Notice } from '@/components/driver/parts';
import { RepeatCard } from '@/components/repeats/parts';
import { BookingCard } from '@/components/riding/parts';
import { LoadFailed, Overline } from '@/components/trips/parts';
import { Button, Chip, EmptyState, Screen } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { isoDateInAddis } from '@/lib/format';
import { spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh, useNow, usePull } from '@/trips/hooks';
import { dayText } from '@/trips/texts';

/** P13 My Rides, upcoming with what repeats above it, and past (Figma 20:275, 78:397, 78:465, 89:460). */
export default function MyRides() {
  const i18n = useI18n();
  const { m } = i18n;
  const router = useRouter();
  const now = useNow();
  const dev = useDevParams();
  const [chosen, setChosen] = useState<'upcoming' | 'past' | null>(null);
  const scope = chosen ?? (dev.open === 'past' ? 'past' : 'upcoming');
  const upcoming = useUpcomingBookings();
  const past = usePastBookings(scope === 'past');
  const { query: repeating, repeats } = useRepeats();
  useFresh(upcoming.query.refetch);
  useFresh(repeating.refetch);

  const query = scope === 'upcoming' ? upcoming.query : past;
  const bookings = scope === 'upcoming' ? upcoming.bookings : past.data?.pages.flatMap((page) => page.items);
  const pull = usePull(() => Promise.all([query.refetch(), ...(scope === 'upcoming' ? [repeating.refetch()] : [])]));

  return (
    <Screen title={m.rides.title} refreshControl={<RefreshControl {...pull} />}>
      <View style={styles.chips} accessibilityRole="radiogroup">
        <Chip label={m.trips.upcoming} selected={scope === 'upcoming'} onPress={() => setChosen('upcoming')} />
        <Chip label={m.trips.past} selected={scope === 'past'} onPress={() => setChosen('past')} />
      </View>
      {bookings ? (
        <>
          {query.isError ? <Notice tone="warning" icon="wifiOff" body={scope === 'upcoming' && bookings.length > 0 ? m.riding.offlineSaved : m.common.offline} /> : null}
          {scope === 'upcoming' && repeats?.length ? (
            <View style={styles.group}>
              <Overline>{m.repeat.section}</Overline>
              {repeats.map((repeat) => (
                <RepeatCard key={repeat.id} repeat={repeat} />
              ))}
            </View>
          ) : scope === 'upcoming' && repeating.isError && !repeats && !query.isError ? (
            <Notice tone="warning" icon="alert" body={m.repeat.listFailed} />
          ) : null}
          {bookings.length === 0 ? (
            <EmptyState icon="ticket" title={scope === 'past' ? m.riding.nonePast : m.riding.noneUpcoming} body={scope === 'past' ? m.riding.nonePastBody : m.riding.noneUpcomingBody} />
          ) : null}
          {byDay(bookings).map(({ day, items }) => (
            <View key={day} style={styles.group}>
              <Overline>{dayText(day, now, m, i18n)}</Overline>
              {items.map((booking) => (
                <BookingCard key={booking.id} booking={booking} now={now} />
              ))}
            </View>
          ))}
        </>
      ) : query.isError ? (
        <LoadFailed title={m.riding.bookingsFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : (
        <Loading />
      )}
      {scope === 'past' && past.hasNextPage ? <Button variant="soft" label={m.trips.more} loading={past.isFetchingNextPage} onPress={() => void past.fetchNextPage()} /> : null}
      {scope === 'upcoming' && bookings ? (
        <Button variant={bookings.length === 0 ? 'secondary' : 'soft'} icon="search" label={m.riding.findRide} onPress={() => router.push('/riding/search')} />
      ) : null}
    </Screen>
  );
}

function byDay(bookings: Booking[]): { day: string; items: Booking[] }[] {
  const groups: { day: string; items: Booking[] }[] = [];
  for (const booking of bookings) {
    const day = isoDateInAddis(booking.pickup.at);
    const last = groups[groups.length - 1];
    if (last?.day === day) last.items.push(booking);
    else groups.push({ day, items: [booking] });
  }
  return groups;
}

const styles = StyleSheet.create({
  chips: { flexDirection: 'row', gap: spacing.sm },
  group: { gap: spacing.sm },
});
