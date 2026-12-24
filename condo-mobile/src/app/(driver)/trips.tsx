import { Card, EmptyState, Screen } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';

/** Published and past trips; manifest (D04) and navigation (D05) arrive in M3. */
export default function DriverTrips() {
  const { m } = useI18n();
  return (
    <Screen title={m.driver.tripsTitle}>
      <Card>
        <EmptyState icon="calendar" title={m.common.comingSoon} body={m.driver.tripsEmpty} />
      </Card>
    </Screen>
  );
}
