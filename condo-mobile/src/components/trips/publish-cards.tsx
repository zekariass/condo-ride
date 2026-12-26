/** The cards of D03 Publish a trip (Figma 23:338, 72:1876, 72:1990). */
import { Pressable, StyleSheet, View } from 'react-native';

import type { EarningsEstimate, Route } from '@/api/ride-types';
import { AppText, Button, Card, Icon } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, weekdayName, type Money } from '@/lib/format';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';
import { nameOf } from '@/trips/texts';

import { Divider, KeyValue, Overline } from './parts';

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
          <Overline>{route ? `${m.trips.route} · ${route.code}` : m.trips.route}</Overline>
          <AppText variant="bodyStrong">{route ? nameOf(route, language) : m.trips.chooseRoute}</AppText>
        </View>
        <AppText variant="captionStrong" color={colors.teal}>
          {route ? m.trips.change : m.trips.choose}
        </AppText>
        <Icon name="chevronRight" size={14} color={colors.teal} />
      </Pressable>
      {route ? (
        <Pressable accessibilityRole="button" accessibilityLabel={`${m.trips.stopsTitle}: ${count}`} onPress={onStops} style={styles.stops}>
          <View style={styles.rail}>
            <View style={styles.track} />
            {places.map((place, i) => (
              <View
                key={place.placeId}
                style={[styles.dot, i === places.length - 1 && styles.dotEnd, skipped.includes(place.placeId) && styles.dotSkipped]}
              />
            ))}
          </View>
          <View style={styles.names}>
            <AppText variant="micro" color={colors.gray} style={styles.flex}>
              {nameOf(places[0].place, language)}
            </AppText>
            <AppText variant="captionStrong" color={stopsError ? colors.danger : colors.teal}>
              {count}
            </AppText>
            <AppText variant="micro" color={colors.gray} align="right" style={styles.flex}>
              {nameOf(places[places.length - 1].place, language)}
            </AppText>
          </View>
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

const negative = (money: Money): Money => ({ ...money, amountMinor: -money.amountMinor });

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
  return (
    <Card style={styles.card}>
      <Overline>{title}</Overline>
      {estimate ? (
        <>
          <KeyValue
            label={interpolate(seats === 1 ? m.trips.estimateFaresOne : m.trips.estimateFares, { seats, fare: money(estimate.farePerSeatFullRoute) })}
            value={money(estimate.fullOccupancy.passengerFares)}
          />
          <KeyValue label={m.trips.estimateFee} value={money(negative(estimate.fullOccupancy.commission))} />
          <Divider />
          <KeyValue strong label={m.trips.estimateNet} value={`~${money(estimate.fullOccupancy.driverNet)}`} />
          <AppText variant="caption" color={colors.gray}>
            {perTrip ? `${m.trips.estimateEach} ${m.trips.estimateNote}` : m.trips.estimateNote}
          </AppText>
        </>
      ) : failed ? (
        <>
          <AppText variant="caption">{m.trips.estimateFailed}</AppText>
          <Button variant="soft" icon="retry" label={m.common.retry} onPress={onRetry} />
        </>
      ) : (
        <AppText variant="caption" color={colors.gray} accessibilityLiveRegion="polite">
          {m.trips.estimateLoading}
        </AppText>
      )}
    </Card>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { padding: spacing.md + spacing.xxs, gap: spacing.md },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: touchTarget },
  tile: { width: 40, height: 40, borderRadius: radius.md, backgroundColor: colors.tealBg, alignItems: 'center', justifyContent: 'center' },
  stops: { gap: spacing.sm, minHeight: touchTarget },
  rail: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center' },
  track: { position: 'absolute', left: 6, right: 6, height: 3, backgroundColor: colors.tealLight },
  dot: { width: 14, height: 14, borderRadius: 7, borderWidth: 3, borderColor: colors.teal, backgroundColor: colors.white },
  dotEnd: { width: 12, height: 12, borderRadius: 3, borderColor: colors.amber, backgroundColor: colors.amber },
  dotSkipped: { borderColor: colors.line, backgroundColor: colors.line },
  names: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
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
