/** Date picker in the person's own calendar (Figma D11f). Takes and returns Gregorian `YYYY-MM-DD`. */
import { useState } from 'react';
import { Modal, Pressable, StyleSheet, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { AppText, Button, Icon } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { addMonths, dayOf, daysInMonth, isoOf, monthsInYear, type YearMonth } from '@/lib/calendar-month';
import { formatDay, monthNames } from '@/lib/format';
import { colors, radius, spacing } from '@/theme/tokens';

interface Props {
  title: string;
  value?: string;
  /** Earlier dates cannot be chosen. */
  min: string;
  /** Later dates cannot be chosen. */
  max?: string;
  onSelect: (isoDate: string) => void;
  onClose: () => void;
}

const COLUMNS = 7;

/** Mount it to open it: the month shown starts from the current value. */
export function DateSheet({ title, value, min, max, onSelect, onClose }: Props) {
  const { m, language, calendar } = useI18n();
  const [selected, setSelected] = useState(value);
  const [shown, setShown] = useState<YearMonth>(() => dayOf(value ?? min, calendar));

  const count = daysInMonth(calendar, shown);
  const weeks = Array.from({ length: Math.ceil(count / COLUMNS) }, (_, week) =>
    Array.from({ length: COLUMNS }, (_unused, i) => week * COLUMNS + i + 1),
  );
  const move = (months: number) => setShown((current) => addMonths(calendar, current, months));
  // Nothing before the month of `min` can be chosen.
  const first = dayOf(min, calendar);
  const canMoveBack = (months: number) => {
    const target = addMonths(calendar, shown, -months);
    return target.year > first.year || (target.year === first.year && target.month >= first.month);
  };

  const last = max === undefined ? null : dayOf(max, calendar);
  const canMoveOn = (months: number) => {
    if (!last) return true;
    const target = addMonths(calendar, shown, months);
    return target.year < last.year || (target.year === last.year && target.month <= last.month);
  };

  const other = calendar === 'ethiopian' ? 'gregorian' : 'ethiopian';
  const calendarName = calendar === 'ethiopian' ? m.drive.calendarEthiopian : m.drive.calendarGregorian;

  return (
    <Modal transparent animationType="slide" onRequestClose={onClose}>
      <Pressable style={styles.scrim} accessibilityRole="button" accessibilityLabel={m.drive.close} onPress={onClose} />
      <SafeAreaView edges={['bottom']} style={styles.sheet} accessibilityViewIsModal>
        <View style={styles.body}>
          <AppText variant="heading" accessibilityRole="header">
            {title}
          </AppText>
          <AppText variant="caption" color={colors.gray}>
            {selected ? `${calendarName} · ${formatDay(selected, { calendar: other, language })}` : calendarName}
          </AppText>

          <Stepper
            label={String(shown.year)}
            previous={m.drive.previousYear}
            next={m.drive.nextYear}
            // The year before may still be reachable by month; then step back as far as `min` allows.
            canGoBack={shown.year > first.year}
            canGoOn={canMoveOn(monthsInYear(calendar))}
            onPrevious={() => (canMoveBack(monthsInYear(calendar)) ? move(-monthsInYear(calendar)) : setShown(first))}
            onNext={() => move(monthsInYear(calendar))}
          />
          <Stepper
            label={monthNames({ calendar, language })[shown.month - 1]}
            previous={m.drive.previousMonth}
            next={m.drive.nextMonth}
            canGoBack={canMoveBack(1)}
            canGoOn={canMoveOn(1)}
            onPrevious={() => move(-1)}
            onNext={() => move(1)}
          />

          <View>
            {weeks.map((days) => (
              <View key={days[0]} style={styles.week}>
                {days.map((day) => {
                  if (day > count) return <View key={day} style={styles.day} />;
                  const iso = isoOf(calendar, { ...shown, day });
                  const disabled = iso < min || (max !== undefined && iso > max);
                  const active = iso === selected;
                  return (
                    <Pressable
                      key={day}
                      accessibilityRole="button"
                      accessibilityLabel={formatDay(iso, { calendar, language })}
                      accessibilityState={{ selected: active, disabled }}
                      disabled={disabled}
                      onPress={() => setSelected(iso)}
                      style={[styles.day, active && styles.dayActive, disabled && styles.dayDisabled]}>
                      <AppText variant="bodyStrong" color={active ? colors.onTeal : colors.dark}>
                        {day}
                      </AppText>
                    </Pressable>
                  );
                })}
              </View>
            ))}
          </View>

          <Button variant="secondary" label={m.drive.useDate} disabled={!selected} onPress={() => selected && onSelect(selected)} />
        </View>
      </SafeAreaView>
    </Modal>
  );
}

function Stepper({ label, previous, next, canGoBack, canGoOn, onPrevious, onNext }: {
  label: string;
  previous: string;
  next: string;
  canGoBack: boolean;
  canGoOn: boolean;
  onPrevious: () => void;
  onNext: () => void;
}) {
  return (
    <View style={styles.stepper}>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={previous}
        accessibilityState={{ disabled: !canGoBack }}
        disabled={!canGoBack}
        onPress={onPrevious}
        style={[styles.arrow, !canGoBack && styles.dayDisabled]}>
        <Icon name="chevronLeft" size={18} color={colors.teal} />
      </Pressable>
      <AppText variant="bodyStrong" align="center" style={styles.stepperLabel} accessibilityLiveRegion="polite">
        {label}
      </AppText>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={next}
        accessibilityState={{ disabled: !canGoOn }}
        disabled={!canGoOn}
        onPress={onNext}
        style={[styles.arrow, !canGoOn && styles.dayDisabled]}>
        <Icon name="chevronRight" size={18} color={colors.teal} />
      </Pressable>
    </View>
  );
}

const styles = StyleSheet.create({
  scrim: { ...StyleSheet.absoluteFill, backgroundColor: colors.scrim },
  sheet: {
    marginTop: 'auto',
    backgroundColor: colors.white,
    borderTopLeftRadius: radius.xl,
    borderTopRightRadius: radius.xl,
  },
  body: { padding: spacing.xl, gap: spacing.md },
  stepper: { flexDirection: 'row', alignItems: 'center', backgroundColor: colors.bg, borderRadius: radius.md },
  stepperLabel: { flex: 1 },
  arrow: { width: 48, height: 48, alignItems: 'center', justifyContent: 'center' },
  week: { flexDirection: 'row' },
  day: { flex: 1, height: 44, alignItems: 'center', justifyContent: 'center', borderRadius: radius.md },
  dayActive: { backgroundColor: colors.teal },
  dayDisabled: { opacity: 0.3 },
});
