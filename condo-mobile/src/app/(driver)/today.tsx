import { Card, EmptyState, Screen } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';

/** D02 Driver home: next trip, later trips, peak-hour prompt. Publishing (D03) arrives in M3. */
export default function DriverToday() {
  const { m } = useI18n();
  return (
    <Screen title={m.driver.todayTitle}>
      <Card>
        <EmptyState icon="car" title={m.common.comingSoon} body={m.driver.todayEmpty} />
      </Card>
    </Screen>
  );
}
