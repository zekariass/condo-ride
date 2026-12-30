/** The cards of D03 Publish a trip (Figma 23:338, 72:1876, 72:1990). */
import { Pressable, StyleSheet, View } from 'react-native';

import type { EarningsEstimate, Route } from '@/api/ride-types';
import { AppText, Button, Card, Icon } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, weekdayName, type Money } from '@/lib/format';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';
import { nameOf } from '@/trips/texts';

import { Overline } from './parts';

export function RouteCard({ route, skipped, stopsError, onRoute, onStops }: {
  route?: Route;
  skipped: string[];
  stopsError: boolean;
  onRoute: () => void;
  onStops: () => void;
}) {
  const { m, language } = useI18n();
  const places = route?.locations ?? [];
  const served = places.filter((place) => !skipped.includes(place.placeId));
  const count =
    served.length === places.length
      ? interpolate(m.trips.allStops, { count: places.length })
      : interpolate(m.trips.someStops, { count: served.length, total: places.length });
  return (
    <Card style={styles.card}>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={`${m.trips.route}: ${route ? `${route.code}, ${nameOf(route, language)}` : m.trips.chooseRoute}`}
        accessibilityHint={m.trips.change}
        onPress={onRoute}
        style={styles.row}>
        <View style={styles.tile}>
          <Icon name="route" size={20} color={colors.teal} />
        </View>
        <View style={styles.flex}>
          <Overline>{m.trips.route}</Overline>
          <AppText variant="bodyStrong">{route ? `${route.code} · ${nameOf(route, language)}` : m.trips.chooseRoute}</AppText>
        </View>
        <AppText variant="captionStrong" color={colors.teal}>
          {route ? m.trips.change : m.trips.choose}
        </AppText>
        <Icon name="chevronRight" size={14} color={colors.teal} />
      </Pressable>
      {route ? (
        <Pressable accessibilityRole="button" accessibilityLabel={`${m.trips.stopsTitle}: ${count}`} onPress={onStops} style={styles.stops}>
          <View style={styles.track}>
            {places.map(({ placeId, place }, i) => {
              const [first, last, skips] = [i === 0, i === places.length - 1, skipped.includes(placeId)];
              return (
                <View key={placeId} style={styles.stop}>
                  <View style={styles.rail}>
                    <View style={[styles.line, first && styles.none]} />
                    <View style={[styles.dot, last && styles.dotEnd, skips && styles.dotSkipped]} />
                    <View style={[styles.line, last && styles.none]} />
                  </View>
                  <AppText variant="micro" color={skips ? colors.dots : colors.gray} align="center" numberOfLines={2} style={styles.stopName}>
                    {nameOf(place, language)}
                  </AppText>
                </View>
              );
            })}
          </View>
          <AppText variant="smallStrong" color={stopsError ? colors.danger : colors.teal} align="center">
            {count}
          </AppText>
          {stopsError ? (
            <AppText variant="caption" color={colors.danger}>
              {m.trips.stopsInvalid}
            </AppText>
          ) : null}
        </Pressable>
      ) : null}
    </Card>
  );
}

/** `available`: the others cannot be chosen. */
export function DayChips({ days, available, onChange }: { days: number[]; available?: number[]; onChange: (days: number[]) => void }) {
  const { language } = useI18n();
  return (
    <View style={styles.days}>
      {[1, 2, 3, 4, 5, 6, 7].map((day) => {
        const on = days.includes(day);
        const disabled = !!available && !available.includes(day);
        return (
          <Pressable
            key={day}
            accessibilityRole="checkbox"
            accessibilityState={{ checked: on, disabled }}
            disabled={disabled}
            accessibilityLabel={weekdayName(day, language)}
            onPress={() => onChange(on ? days.filter((d) => d !== day) : [...days, day].sort((a, b) => a - b))}
            style={[styles.day, on && styles.dayOn, disabled && styles.dayDisabled]}>
            <AppText variant="captionStrong" color={on ? colors.onTeal : colors.dark}>
              {weekdayName(day, language, 'letter')}
            </AppText>
          </Pressable>
        );
      })}
    </View>
  );
}

/** What the server worked out for this exact trip; never shown without the word "estimate" and its assumption. */
export function EstimateCard({ title, seats, estimate, failed, perTrip, onRetry }: {
  title: string;
  seats: number;
  estimate?: EarningsEstimate;
  failed: boolean;
  /** Repeating trips: the numbers are for one of them. */
  perTrip: boolean;
  onRetry: () => void;
}) {
  const { m, language } = useI18n();
  const money = (value: Money) => formatMoney(value, language);
  if (!estimate && failed) {
    return (
      <Card style={styles.card}>
        <Overline>{title}</Overline>
        <AppText variant="caption">{m.trips.estimateFailed}</AppText>
        <Button variant="soft" icon="retry" label={m.common.retry} onPress={onRetry} />
      </Card>
    );
  }
  return (
    <View style={styles.estimate} accessible accessibilityLiveRegion="polite">
      <Icon name="info" size={18} color={colors.tealDark} />
      <View style={styles.flex}>
        {estimate ? (
          <>
            <AppText variant="labelStrong" color={colors.tealDark}>
              {`${title}: ~${money(estimate.fullOccupancy.driverNet)}`}
            </AppText>
            <AppText variant="small" color={colors.tealDark}>
              {[
                interpolate(m.trips.estimateLine, {
                  fares: interpolate(seats === 1 ? m.trips.estimateFaresOne : m.trips.estimateFares, { seats, fare: money(estimate.farePerSeatFullRoute) }),
                  fee: money(estimate.fullOccupancy.commission),
                }),
                perTrip ? m.trips.estimateEach : null,
                m.trips.estimateNote,
              ]
                .filter(Boolean)
                .join(' ')}
            </AppText>
          </>
        ) : (
          <AppText variant="small" color={colors.tealDark}>
            {m.trips.estimateLoading}
          </AppText>
        )}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { padding: spacing.md + spacing.xxs, gap: spacing.md },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: touchTarget },
  tile: { width: 44, height: 44, borderRadius: radius.md, backgroundColor: colors.tealBg, alignItems: 'center', justifyContent: 'center' },
  stops: { gap: spacing.sm, minHeight: touchTarget },
  // The outer stops reach over the edge: the line then begins near it.
  track: { flexDirection: 'row', marginHorizontal: -spacing.md },
  stop: { flex: 1, gap: spacing.xs },
  stopName: { fontSize: 10, lineHeight: 13, paddingHorizontal: 1 },
  rail: { height: 16, flexDirection: 'row', alignItems: 'center' },
  line: { flex: 1, height: 3, backgroundColor: colors.tealLight },
  none: { backgroundColor: 'transparent' },
  dot: { width: 14, height: 14, borderRadius: 7, borderWidth: 3, borderColor: colors.teal, backgroundColor: colors.white },
  dotEnd: { width: 13, height: 13, borderRadius: 3, borderColor: colors.amber, backgroundColor: colors.amber },
  dotSkipped: { borderColor: colors.line, backgroundColor: colors.line },
  estimate: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, padding: 14, borderRadius: 14, backgroundColor: colors.tealBg },
  days: { flexDirection: 'row', gap: spacing.xs + spacing.xxs },
  day: {
    flex: 1,
    height: 44,
    borderRadius: radius.md,
    borderWidth: 1,
    borderColor: colors.line,
    backgroundColor: colors.white,
    alignItems: 'center',
    justifyContent: 'center',
  },
  dayDisabled: { opacity: 0.35 },
  dayOn: { backgroundColor: colors.teal, borderColor: colors.teal },
});
