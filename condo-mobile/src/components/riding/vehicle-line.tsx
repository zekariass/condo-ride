/** The stops ahead with the vehicle between them: what the app shows instead of a map (W-9). */
import { StyleSheet, View } from 'react-native';

import type { Booking } from '@/api/booking-types';
import { AppText, Card, Icon } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatTime } from '@/lib/format';
import type { Follow } from '@/riding/follow';
import { colors, spacing } from '@/theme/tokens';
import { nameOf } from '@/trips/texts';

import { StopMark } from './parts';

const MARK = 26;

export function VehicleLine({ view, booking }: { view: Follow; booking: Booking }) {
  const i18n = useI18n();
  const { m, language, clock } = i18n;
  const { vehicle, stops } = view;
  const minibus = booking.ride.vehicle.categoryCode !== 'CAR';
  const timeStyle = clock === 'ethiopian' ? styles.timeWide : styles.time;
  const mark = (share: number) => (
    <View
      style={[styles.vehicle, { top: `${share * 100}%` }, vehicle?.old && styles.vehicleOld]}
      accessible
      accessibilityLabel={vehicle?.old ? m.follow.vehicleOld : m.follow.vehicle}>
      <Icon name={minibus ? 'bus' : 'car'} size={15} color={colors.white} />
    </View>
  );
  return (
    <Card>
      {vehicle && vehicle.afterSeq === null ? (
        <View style={styles.lead}>
          <View style={timeStyle} />
          <View style={styles.rail}>
            <View style={styles.line}>{mark(0.4)}</View>
          </View>
        </View>
      ) : null}
      {stops.map((stop, i) => {
        const end = i === stops.length - 1;
        const passed = stop.passed || !!stop.departedAt;
        const here = !passed && !!stop.arrivedAt;
        const own = stop.seq === booking.pickup.seq || stop.seq === booking.dropoff.seq;
        const time = formatTime(stop.arrivedAt ?? stop.eta ?? stop.plannedAt, i18n);
        const about = !stop.arrivedAt && (view.approximate || stop.approximate || !stop.eta);
        const detail = [
          stop.seq === booking.pickup.seq ? m.follow.getOn : stop.seq === booking.dropoff.seq ? m.follow.getOff : null,
          here ? m.follow.here : passed ? m.follow.passed : about ? m.follow.approximate : null,
        ].filter(Boolean).join(' · ');
        return (
          <View key={stop.seq} style={styles.row}>
            <AppText variant="captionStrong" color={colors.gray} style={timeStyle}>
              {time}
            </AppText>
            <View style={styles.rail}>
              {own ? <StopMark end={stop.seq === booking.dropoff.seq} /> : <View style={[styles.dot, passed && styles.dotBehind]} />}
              {end ? null : (
                <View style={[styles.line, passed && !vehicle && styles.lineBehind]}>
                  {vehicle && vehicle.afterSeq === stop.seq && vehicle.share > 0 ? mark(vehicle.share) : null}
                </View>
              )}
              {vehicle && vehicle.afterSeq === stop.seq && vehicle.share === 0 ? <View style={styles.at}>{mark(0)}</View> : null}
            </View>
            <View style={[styles.body, end && styles.bodyEnd]} accessible>
              <AppText variant={own ? 'bodyStrong' : 'body'} color={passed ? colors.gray : colors.dark}>
                {nameOf(stop, language)}
              </AppText>
              {detail ? (
                <AppText variant="caption" color={colors.gray}>
                  {detail}
                </AppText>
              ) : null}
            </View>
          </View>
        );
      })}
      <AppText variant="caption" color={view.positionOld ? colors.amberDark : colors.gray} style={styles.note}>
        {!view.positionAt
          ? m.follow.noPosition
          : view.positionOld
            ? interpolate(m.follow.seenOld, { time: formatTime(view.positionAt, i18n), minutes: view.positionAgeMinutes })
            : interpolate(m.follow.seen, { time: formatTime(view.positionAt, i18n) })}
      </AppText>
    </Card>
  );
}

const styles = StyleSheet.create({
  row: { flexDirection: 'row', gap: spacing.md },
  lead: { flexDirection: 'row', gap: spacing.md, height: 44 },
  time: { width: 42 },
  timeWide: { width: 70 },
  rail: { width: MARK, alignItems: 'center', paddingTop: spacing.xs },
  dot: { width: 10, height: 10, borderRadius: 5, backgroundColor: colors.teal },
  dotBehind: { backgroundColor: colors.gray },
  line: { flex: 1, width: 3, alignItems: 'center', backgroundColor: colors.tealLight },
  lineBehind: { backgroundColor: colors.line },
  vehicle: {
    position: 'absolute',
    width: MARK,
    height: MARK,
    marginTop: -MARK / 2,
    borderRadius: MARK / 2,
    alignItems: 'center',
    justifyContent: 'center',
    backgroundColor: colors.teal,
    borderWidth: 2,
    borderColor: colors.white,
  },
  vehicleOld: { backgroundColor: colors.gray },
  at: { position: 'absolute', top: 10, width: MARK, height: 0 },
  // Room for the vehicle between two stops, and for a time on two lines.
  body: { flex: 1, minHeight: 64, paddingBottom: spacing.md },
  bodyEnd: { minHeight: 0, paddingBottom: 0 },
  note: { marginTop: spacing.md },
});
