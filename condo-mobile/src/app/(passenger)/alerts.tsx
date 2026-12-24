import { Card, EmptyState, Screen } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';

/** P14 Route Alerts. Saved routes and alert matching arrive in M5. */
export default function Alerts() {
  const { m } = useI18n();
  return (
    <Screen title={m.alerts.title}>
      <Card>
        <EmptyState icon="bell" title={m.common.comingSoon} body={m.alerts.empty} />
      </Card>
    </Screen>
  );
}
