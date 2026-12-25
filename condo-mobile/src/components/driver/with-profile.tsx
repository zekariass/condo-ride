import type { ReactNode } from 'react';
import { Redirect } from 'expo-router';

import { useDriverProfile } from '@/api/driver';
import type { DriverProfile } from '@/api/driver-types';
import { Button, EmptyState } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';

import { Loading } from './parts';
import { StepScreen } from './step-screen';

/** Loads the application for a step opened directly; without one, back to the start. */
export function WithProfile({ title, children }: { title: string; children: (profile: DriverProfile) => ReactNode }) {
  const { m } = useI18n();
  const query = useDriverProfile();
  if (query.data) return children(query.data);
  if (query.data === null) return <Redirect href="/drive" />;
  return (
    <StepScreen title={title}>
      {query.isError ? (
        <>
          <EmptyState icon="wifiOff" title={m.drive.loadFailed} body={m.drive.loadFailedBody} />
          <Button variant="secondary" label={m.common.retry} loading={query.isFetching} onPress={() => void query.refetch()} />
        </>
      ) : (
        <Loading />
      )}
    </StepScreen>
  );
}
