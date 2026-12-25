/** What each day of a week or month brought (Figma D07a). Every bar can be read aloud; the scale is only for the eye. */
import { StyleSheet, View } from 'react-native';

import type { EarningsDay } from '@/api/earnings-types';
import { AppText } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { weekdayOf } from '@/lib/addis-time';
import { dayNumber, formatMoney, weekdayName } from '@/lib/format';
import { colors, spacing } from '@/theme/tokens';
import { fullDay } from '@/trips/texts';

const HEIGHT = 120;
/** A day that brought something is always seen. */
const LEAST = 6;
const NOTHING = 4;
const WEEK = 7;

export function EarningsChart({ days, today }: { days: EarningsDay[]; today: string }) {
  const i18n = useI18n();
  const { m, language, calendar } = i18n;
  const most = Math.max(1, ...days.map((day) => day.net.amountMinor));
  const week = days.length <= WEEK;
  return (
    <View>
      <View style={styles.lines} accessibilityElementsHidden importantForAccessibility="no-hide-descendants">
        {[0, 1, 2].map((line) => (
          <View key={line} style={styles.line} />
        ))}
      </View>
      <View style={[styles.bars, { gap: week ? spacing.lg : spacing.xxs }]}>
        {days.map(({ date, net, trips }, i) => {
          const now = date === today;
          const label = week ? weekdayName(weekdayOf(date), language, 'letter') : i % WEEK === 0 ? String(dayNumber(date, calendar)) : '';
          const height = net.amountMinor > 0 ? Math.max(LEAST, (net.amountMinor / most) * HEIGHT) : NOTHING;
          const count = trips === 1 ? m.money.tripOne : interpolate(m.money.tripCount, { count: trips });
          return (
            <View key={date} style={styles.day} accessible accessibilityRole="text" accessibilityLabel={`${fullDay(date, i18n)}: ${formatMoney(net, language)}, ${count}`}>
              <View style={styles.space}>
                <View
                  style={[
                    { height, backgroundColor: net.amountMinor <= 0 ? colors.line : now ? colors.amber : colors.teal },
                    week ? styles.wide : styles.narrow,
                  ]}
                />
              </View>
              {/* Wider than a day of the month: it may reach over the neighbours, which have none. */}
              <AppText variant="micro" align="center" numberOfLines={1} color={now ? colors.dark : colors.gray} style={[styles.label, now && styles.now]}>
                {label}
              </AppText>
            </View>
          );
        })}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  lines: { position: 'absolute', left: 0, right: 0, top: 0, height: HEIGHT, justifyContent: 'space-between', paddingBottom: HEIGHT / 3 },
  line: { height: 0, borderTopWidth: 1, borderColor: colors.line, borderStyle: 'dashed' },
  bars: { flexDirection: 'row' },
  day: { flex: 1, alignItems: 'center', gap: spacing.sm },
  space: { height: HEIGHT, alignSelf: 'stretch', justifyContent: 'flex-end' },
  wide: { borderRadius: spacing.xs + spacing.xxs },
  narrow: { borderRadius: spacing.xxs },
  label: { width: 28 },
  now: { fontWeight: '700' },
});
