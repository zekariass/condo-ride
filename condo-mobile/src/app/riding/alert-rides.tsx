import { useEffect, useEffectEvent, useState } from 'react';
import { useLocalSearchParams, useRouter } from 'expo-router';

import { useAlert } from '@/api/alerts';
import { ApiError } from '@/api/client';
import { nextDayOf } from '@/alerts/days';
import { searchFromAlert } from '@/alerts/draft';
import { AlertGone } from '@/components/alerts/gone';
import { Loading } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { LoadFailed } from '@/components/trips/parts';
import { Button, EmptyState } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { toParam } from '@/riding/params';
import { windowOf } from '@/riding/search';

/** The rides of a route alert on one day, from a message about several or from the alert itself. Becomes the search for them. */
export default function AlertRides() {
  const { id, day } = useLocalSearchParams<{ id: string; day?: string }>();
  const { m } = useI18n();
  const router = useRouter();
  const query = useAlert(id);
  const [now] = useState(() => new Date());
  /** Chosen here once the day of the message is over. */
  const [chosen, setChosen] = useState<string | null>(null);
  const alert = query.data;
  const next = alert ? nextDayOf(alert.daysOfWeek, alert.windowEnd, now) : null;
  const wanted = chosen ?? (day && /^\d{4}-\d{2}-\d{2}$/.test(day) ? day : null) ?? next;
  const over = !!alert && (!wanted || !windowOf(searchFromAlert(alert, wanted), now));

  const show = useEffectEvent((on: string) => {
    if (alert) router.replace({ pathname: '/riding/results', params: { search: toParam(searchFromAlert(alert, on)), alert: alert.id } });
  });
  const ready = alert && !over ? wanted : null;
  useEffect(() => {
    if (ready) show(ready);
  }, [ready]);

  if (query.error instanceof ApiError && query.error.code === 'NOT_FOUND') return <AlertGone />;
  return (
    <StepScreen title={m.riding.resultsTitle}>
      {over ? (
        <>
          <EmptyState icon="calendar" title={m.alerts.dayOver} body={m.alerts.dayOverBody} />
          {next ? <Button variant="secondary" label={m.alerts.seeRides} onPress={() => setChosen(next)} /> : null}
        </>
      ) : !alert && query.isError ? (
        <LoadFailed title={m.riding.resultsFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : (
        <Loading />
      )}
    </StepScreen>
  );
}
