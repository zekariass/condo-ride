/** D05 On the way to the next stop (Figma 24:132), without the map (W-9): the stop, its riders and the line of stops. */
import { StyleSheet, View } from 'react-native';

import { AppText, Button, Card } from '@/components/ui';
import { Overline } from '@/components/trips/parts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatTime } from '@/lib/format';
import { minutesText, minutesTo, riderName, seatsAndFare } from '@/running/texts';
import { gettingOnAt, missingAt, type RunStop, type RunView } from '@/running/view';
import { colors, radius, shadow, spacing } from '@/theme/tokens';
import { nameOf } from '@/trips/texts';

import { MissingRider } from './at-stop';
import { RiderRow, useDirections } from './parts';
import { StopLine } from './stop-line';

export function NextStop({ view, stop, now }: { view: RunView; stop: RunStop; now: number }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const open = useDirections();
  const starting = view.status === 'READY_TO_DEPART' && stop.seq === view.first.seq;
  return (
    <View style={styles.banner}>
      <View style={styles.row}>
        <View style={styles.flex}>
          <AppText variant="captionStrong" color={colors.onTealMuted}>
            {starting ? m.run.firstStop : m.run.nextStop}
          </AppText>
          <AppText variant="title" color={colors.onTeal} accessibilityRole="header">
            {nameOf(stop, language)}
          </AppText>
        </View>
        <View style={styles.eta}>
          {stop.eta ? (
            <AppText variant="title" color={colors.onTeal}>
              {minutesText(minutesTo(stop.eta, now), m)}
            </AppText>
          ) : null}
          <AppText variant="caption" color={colors.onTealMuted} align="right">
            {interpolate(stop.eta ? m.run.around : m.run.planned, { time: formatTime(stop.eta ?? stop.plannedAt, i18n) })}
          </AppText>
        </View>
      </View>
      {stop.location ? <Button variant="outlineOnTeal" icon="directions" label={m.run.directions} onPress={() => open(stop)} /> : null}
    </View>
  );
}

export function Driving({ view, stop, now }: { view: RunView; stop: RunStop; now: number }) {
  const i18n = useI18n();
  const { m } = i18n;
  const behind = Math.max(0, ...view.stops.filter((s) => s.departedAt).map((s) => s.seq));
  // The position can move the trip past a stop before everybody there was checked.
  const missing = behind > 0 ? missingAt(view, behind) : [];
  const on = gettingOnAt(view, stop.seq).filter((p) => p.status === 'CONFIRMED' && !missing.includes(p));
  const off = view.passengers.filter((p) => p.status === 'BOARDED' && p.dropoffSeq <= stop.seq);
  const detail = (s: RunStop) => {
    if (s.departedAt) return m.run.behind;
    const getsOn = view.passengers.filter((p) => p.status === 'CONFIRMED' && p.pickupSeq === s.seq).length;
    const getsOff = view.passengers.filter((p) => (p.status === 'CONFIRMED' || p.status === 'BOARDED') && p.dropoffSeq === s.seq).length;
    return [getsOn ? `${m.run.getsOn}: ${getsOn}` : null, getsOff ? `${m.run.getsOff}: ${getsOff}` : null].filter(Boolean).join(' · ') || null;
  };
  return (
    <>
      <NextStop view={view} stop={stop} now={now} />
      {missing.length > 0 ? (
        <Card style={styles.card}>
          <Overline>{m.run.missingTitle}</Overline>
          {missing.map((p) => (
            <MissingRider key={p.bookingId} view={view} rider={p} now={now} />
          ))}
        </Card>
      ) : null}
      <Card style={styles.card}>
        {on.map((p) => (
          <RiderRow key={p.bookingId} rider={p} title={interpolate(m.run.pickUp, { name: riderName(p, m) })} detail={seatsAndFare(p, m, i18n)} />
        ))}
        {off.map((p) => (
          <RiderRow key={p.bookingId} rider={p} title={interpolate(m.run.dropOff, { name: riderName(p, m) })} detail={seatsAndFare(p, m, i18n)} />
        ))}
        {on.length + off.length === 0 ? (
          <AppText variant="caption" color={colors.gray}>
            {m.run.nobodyHere}
          </AppText>
        ) : null}
      </Card>
      <StopLine view={view} detail={detail} />
    </>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  banner: { backgroundColor: colors.tealDark, borderRadius: radius.lg, padding: spacing.lg, gap: spacing.md, ...shadow.card },
  row: { flexDirection: 'row', alignItems: 'flex-start', gap: spacing.md },
  eta: { alignItems: 'flex-end', flexShrink: 1 },
  card: { gap: spacing.md },
});
