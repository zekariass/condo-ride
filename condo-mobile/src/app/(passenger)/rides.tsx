import { Card, EmptyState, Screen } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';

/** P13 My Rides. Upcoming and past bookings arrive with booking in M3. */
export default function MyRides() {
  const { m } = useI18n();
  return (
    <Screen title={m.rides.title}>
      <Card>
        <EmptyState icon="ticket" title={m.common.comingSoon} body={m.rides.empty} />
      </Card>
    </Screen>
  );
}
