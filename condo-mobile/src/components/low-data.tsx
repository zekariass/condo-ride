import { StyleSheet, View } from 'react-native';

import { SwitchRow } from '@/components/trips/parts';
import { AppText, Card } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { lowData, useLowData } from '@/storage/low-data';
import { colors, spacing } from '@/theme/tokens';

/** Figma P15d, in the account of passengers and of drivers. */
export function LowDataSetting() {
  const { m } = useI18n();
  const on = useLowData();
  return (
    <View style={styles.group}>
      <Card style={styles.card}>
        <SwitchRow title={m.lowData.title} detail={m.lowData.detail} value={on} onChange={lowData.set} />
      </Card>
      {on ? (
        <AppText variant="caption" color={colors.gray}>
          {m.lowData.note}
        </AppText>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  group: { gap: spacing.md },
  card: { paddingVertical: spacing.xs },
});
