import { Pressable, RefreshControl } from 'react-native';
import { useRouter } from 'expo-router';

import { useSchedules } from '@/api/rides';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { LoadFailed } from '@/components/trips/parts';
import { ScheduleCard } from '@/components/trips/schedule-card';
import { EmptyState } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { useSession } from '@/session/session';
import { useFresh, usePull } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';
import { listedSchedules } from '@/trips/view';

/** D14 Repeating trips (Figma 72:3187). They are made in the publish flow by choosing days. */
export default function Schedules() {
  const { m, language } = useI18n();
  const router = useRouter();
  const { canPublish } = useSession();
  const query = useSchedules();
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  const schedules = query.data ? listedSchedules(query.data) : null;
  return (
    <StepScreen
      title={m.trips.schedules}
      refreshControl={<RefreshControl {...pull} />}
      action={canPublish && schedules ? { label: m.trips.publish, onPress: () => router.push('/driving/publish') } : undefined}>
      {schedules ? (
        <>
          {query.isError ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
          {schedules.length === 0 ? <EmptyState icon="repeat" title={m.trips.schedulesNone} body={m.trips.schedulesNoneBody} /> : null}
          {schedules.map((schedule) => (
            <Pressable
              key={schedule.id}
              accessibilityRole="button"
              accessibilityHint={nameOf(schedule.route, language)}
              onPress={() => router.push({ pathname: '/driving/schedule/[id]', params: { id: schedule.id } })}>
              <ScheduleCard schedule={schedule} />
            </Pressable>
          ))}
        </>
      ) : query.isError ? (
        <LoadFailed title={m.trips.schedulesFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : (
        <Loading />
      )}
    </StepScreen>
  );
}
