/** The stops of a trip side by side, with how far the vehicle has come (Figma 18:438); also a route as a whole (23:338). */
import { StyleSheet, View } from 'react-native';

import { AppText } from '@/components/ui';
import { colors, spacing } from '@/theme/tokens';

export interface TrackStop {
  key: string;
  name: string;
  time?: string;
  /** `next`: the one the vehicle drives to or stands at. */
  state: 'behind' | 'next' | 'ahead';
}

const DOT = 14;

/** `share`: of the way from the last stop behind to the next one, 0–1. The last stop is the end of the trip. */
export function StopTrack({ stops, share = 0 }: { stops: TrackStop[]; share?: number }) {
  return (
    <View style={styles.track}>
      {stops.map((stop, i) => {
        const [first, last] = [i === 0, i === stops.length - 1];
        const behind = stop.state === 'behind';
        // Each stop draws half of the line on either side of it.
        const left = first ? 0 : behind ? 1 : stop.state === 'next' ? Math.max(0, share * 2 - 1) : 0;
        const right = last ? 0 : behind ? (stops[i + 1]?.state === 'behind' ? 1 : Math.min(1, share * 2)) : 0;
        return (
          <View key={stop.key} style={styles.stop} accessible accessibilityLabel={[stop.name, stop.time].filter(Boolean).join(', ')}>
            <View style={styles.rail}>
              <View style={[styles.line, first && styles.none]}>
                <View style={[styles.done, { width: `${left * 100}%` }]} />
              </View>
              {last ? <View style={styles.end} /> : <View style={[styles.dot, behind && styles.dotBehind, stop.state === 'next' && styles.dotNext]} />}
              <View style={[styles.line, last && styles.none]}>
                <View style={[styles.done, { width: `${right * 100}%` }]} />
              </View>
            </View>
            <AppText variant="micro" align="center" numberOfLines={2} color={behind ? colors.gray : colors.dark} style={[styles.name, (stop.state === 'next' || last) && styles.strong]}>
              {stop.name}
            </AppText>
            {stop.time ? (
              <AppText variant="micro" align="center" color={colors.gray} style={styles.time}>
                {stop.time}
              </AppText>
            ) : null}
          </View>
        );
      })}
    </View>
  );
}

const styles = StyleSheet.create({
  // The outer stops reach over the edge by half a column: the line then begins near it.
  track: { flexDirection: 'row', marginHorizontal: -spacing.md },
  stop: { flex: 1, alignItems: 'center' },
  rail: { flexDirection: 'row', alignItems: 'center', height: 20, marginBottom: spacing.xs },
  line: { flex: 1, height: 4, backgroundColor: colors.line },
  none: { backgroundColor: 'transparent' },
  done: { height: 4, backgroundColor: colors.teal },
  dot: { width: DOT, height: DOT, borderRadius: DOT / 2, borderWidth: 2, borderColor: colors.dots, backgroundColor: colors.white },
  dotBehind: { borderColor: colors.teal, backgroundColor: colors.teal },
  dotNext: { width: 18, height: 18, borderRadius: 9, borderWidth: 3, borderColor: colors.teal },
  end: { width: DOT, height: DOT, borderRadius: 3, backgroundColor: colors.amber },
  name: { fontSize: 10, lineHeight: 13, paddingHorizontal: 1 },
  strong: { fontWeight: '600' },
  time: { fontSize: 10, lineHeight: 13, fontWeight: '400' },
});
