import { useMemo } from 'react';
import { StyleSheet, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { useAppConfig } from '@/api/queries';
import { AppText, Card, EmptyState, Icon, StatusPill } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { formatDate, greetingPeriod } from '@/lib/format';
import { useSession } from '@/session/session';
import { colors, radius, shadow, spacing } from '@/theme/tokens';

/**
 * P03 Home (Figma node 15:4). M0 shell: map area, greeting sheet, "Where to?" entry and an empty
 * "Departing soon" list. Search (P04) and live rides arrive in M3; the map library is chosen in the M0 spike.
 */
export default function Home() {
  const { m, language, calendar } = useI18n();
  const { session } = useSession();
  const config = useAppConfig();
  const now = useMemo(() => new Date(), []);

  const greeting = {
    morning: m.home.greetingMorning,
    afternoon: m.home.greetingAfternoon,
    evening: m.home.greetingEvening,
  }[greetingPeriod(now)];
  const name = session.status === 'signedIn' ? (session.user.firstName ?? '') : '';

  return (
    <View style={styles.root}>
      <SafeAreaView edges={['top']} style={styles.map}>
        <View style={styles.mapTop}>
          {config.isSuccess ? (
            <StatusPill label={m.home.serverOnline} tone="success" icon="check" />
          ) : config.isError ? (
            <StatusPill label={m.home.serverOffline} tone="danger" icon="wifiOff" />
          ) : null}
        </View>
        <View style={styles.mapCenter}>
          <Icon name="location" size={28} color={colors.teal} />
          <AppText variant="caption" color={colors.gray}>
            {m.home.mapPlaceholder}
          </AppText>
        </View>
      </SafeAreaView>

      <View style={styles.sheet}>
        <View style={styles.grabber} />
        <AppText variant="title" accessibilityRole="header">
          {name ? `${greeting}, ${name}` : greeting}
        </AppText>
        <AppText variant="body" color={colors.gray}>
          {m.home.subtitle}
        </AppText>

        <View style={styles.search} accessibilityRole="search" accessibilityState={{ disabled: true }}>
          <Icon name="search" />
          <AppText variant="heading" style={styles.flex}>
            {m.home.whereTo}
          </AppText>
          <View style={styles.when}>
            <Icon name="calendar" size={16} color={colors.teal} />
            <AppText variant="captionStrong">{m.home.today}</AppText>
          </View>
        </View>

        <AppText variant="caption" color={colors.gray}>
          {formatDate(now, { calendar, language })}
          {config.data?.features.en_route_booking ? ` · ${m.home.enRouteOn}` : ''}
        </AppText>

        <AppText variant="heading">{m.home.ridesNearYou}</AppText>
        <Card>
          <EmptyState icon="car" title={m.common.comingSoon} body={m.home.noRidesYet} />
        </Card>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1, backgroundColor: colors.bg },
  flex: { flex: 1 },
  map: { flex: 0.42, backgroundColor: colors.tealBg },
  mapTop: { alignItems: 'flex-start', paddingHorizontal: spacing.xl, paddingTop: spacing.sm },
  mapCenter: { flex: 1, alignItems: 'center', justifyContent: 'center', gap: spacing.xs },
  sheet: {
    flex: 0.58,
    marginTop: -spacing.xl,
    backgroundColor: colors.white,
    borderTopLeftRadius: radius.xl,
    borderTopRightRadius: radius.xl,
    paddingHorizontal: spacing.xl,
    paddingTop: spacing.sm,
    gap: spacing.md,
    ...shadow.sheet,
  },
  grabber: { alignSelf: 'center', width: 36, height: 4, borderRadius: 2, backgroundColor: colors.line, marginBottom: spacing.sm },
  search: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.md,
    backgroundColor: colors.bg,
    borderRadius: radius.md,
    paddingHorizontal: spacing.lg,
    minHeight: 56,
  },
  when: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.xs,
    backgroundColor: colors.white,
    borderRadius: radius.sm,
    paddingHorizontal: spacing.sm,
    paddingVertical: spacing.xs,
  },
});
