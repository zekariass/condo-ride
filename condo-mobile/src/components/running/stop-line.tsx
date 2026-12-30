/** The stops as a line, with their riders (D04) or their expected times (D05). */
import type { ReactNode } from 'react';
import { StyleSheet, View } from 'react-native';

import { AppText, Card } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { formatTime } from '@/lib/format';
import type { RunStop, RunView } from '@/running/view';
import { colors, spacing } from '@/theme/tokens';
import { nameOf } from '@/trips/texts';

export function StopLine({ view, outlined, children, detail }: {
  view: RunView;
  outlined?: boolean;
  /** Under the name of a stop. */
  children?: (stop: RunStop) => ReactNode;
  detail?: (stop: RunStop) => string | null;
}) {
  const i18n = useI18n();
  const { clock, language } = i18n;
  return (
    <Card outlined={outlined}>
      {view.stops.map((stop, i) => {
        const end = i === view.stops.length - 1;
        const behind = !!stop.departedAt;
        const line = detail?.(stop);
        return (
          <View key={stop.seq} style={styles.row}>
            <AppText variant="caption" color={colors.gray} style={clock === 'ethiopian' ? styles.timeWide : styles.time}>
              {formatTime(stop.arrivedAt ?? stop.eta ?? stop.plannedAt, i18n)}
            </AppText>
            <View style={styles.rail}>
              <View style={[styles.dot, stop.seq === view.first.seq && styles.dotFirst, end && styles.dotEnd, behind && styles.dotBehind]} />
              {end ? null : <View style={[styles.line, behind && styles.lineBehind]} />}
            </View>
            <View style={[styles.body, end && styles.bodyEnd]}>
              <AppText variant="bodyStrong" color={behind ? colors.gray : colors.dark}>
                {nameOf(stop, language)}
              </AppText>
              {line ? (
                <AppText variant="caption" color={colors.gray}>
                  {line}
                </AppText>
              ) : null}
              {children?.(stop)}
            </View>
          </View>
        );
      })}
    </Card>
  );
}

const styles = StyleSheet.create({
  row: { flexDirection: 'row', gap: spacing.md },
  time: { width: 42, paddingTop: spacing.xxs },
  timeWide: { width: 70, paddingTop: spacing.xxs },
  rail: { width: 14, alignItems: 'center', paddingTop: spacing.xs },
  dot: { width: 14, height: 14, borderRadius: 7, borderWidth: 3, borderColor: colors.teal, backgroundColor: colors.white },
  dotFirst: { backgroundColor: colors.teal },
  dotEnd: { borderRadius: 3, borderColor: colors.amber, backgroundColor: colors.amber },
  dotBehind: { borderColor: colors.gray, backgroundColor: colors.gray },
  line: { flex: 1, width: 2, backgroundColor: colors.tealLight },
  lineBehind: { backgroundColor: colors.line },
  // Room for a time on two lines.
  body: { flex: 1, minHeight: 52, gap: spacing.sm, paddingBottom: spacing.lg },
  bodyEnd: { paddingBottom: 0, minHeight: 0 },
});
