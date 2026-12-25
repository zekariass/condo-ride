import { useState } from 'react';
import { Pressable, RefreshControl, StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import { ApiError } from '@/api/client';
import { queryClient } from '@/api/queries';
import { rideApi, rideKeys, tripsChanged, useSchedule } from '@/api/rides';
import type { Schedule, ScheduleStatus } from '@/api/ride-types';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { LinkCard, LoadFailed, Overline, Sheet } from '@/components/trips/parts';
import { ScheduleCard } from '@/components/trips/schedule-card';
import { AppText, Button, Card, EmptyState, Icon } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatDate, formatTime } from '@/lib/format';
import { colors, spacing, touchTarget } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh, usePull } from '@/trips/hooks';
import { canCancel } from '@/trips/view';

/** D14a–b One repeating trip: its next trips, pausing, resuming and ending (Figma 72:3242, 72:3278). */
export default function ScheduleScreen() {
  const { m } = useI18n();
  const { id } = useLocalSearchParams<{ id: string }>();
  const dev = useDevParams();
  const query = useSchedule(id);
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  if (query.data) return <Details key={`${id}${dev.link ?? ''}`} schedule={query.data} stale={query.isError} refreshControl={<RefreshControl {...pull} />} />;
  const missing = query.error instanceof ApiError && query.error.problem.status === 404;
  return (
    <StepScreen title={m.trips.schedule}>
      {missing ? (
        <EmptyState icon="repeat" title={m.trips.scheduleNotFound} body={m.trips.notFoundBody} />
      ) : query.isError ? (
        <LoadFailed title={m.trips.schedulesFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : (
        <Loading />
      )}
    </StepScreen>
  );
}

function Details({ schedule, stale, refreshControl }: {
  schedule: Schedule;
  stale: boolean;
  refreshControl: React.ComponentProps<typeof StepScreen>['refreshControl'];
}) {
  const i18n = useI18n();
  const { m } = i18n;
  const router = useRouter();
  const { published } = useLocalSearchParams<{ published?: 'now' | 'earlier' }>();
  const dev = useDevParams();
  const [asking, setAsking] = useState<'PAUSED' | 'ENDED' | null>(dev.open === 'end' ? 'ENDED' : dev.open === 'pause' ? 'PAUSED' : null);
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Setting a status twice gives the same result, so repeating it after a lost answer is safe.
  const setStatus = async (status: ScheduleStatus) => {
    if (sending) return;
    setSending(true);
    setError(null);
    try {
      const next = await rideApi.updateSchedule(schedule.id, { status });
      queryClient.setQueryData(rideKeys.schedule(schedule.id), next);
      setAsking(null);
    } catch (e) {
      setError(driverErrorMessage(e, m));
    } finally {
      tripsChanged();
      setSending(false);
    }
  };

  const alive = schedule.nextRides.filter(canCancel);
  const stay = alive.length === 0 ? null : alive.length === 1 ? m.trips.tripsStayOne : interpolate(m.trips.tripsStay, { count: alive.length });
  const errorText = error ? (
    <AppText variant="caption" color={colors.danger} accessibilityRole="alert" accessibilityLiveRegion="polite">
      {error}
    </AppText>
  ) : null;

  return (
    <StepScreen title={m.trips.schedule} refreshControl={refreshControl}>
      {stale ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      {published && schedule.status === 'ACTIVE' ? (
        <Notice
          tone="success"
          title={published === 'earlier' ? m.trips.earlierTitle : m.trips.schedulePublishedTitle}
          body={published === 'earlier' ? m.trips.earlierBody : m.trips.schedulePublishedBody}
        />
      ) : null}
      <ScheduleCard schedule={schedule} />
      {schedule.pairedScheduleId ? (
        <LinkCard
          icon="repeat"
          title={m.trips.pairedBack}
          onPress={() => router.push({ pathname: '/driving/schedule/[id]', params: { id: schedule.pairedScheduleId as string } })}
        />
      ) : null}

      {schedule.nextRides.length > 0 || schedule.status === 'ACTIVE' ? (
        <Card style={styles.card}>
          <Overline>{m.trips.nextTrips}</Overline>
          {schedule.nextRides.map((ride) => (
            <Pressable
              key={ride.rideId}
              accessibilityRole="button"
              onPress={() => router.push({ pathname: '/driving/trip/[id]', params: { id: ride.rideId } })}
              style={styles.trip}>
              <AppText variant="body" color={ride.status === 'CANCELLED' ? colors.gray : colors.dark} style={styles.flex}>
                {formatDate(ride.departureAt, i18n)}
              </AppText>
              <AppText variant={ride.status === 'CANCELLED' ? 'caption' : 'bodyStrong'} color={ride.status === 'CANCELLED' ? colors.danger : colors.dark}>
                {ride.status === 'CANCELLED' ? m.trips.statusCancelled : formatTime(ride.departureAt, i18n)}
              </AppText>
              <Icon name="chevronRight" size={14} color={colors.gray} />
            </Pressable>
          ))}
          <AppText variant="caption" color={colors.gray}>
            {schedule.nextRides.length > 0 ? m.trips.horizon : m.trips.nextTripsNone}
          </AppText>
        </Card>
      ) : null}

      {asking ? null : errorText}
      {schedule.status === 'ACTIVE' ? <Button variant="soft" label={m.trips.pause} onPress={() => setAsking('PAUSED')} /> : null}
      {schedule.status === 'PAUSED' ? (
        <Button variant="secondary" label={m.trips.resume} loading={sending && !asking} onPress={() => void setStatus('ACTIVE')} />
      ) : null}
      {schedule.status !== 'ENDED' ? <Button variant="dangerOutline" label={m.trips.end} onPress={() => setAsking('ENDED')} /> : null}

      {asking && schedule.status !== 'ENDED' ? (
        <Sheet
          title={asking === 'ENDED' ? m.trips.endTitle : m.trips.pauseTitle}
          onClose={() => setAsking(null)}
          footer={
            <>
              {errorText}
              <Button
                variant={asking === 'ENDED' ? 'danger' : 'secondary'}
                label={asking === 'ENDED' ? m.trips.end : m.trips.pause}
                loading={sending}
                onPress={() => void setStatus(asking)}
              />
              <Button variant="soft" label={m.trips.keepIt} disabled={sending} onPress={() => setAsking(null)} />
            </>
          }>
          <View style={styles.text}>
            <AppText variant="body">{asking === 'ENDED' ? m.trips.endBody : m.trips.pauseBody}</AppText>
            {stay ? <AppText variant="body">{stay}</AppText> : null}
          </View>
        </Sheet>
      ) : null}
    </StepScreen>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.sm },
  trip: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm, minHeight: touchTarget },
  text: { gap: spacing.sm },
});
