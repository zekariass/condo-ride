/** Today: riders look for more seats than there are, at a time the driver is free (Figma D02e). An invitation, no order. */
import { Pressable, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import { windowText } from '@/alerts/window';
import { useDemand } from '@/api/rides';
import { AppText, Icon } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { timeInAddis } from '@/lib/addis-time';
import { formatMoney, isoDateInAddis } from '@/lib/format';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';
import { useFresh } from '@/trips/hooks';
import { dayText } from '@/trips/texts';

/** For a driver who can publish. Silent while it cannot be read: nothing depends on it. */
export function DemandCard({ now }: { now: Date }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const { data, refetch } = useDemand();
  useFresh(refetch);
  const prompt = data?.find((one) => Date.parse(one.end) > now.getTime());
  if (!prompt) return null;
  const { estimate } = prompt;
  const title = interpolate(m.trips.demandTitle, { route: prompt.route.code });
  const lines = [
    `${dayText(isoDateInAddis(prompt.start), now, m, i18n)} ${windowText(timeInAddis(prompt.start), timeInAddis(prompt.end), i18n)}`,
    interpolate(m.trips.demandPeople, { count: prompt.peopleWaiting }),
    ...(estimate
      ? [interpolate(estimate.riders === 1 ? m.trips.demandNetOne : m.trips.demandNet, { amount: formatMoney(estimate.driverNet, language), riders: estimate.riders })]
      : []),
  ];
  return (
    <View style={styles.card}>
      <View style={styles.bolt}>
        <Icon name="bolt" size={18} color={colors.white} />
      </View>
      <View style={styles.text} accessible accessibilityLabel={[title, ...lines].join('. ')}>
        <AppText variant="bodyStrong">{title}</AppText>
        {lines.map((line) => (
          <AppText key={line} variant="caption" color={colors.amberDark}>
            {line}
          </AppText>
        ))}
      </View>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={m.trips.demandAdd}
        onPress={() => router.push({ pathname: '/driving/publish', params: { routeId: prompt.route.id, departureAt: prompt.suggestedDepartureAt } })}
        style={({ pressed }) => [styles.button, pressed && styles.pressed]}>
        <AppText variant="captionStrong" color={colors.white}>
          {m.trips.demandAdd}
        </AppText>
      </Pressable>
    </View>
  );
}

const styles = StyleSheet.create({
  card: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, padding: spacing.md, borderRadius: radius.lg, backgroundColor: colors.amberLight },
  bolt: { width: 36, height: 36, borderRadius: radius.pill, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.amber },
  text: { flex: 1, gap: spacing.xxs },
  button: { minHeight: touchTarget, justifyContent: 'center', paddingHorizontal: spacing.md, borderRadius: radius.md, backgroundColor: colors.dark },
  pressed: { opacity: 0.85 },
});
