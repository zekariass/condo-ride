import { Card, EmptyState, Screen } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';

/** D07 Earnings: wallet, commission and payouts arrive in M4. */
export default function DriverEarnings() {
  const { m } = useI18n();
  return (
    <Screen title={m.driver.earningsTitle}>
      <Card>
        <EmptyState icon="wallet" title={m.common.comingSoon} body={m.driver.earningsEmpty} />
      </Card>
    </Screen>
  );
}
