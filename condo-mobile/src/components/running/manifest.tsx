/** D04 Riders and stops (Figma 24:2). Last names are not on it: the server does not send them; phone numbers come on their own, around the trip (api/contacts.ts). */
import { StyleSheet, View } from 'react-native';

import { useOnline } from '@/api/rides';
import { Notice } from '@/components/driver/parts';
import { AppText, Icon, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney } from '@/lib/format';
import { useBookedNet } from '@/running/estimate';
import { doorstepText, riderName, seatsAndFare, seatsText } from '@/running/texts';
import { openAt, type RunStop, type RunView } from '@/running/view';
import { colors, spacing } from '@/theme/tokens';

import { RiderRow } from './parts';
import { StopLine } from './stop-line';

function Fact({ value, label, color }: { value: string; label: string; color: string }) {
  return (
    <View style={styles.fact} accessible accessibilityLabel={`${label}: ${value}`}>
      <AppText variant="heading" color={color} align="center" numberOfLines={1} adjustsFontSizeToFit style={styles.bold}>
        {value}
      </AppText>
      <AppText variant="micro" color={colors.gray} align="center">
        {label}
      </AppText>
    </View>
  );
}

export function ManifestList({ view }: { view: RunView }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const riders = view.passengers.filter((p) => p.status !== 'NO_SHOW');
  const cash = riders.filter((p) => p.paymentMethod === 'CASH' && p.cashCollectionStatus === 'PENDING').reduce((sum, p) => sum + p.payable.amountMinor, 0);
  const net = useBookedNet(view.ride, view.passengers);
  // Offline, nobody new can ask.
  const free = useOnline() ? openAt(view) : null;

  const at = (stop: RunStop) => {
    const on = riders.filter((p) => p.pickupSeq === stop.seq);
    const off = riders.filter((p) => p.dropoffSeq === stop.seq);
    if (on.length + off.length === 0 && free?.seq !== stop.seq) return null;
    return (
      <View style={styles.riders}>
        {on.map((p) => (
          <RiderRow
            key={p.bookingId}
            rider={p}
            detail={[doorstepText(p, m, i18n) ?? seatsAndFare(p, m, i18n), p.blockPickup && p.seats > 1 ? seatsText(p.seats, m) : null, p.participationType === 'EN_ROUTE' ? m.run.joined : null].filter(Boolean).join(' · ')}
            right={p.status === 'CONFIRMED' ? <StatusPill dot tone={p.blockPickup ? 'amber' : 'teal'} label={p.blockPickup ? m.run.doorstep : m.run.getsOn} /> : <StatusPill tone="success" icon="tick" label={m.run.isCheckedIn} />}
          />
        ))}
        {off.map((p) => (
          <RiderRow key={p.bookingId} rider={p} detail={seatsText(p.seats, m)} right={<StatusPill dot tone="amber" label={m.run.getsOff} />} />
        ))}
        {free?.seq === stop.seq ? (
          <View style={styles.free}>
            <View style={styles.live}>
              <Icon name="live" size={16} color={colors.amberDark} />
            </View>
            <View style={styles.flex}>
              <AppText variant="labelStrong">{free.seats === 1 ? m.trips.seatOpen : interpolate(m.trips.seatsOpen, { count: free.seats })}</AppText>
              <AppText variant="small" color={colors.gray}>
                {m.run.joinable}
              </AppText>
            </View>
          </View>
        ) : null}
      </View>
    );
  };

  return (
    <>
      <View style={styles.facts}>
        <Fact value={`${view.ride.seatsBooked} / ${view.ride.seatsTotal}`} label={m.run.seatsBooked} color={colors.teal} />
        <Fact value={String(free?.seats ?? 0)} label={m.run.openSeats} color={colors.amberDark} />
        {net ? (
          <Fact value={`~${formatMoney(net, language)}`} label={m.run.estimated} color={colors.dark} />
        ) : (
          <Fact value={formatMoney({ amountMinor: cash, currency: view.ride.farePerSeatFullRoute.currency }, language)} label={m.run.cashDue} color={colors.dark} />
        )}
      </View>
      {riders.length === 0 ? <Notice icon="people" title={m.run.noRiders} body={m.run.noRidersBody} /> : null}
      <StopLine view={view}>{at}</StopLine>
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
  facts: { flexDirection: 'row', gap: 10 },
  fact: { flex: 1, alignItems: 'center', gap: spacing.xxs, paddingVertical: spacing.md, paddingHorizontal: spacing.xs, borderRadius: 14, backgroundColor: colors.white },
  bold: { fontWeight: '700' },
  riders: { gap: spacing.md, marginTop: spacing.xxs },
  free: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  live: { width: 34, height: 34, borderRadius: 17, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.amberLight },
});
