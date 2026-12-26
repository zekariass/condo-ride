import { useRouter } from 'expo-router';

import { StepScreen } from '@/components/driver/step-screen';
import { Button, EmptyState } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';

/** Deleted, here or on another phone, while a message or a list still led to it. */
export function AlertGone() {
  const { m } = useI18n();
  const router = useRouter();
  return (
    <StepScreen title={m.tabs.alerts}>
      <EmptyState icon="bell" title={m.alerts.gone} body={m.alerts.goneBody} />
      <Button variant="secondary" label={m.alerts.seeAlerts} onPress={() => router.dismissTo('/alerts')} />
    </StepScreen>
  );
}
