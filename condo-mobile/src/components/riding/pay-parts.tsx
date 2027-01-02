/** What the screens around paying share (Figma 162:2, 162:80 and 162:171 to 162:421). */
import { Pressable, StyleSheet, View } from 'react-native';

import type { Booking } from '@/api/booking-types';
import { Loading } from '@/components/driver/parts';
import { Divider } from '@/components/trips/parts';
import { AppText, Card, Icon, Radio, RouteLine, type IconName } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { formatTime, isoDateInAddis } from '@/lib/format';
import type { PaymentMethod } from '@/riding/paying';
import { seatsText } from '@/riding/texts';
import { colors, spacing } from '@/theme/tokens';
import { useNow } from '@/trips/hooks';
import { dayAndDate, nameOf } from '@/trips/texts';

/** Which seat this is about. `from`: another name than the stop's, for a pickup at the block. */
export function TripCard({ trip, seats, when }: {
  trip?: { pickup: Pick<Booking['pickup'], 'nameEn' | 'nameAm'>; dropoff: Pick<Booking['dropoff'], 'nameEn' | 'nameAm' | 'at'>; pickupAt: string; from?: string };
  seats: number;
  /** Instead of the day. */
  when?: string;
}) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const now = useNow();
  return (
    <Card style={styles.card}>
      {trip ? (
        <>
          <View style={styles.row}>
            <AppText variant="captionStrong" color={colors.teal} style={styles.flex}>
              {when ?? dayAndDate(isoDateInAddis(trip.pickupAt), now, m, i18n)}
            </AppText>
            <AppText variant="caption" color={colors.gray}>
              {seatsText(seats, m)}
            </AppText>
          </View>
          <RouteLine from={trip.from ?? nameOf(trip.pickup, language)} to={nameOf(trip.dropoff, language)} times={[formatTime(trip.pickupAt, i18n), formatTime(trip.dropoff.at, i18n)]} />
        </>
      ) : (
        <Loading />
      )}
    </Card>
  );
}

/** The ways to pay that the ride takes; with only one of them there is nothing to choose. */
export function PaymentChoice({ methods, chosen, onChoose, disabled }: { methods: readonly string[]; chosen: PaymentMethod; onChoose: (method: PaymentMethod) => void; disabled?: boolean }) {
  const { m } = useI18n();
  const both = methods.includes('GATEWAY') && methods.includes('CASH');
  const way = (method: PaymentMethod, icon: IconName, title: string, detail: string) => (
    <Way key={method} icon={icon} cash={method === 'CASH'} title={title} detail={detail} on={chosen === method} onPress={both && !disabled ? () => onChoose(method) : undefined} radio={both} />
  );
  return (
    <Card style={styles.card}>
      <AppText variant="captionStrong" color={colors.gray} accessibilityRole="header">
        {m.riding.payHow}
      </AppText>
      <View style={styles.ways} accessibilityRole={both ? 'radiogroup' : undefined}>
        {both || chosen === 'GATEWAY' ? way('GATEWAY', 'mobile', m.pay.online, m.pay.onlineHint) : null}
        {both ? <Divider /> : null}
        {both || chosen === 'CASH' ? way('CASH', 'cash', m.riding.cash, both ? m.pay.alsoCash : m.riding.payOnBoard) : null}
      </View>
    </Card>
  );
}

function Way({ icon, cash, title, detail, on, radio, onPress }: { icon: IconName; cash: boolean; title: string; detail: string; on: boolean; radio: boolean; onPress?: () => void }) {
  return (
    <Pressable
      accessible
      accessibilityRole={radio ? 'radio' : undefined}
      accessibilityState={radio ? { selected: on, disabled: !onPress } : undefined}
      accessibilityLabel={`${title}. ${detail}`}
      disabled={!onPress}
      onPress={onPress}
      style={({ pressed }) => [styles.way, pressed && styles.pressed]}>
      <View style={[styles.tile, cash && styles.cash]}>
        <Icon name={icon} size={20} color={colors.white} />
      </View>
      <View style={styles.flex}>
        <AppText variant="labelStrong">{title}</AppText>
        <AppText variant="small" color={colors.gray}>
          {detail}
        </AppText>
      </View>
      {radio ? <Radio on={on} /> : null}
    </Pressable>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  pressed: { opacity: 0.7 },
  card: { gap: spacing.md },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
  ways: { gap: 10 },
  way: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: 48 },
  tile: { width: 40, height: 40, borderRadius: 10, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.teal },
  cash: { backgroundColor: colors.success },
});
