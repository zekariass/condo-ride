import { PublishNotice } from '@/components/driver/entry';
import { Card, EmptyState, Screen } from '@/components/ui';
import { useFreshDriverProfile } from '@/driver/use-application';
import { useI18n } from '@/i18n/i18n';

/** D02 Driver home: next trip, later trips, peak-hour prompt. Publishing (D03) arrives in M3. */
export default function DriverToday() {
  const { m } = useI18n();
  // Keeps the role and publishing permission in step with the server while driving.
  useFreshDriverProfile();
  return (
    <Screen title={m.driver.todayTitle}>
      <PublishNotice />
      <Card>
        <EmptyState icon="car" title={m.common.comingSoon} body={m.driver.todayEmpty} />
      </Card>
    </Screen>
  );
}
