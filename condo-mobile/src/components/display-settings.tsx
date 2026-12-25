import { StyleSheet, View } from 'react-native';

import { Card, Chip, AppText } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { useSession } from '@/session/session';
import { formatDate, formatTime } from '@/lib/format';
import { colors, spacing } from '@/theme/tokens';

/**
 * Language, clock and calendar choices with a live preview (shared by the passenger and driver account tabs).
 * A choice applies at once on this phone and is saved to the account.
 */
export function DisplaySettings() {
  const i18n = useI18n();
  const { m, language, clock, calendar } = i18n;
  const { savePreferences } = useSession();
  const setLanguage = (value: typeof language) => {
    i18n.setLanguage(value);
    if (value !== language) savePreferences({ language: value });
  };
  const setClock = (value: typeof clock) => {
    i18n.setClock(value);
    if (value !== clock) savePreferences({ clock: value });
  };
  const setCalendar = (value: typeof calendar) => {
    i18n.setCalendar(value);
    if (value !== calendar) savePreferences({ calendar: value });
  };
  const now = new Date();

  return (
    <Card style={styles.card}>
      <AppText variant="heading">{m.account.display}</AppText>

      <Choice label={m.language.label}>
        <Chip label={m.language.am} selected={language === 'am'} onPress={() => setLanguage('am')} />
        <Chip label={m.language.en} selected={language === 'en'} onPress={() => setLanguage('en')} />
      </Choice>

      <Choice label={m.account.clock}>
        <Chip label={m.account.clockEthiopian} selected={clock === 'ethiopian'} onPress={() => setClock('ethiopian')} />
        <Chip label={m.account.clockInternational} selected={clock === 'international'} onPress={() => setClock('international')} />
      </Choice>

      <Choice label={m.account.calendar}>
        <Chip label={m.account.calendarEthiopian} selected={calendar === 'ethiopian'} onPress={() => setCalendar('ethiopian')} />
        <Chip label={m.account.calendarGregorian} selected={calendar === 'gregorian'} onPress={() => setCalendar('gregorian')} />
      </Choice>

      <View style={styles.preview}>
        <AppText variant="caption" color={colors.gray}>
          {m.account.preview}
        </AppText>
        <AppText variant="bodyStrong">
          {formatDate(now, { calendar, language })} · {formatTime(now, { clock, language })}
        </AppText>
      </View>
    </Card>
  );
}

function Choice({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <View style={styles.choice} accessibilityRole="radiogroup" accessibilityLabel={label}>
      <AppText variant="caption" color={colors.gray}>
        {label}
      </AppText>
      <View style={styles.chips}>{children}</View>
    </View>
  );
}

const styles = StyleSheet.create({
  card: { gap: spacing.lg },
  choice: { gap: spacing.sm },
  chips: { flexDirection: 'row', gap: spacing.sm, flexWrap: 'wrap' },
  preview: { backgroundColor: colors.tealBg, borderRadius: 12, padding: spacing.md, gap: spacing.xxs },
});
