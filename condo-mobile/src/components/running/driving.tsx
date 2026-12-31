/** D05 On the way to the next stop (Figma 24:132): over the map the way there, on the sheet the stop and who waits. */
import { Pressable, StyleSheet, View } from 'react-native';

import type { JoinRequest } from '@/api/run-types';
import { CallRider } from '@/components/contact/parts';
import { Overline } from '@/components/trips/parts';
import { AppText, Avatar, Icon, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime } from '@/lib/format';
import { doorstepText, minutesText, minutesTo, riderName, seatsAndFare } from '@/running/texts';
import { gettingOnAt, missingAt, type RunStop, type RunView } from '@/running/view';
import { colors, radius, shadow, spacing } from '@/theme/tokens';
import { nameOf } from '@/trips/texts';

import { CheckIn, MissingRider } from './at-stop';
import { RiderRow, SmallButton, useDirections } from './parts';
import { StopLine } from './stop-line';

/** Later than planned by less than this is on time. */
const LATE_MINUTES = 3;

/** "200 m", "2.4 km". */
export function distanceText(metres: number, m: ReturnType<typeof useI18n>['m']): string {
  if (metres < 1000) return interpolate(m.riding.metres, { count: Math.max(10, Math.round(metres / 10) * 10) });
  const km = metres / 1000;
  return interpolate(m.riding.km, { count: km < 10 ? km.toFixed(1) : String(Math.round(km)) });
}

/** Over the map: how far it still is. The phone's maps app, one tap away, says where to turn. */
export function WayThere({ stop, metres }: { stop: RunStop; metres: number | null }) {
  const { m, language } = useI18n();
  const open = useDirections();
  const name = nameOf(stop, language);
  const directions = interpolate(m.run.directionsTo, { stop: name });
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={directions} disabled={!stop.location} onPress={() => open(stop)} style={({ pressed }) => [styles.banner, pressed && styles.pressed]}>
      <View style={styles.turn}>
        <Icon name="directions" size={28} color={colors.onTeal} />
      </View>
      <View style={styles.flex}>
        <AppText variant="clock" color={colors.onTeal} numberOfLines={1} adjustsFontSizeToFit>
          {metres === null ? name : distanceText(metres, m)}
        </AppText>
        <AppText variant="label" color={colors.tealLight} numberOfLines={1} style={styles.regular}>
          {metres === null ? m.run.directions : directions}
        </AppText>
      </View>
      {stop.location ? <Icon name="chevronRight" size={16} color={colors.tealLight} /> : null}
    </Pressable>
  );
}

/** Over the map, for some seconds: who has just been accepted. */
export function Accepted({ request }: { request: JoinRequest }) {
  const { m, language } = useI18n();
  const name = riderName(request, m);
  return (
    <View style={styles.accepted} accessible accessibilityLiveRegion="polite">
      <Avatar name={name} size={34} />
      <View style={styles.flex}>
        <AppText variant="labelStrong">{interpolate(m.run.acceptedTitle, { amount: formatMoney(request.payable, language) })}</AppText>
        <AppText variant="small" color={colors.gray}>
          {interpolate(m.run.acceptedBody, { name, stop: nameOf(request.pickup, language) })}
        </AppText>
      </View>
      <StatusPill dot tone="teal" label={m.run.youAccepted} />
    </View>
  );
}

/** What the sheet begins with: the stop and when they are there. */
export function NextStop({ view, stop, metres, now }: { view: RunView; stop: RunStop; metres: number | null; now: number }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const starting = view.status === 'READY_TO_DEPART' && stop.seq === view.first.seq;
  const late = stop.eta ? Math.round((Date.parse(stop.eta) - Date.parse(stop.plannedAt)) / 60_000) : 0;
  const state = !stop.eta || starting ? interpolate(m.run.planned, { time: formatTime(stop.plannedAt, i18n) }) : late >= LATE_MINUTES ? interpolate(m.run.late, { minutes: late }) : m.run.onTime;
  return (
    <View style={styles.head}>
      <View style={styles.flex}>
        <Overline>{starting ? m.run.firstStop : m.run.nextStop}</Overline>
        <AppText variant="title" accessibilityRole="header">
          {nameOf(stop, language)}
        </AppText>
      </View>
      <View style={styles.eta}>
        {stop.eta ? (
          <AppText variant="title" color={colors.teal}>
            {minutesText(minutesTo(stop.eta, now), m)}
          </AppText>
        ) : null}
        <AppText variant="small" color={late >= LATE_MINUTES ? colors.amberDark : colors.gray} align="right">
          {[metres === null ? null : distanceText(metres, m), state].filter(Boolean).join(' · ')}
        </AppText>
      </View>
    </View>
  );
}

