/** D04 Riders and stops (Figma 24:2). Phone numbers and last names are not on it: the server does not send them. */
import { StyleSheet, View } from 'react-native';

import { EmptyState, AppText, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney } from '@/lib/format';
import { riderName, seatsAndFare } from '@/running/texts';
import type { RunStop, RunView } from '@/running/view';
import { colors, radius, spacing } from '@/theme/tokens';

import { RiderRow } from './parts';
import { StopLine } from './stop-line';

function Fact({ value, label, color }: { value: string; label: string; color: string }) {
  return (
    <View style={styles.fact} accessible accessibilityLabel={`${label}: ${value}`}>
      <AppText variant="heading" color={color} align="center" numberOfLines={1} adjustsFontSizeToFit>
        {value}
      </AppText>
      <AppText variant="micro" color={colors.gray} align="center">
        {label}
      </AppText>
    </View>
  );
}

export function ManifestList({ view }: { view: RunView }) {
  const { m, language } = useI18n();
  const riders = view.passengers.filter((p) => p.status !== 'NO_SHOW');
  const cash = riders.filter((p) => p.paymentMethod === 'CASH' && p.cashCollectionStatus === 'PENDING').reduce((sum, p) => sum + p.payable.amountMinor, 0);
  const currency = view.ride.farePerSeatFullRoute.currency;

  const at = (stop: RunStop) => {
    const on = riders.filter((p) => p.pickupSeq === stop.seq);
    const off = riders.filter((p) => p.dropoffSeq === stop.seq);
    if (on.length + off.length === 0) return null;
    return (
      <View style={styles.riders}>
        {on.map((p) => (
          <RiderRow
            key={p.bookingId}
            rider={p}
            right={
              p.status === 'CONFIRMED' ? (
                <StatusPill tone="teal" label={m.run.getsOn} />
              ) : (
                <StatusPill tone="success" icon="tick" label={m.run.isCheckedIn} />
              )
            }
          />
        ))}
        {off.length > 0 ? (
          <View style={styles.off}>
            <AppText variant="caption" style={styles.flex}>
              {off.map((p) => riderName(p, m)).join(' · ')}
            </AppText>
            <StatusPill tone="amber" label={m.run.getsOff} />
          </View>
        ) : null}
      </View>
    );
  };

  return (
    <>
      <View style={styles.facts}>
        <Fact value={`${view.ride.seatsBooked} / ${view.ride.seatsTotal}`} label={m.run.seatsBooked} color={colors.teal} />
        <Fact value={String(riders.length)} label={m.run.riders} color={colors.amberDark} />
        <Fact value={formatMoney({ amountMinor: cash, currency }, language)} label={m.run.cashDue} color={colors.dark} />
      </View>
      {riders.length === 0 ? <EmptyState icon="people" title={m.run.noRiders} body={m.run.noRidersBody} /> : null}
      <StopLine view={view}>{at}</StopLine>
      {riders
        .filter((p) => p.participationType === 'EN_ROUTE')
        .map((p) => (
          <AppText key={p.bookingId} variant="caption" color={colors.gray}>
            {`${riderName(p, m)} · ${m.run.joined} · ${seatsAndFare(p, m, { language, clock: 'international', calendar: 'gregorian' })}`}
          </AppText>
        ))}
      {view.passengers
        .filter((p) => p.status === 'NO_SHOW')
        .map((p) => (
          <AppText key={p.bookingId} variant="caption" color={colors.gray}>
            {interpolate(m.run.codeNoShow, { name: riderName(p, m) })}
          </AppText>
        ))}
    </>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  facts: { flexDirection: 'row', gap: spacing.sm + spacing.xxs },
  fact: {
    flex: 1,
    alignItems: 'center',
    justifyContent: 'center',
    gap: spacing.xxs,
    paddingVertical: spacing.md,
    paddingHorizontal: spacing.xs,
    borderRadius: radius.md + spacing.xxs,
    backgroundColor: colors.white,
  },
  riders: { gap: spacing.md },
  off: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
});
