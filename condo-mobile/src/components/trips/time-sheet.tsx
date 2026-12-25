/** Time of day in Addis Ababa on the person's clock (Figma D03d). Takes and returns `HH:mm`. */
import { useState } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';

import { AppText, Button } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { parseTime, toTime } from '@/lib/addis-time';
import { clockParts, formatClock } from '@/lib/format';
import { colors, radius, spacing } from '@/theme/tokens';
import { timeText } from '@/trips/texts';

import { Overline, Sheet } from './parts';

const PER_ROW = 6;
const range = (from: number, count: number, step = 1) => Array.from({ length: count }, (_, i) => from + i * step);

export function TimeSheet({ title, value, onSelect, onClose }: { title: string; value: string; onSelect: (time: string) => void; onClose: () => void }) {
  const i18n = useI18n();
  const { m } = i18n;
  const [chosen, setChosen] = useState(() => parseTime(value));
  const time = toTime(chosen.hour, chosen.minute);

  // Six hours a row: exactly the Ethiopian parts of the day, 12:00 to 5:00 each.
  const parts = [
    { label: m.trips.morning, from: 6 },
    { label: m.trips.afternoon, from: 12 },
    { label: m.trips.evening, from: 18 },
    { label: m.trips.night, from: 0 },
  ];
  const minutes = range(0, 12, 5);

  return (
    <Sheet title={title} onClose={onClose} footer={<Button variant="secondary" label={interpolate(m.trips.useTime, { time: timeText(time, i18n) })} onPress={() => onSelect(time)} />}>
      <AppText variant="caption" color={colors.gray}>
        {m.trips.addisTime}
      </AppText>
      {parts.map((part) => (
        <View key={part.from} style={styles.part}>
          <Overline>{part.label}</Overline>
          <View style={styles.row}>
            {range(part.from, PER_ROW).map((hour) => (
              <Cell
                key={hour}
                text={clockParts(hour, 0, i18n).time.split(':')[0]}
                label={formatClock(hour, 0, i18n)}
                selected={hour === chosen.hour}
                onPress={() => setChosen({ ...chosen, hour })}
              />
            ))}
          </View>
        </View>
      ))}
      <View style={styles.part}>
        <Overline>{m.trips.minutesLabel}</Overline>
        {[minutes.slice(0, PER_ROW), minutes.slice(PER_ROW)].map((row) => (
          <View key={row[0]} style={styles.row}>
            {row.map((minute) => {
              const text = String(minute).padStart(2, '0');
              return (
                <Cell key={minute} text={text} label={`${m.trips.minutesLabel} ${text}`} selected={minute === chosen.minute} onPress={() => setChosen({ ...chosen, minute })} />
              );
            })}
          </View>
        ))}
      </View>
    </Sheet>
  );
}

function Cell({ text, label, selected, onPress }: { text: string; label: string; selected: boolean; onPress: () => void }) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={label}
      accessibilityState={{ selected }}
      onPress={onPress}
      style={[styles.cell, selected && styles.cellSelected]}>
      <AppText variant="bodyStrong" color={selected ? colors.onTeal : colors.dark}>
        {text}
      </AppText>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  part: { gap: spacing.xs + spacing.xxs },
  row: { flexDirection: 'row', gap: spacing.xs + spacing.xxs },
  cell: { flex: 1, height: 44, borderRadius: radius.md, backgroundColor: colors.bg, alignItems: 'center', justifyContent: 'center' },
  cellSelected: { backgroundColor: colors.teal },
});