/** Who gets on and off at the stop they drive to. */
export function Waiting({ view, stop, now }: { view: RunView; stop: RunStop; now: number }) {
  const i18n = useI18n();
  const { m } = i18n;
  const behind = Math.max(0, ...view.stops.filter((s) => s.departedAt).map((s) => s.seq));
  // The position can move the trip past a stop before everybody there was checked.
  const missing = behind > 0 ? missingAt(view, behind) : [];
  const on = gettingOnAt(view, stop.seq).filter((p) => p.status === 'CONFIRMED' && !missing.includes(p));
  const off = view.passengers.filter((p) => p.status === 'BOARDED' && p.dropoffSeq <= stop.seq);
  const atBlock = on.some((p) => p.blockPickup);
  const open = useDirections();
  return (
    <>
      {missing.length > 0 ? (
        <View style={styles.missing}>
          <Overline>{m.run.missingTitle}</Overline>
          {missing.map((p) => (
            <MissingRider key={p.bookingId} view={view} rider={p} now={now} />
          ))}
        </View>
      ) : null}
      {on.length + off.length > 0 ? (
        <View style={styles.riders}>
          {on.map((p) => (
            <RiderRow key={p.bookingId} rider={p} title={interpolate(m.run.pickUp, { name: riderName(p, m) })} detail={[doorstepText(p, m, i18n), seatsAndFare(p, m, i18n)].filter(Boolean).join('\n')} right={<CallRider rideId={view.ride.id} bookingId={p.bookingId} name={riderName(p, m)} />}>
              {p.blockPickup ? <SmallButton icon="directions" label={m.run.toBlock} hint={interpolate(m.run.toBlockOf, { block: p.blockPickup.label })} onPress={() => open(p.blockPickup!)} /> : null}
            </RiderRow>
          ))}
          {off.map((p) => (
            <RiderRow key={p.bookingId} rider={p} title={interpolate(m.run.dropOff, { name: riderName(p, m) })} detail={seatsAndFare(p, m, i18n)} />
          ))}
        </View>
      ) : (
        <AppText variant="caption" color={colors.gray}>
          {m.run.nobodyHere}
        </AppText>
      )}
      {/* They get on at their block, before the vehicle is at the stop. */}
      {atBlock ? <CheckIn view={view} stop={stop} /> : null}
    </>
  );
}

/** Further down the sheet: every stop, with how many get on and off. */
export function AllStops({ view }: { view: RunView }) {
  const { m } = useI18n();
  const detail = (s: RunStop) => {
    if (s.departedAt) return m.run.behind;
    const getsOn = view.passengers.filter((p) => p.status === 'CONFIRMED' && p.pickupSeq === s.seq).length;
    const getsOff = view.passengers.filter((p) => (p.status === 'CONFIRMED' || p.status === 'BOARDED') && p.dropoffSeq === s.seq).length;
    return [getsOn ? `${m.run.getsOn}: ${getsOn}` : null, getsOff ? `${m.run.getsOff}: ${getsOff}` : null].filter(Boolean).join(' · ') || null;
  };
  return <StopLine view={view} outlined detail={detail} />;
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  regular: { fontWeight: '400' },
  pressed: { opacity: 0.85 },
  banner: { flexDirection: 'row', alignItems: 'center', gap: 14, padding: 14, borderRadius: radius.lg, backgroundColor: colors.tealDark, ...shadow.float },
  turn: { width: 52, height: 52, borderRadius: radius.md, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.onTealSoft },
  accepted: { flexDirection: 'row', alignItems: 'center', gap: 10, padding: spacing.md, borderRadius: 14, borderLeftWidth: 4, borderLeftColor: colors.amber, backgroundColor: colors.white, ...shadow.float },
  head: { flexDirection: 'row', alignItems: 'flex-end', gap: spacing.md },
  eta: { alignItems: 'flex-end', flexShrink: 1 },
  riders: { gap: spacing.md, padding: spacing.md, borderRadius: 14, backgroundColor: colors.bg },
  missing: { gap: spacing.md, padding: spacing.md, borderRadius: 14, borderWidth: 1, borderColor: colors.line },
});
