import { RefreshControl, StyleSheet, View } from 'react-native';

import { useDriverRewards, type DriverAward, type RewardGoal } from '@/api/rewards';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { FreeJourneysCard } from '@/components/rewards/parts';
import { Divider, LoadFailed } from '@/components/trips/parts';
import { AppText, Card, EmptyState, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatDay } from '@/lib/format';
import { awardState, awardText, conditions, goalText, offerText, pastDay } from '@/rewards/texts';
import { colors, spacing } from '@/theme/tokens';
import { useFresh, useNow, usePull } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';

/** D16 Journeys without commission, what can be earned and what was received (Figma 105:125). */
export default function RewardsScreen() {
  const { m } = useI18n();
  const query = useDriverRewards();
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  const rewards = query.data;
  return (
    <StepScreen title={m.rewards.title} refreshControl={<RefreshControl {...pull} />}>
      {!rewards ? (
        query.isError ? (
          <LoadFailed title={m.rewards.failed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
        ) : (
          <Loading />
        )
      ) : (
        <>
          {query.isError ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
          <FreeJourneysCard all={rewards.freeJourneys} />
          {rewards.programmes.length > 0 ? (
            <>
              <Heading>{m.rewards.canEarn}</Heading>
              {rewards.programmes.map((goal) => (
                // Listed twice while the reward of an earlier period waits for budget.
                <Goal key={`${goal.id} ${goal.waiting}`} goal={goal} />
              ))}
              <AppText variant="caption" color={colors.gray}>
                {m.rewards.paidOnly}
              </AppText>
            </>
          ) : rewards.freeJourneys.length === 0 && rewards.awards.length === 0 ? (
            <EmptyState icon="gift" title={m.rewards.nothing} body={m.rewards.nothingBody} />
          ) : null}
          {rewards.awards.length > 0 ? (
            <>
              <Heading>{m.rewards.received}</Heading>
              <Card style={styles.list}>
                {rewards.awards.map((award, i) => (
                  <View key={award.id}>
                    {i > 0 ? <Divider /> : null}
                    <Award award={award} />
                  </View>
                ))}
              </Card>
            </>
          ) : null}
        </>
      )}
    </StepScreen>
  );
}

function Heading({ children }: { children: string }) {
  return (
    <AppText variant="heading" accessibilityRole="header">
      {children}
    </AppText>
  );
}

function Goal({ goal }: { goal: RewardGoal }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const limits = conditions(goal, m);
  // More than the goal is still the goal.
  const value = Math.min(goal.value, goal.threshold);
  const until = goal.reached ? m.rewards.reached : goal.periodEndsOn ? interpolate(m.rewards.until, { day: formatDay(goal.periodEndsOn, i18n) }) : null;
  return (
    <Card style={styles.goal}>
      <View style={styles.spread}>
        <AppText variant="bodyStrong" style={styles.flex}>
          {nameOf(goal, language)}
        </AppText>
        <StatusPill tone="amber" label={offerText(goal, m, language)} />
      </View>
      <View>
        <AppText variant="caption" color={colors.gray}>
          {goalText(goal, m)}
        </AppText>
        {limits ? (
          <AppText variant="caption" color={colors.gray}>
            {limits}
          </AppText>
        ) : null}
      </View>
      <View style={styles.track} accessibilityElementsHidden importantForAccessibility="no-hide-descendants">
        <View style={[styles.fill, { width: `${(value / goal.threshold) * 100}%` }]} />
      </View>
      <View style={styles.spread}>
        <AppText variant="captionStrong">{interpolate(m.rewards.ofGoal, { value, threshold: goal.threshold })}</AppText>
        {until ? (
          <AppText variant="caption" color={colors.gray}>
            {until}
          </AppText>
        ) : null}
      </View>
      {goal.waiting ? <Notice tone="warning" icon="clock" body={m.rewards.waiting} /> : null}
    </Card>
  );
}

function Award({ award }: { award: DriverAward }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const day = pastDay(award.at, useNow(), m, i18n);
  const state = awardState(award, m);
  return (
    <View style={styles.award} accessible>
      <View style={styles.flex}>
        <AppText variant="body">{nameOf(award, language)}</AppText>
        <AppText variant="caption" color={colors.gray}>
          {state ? `${day} · ${state}` : day}
        </AppText>
      </View>
      <AppText variant="bodyStrong" color={award.status === 'EXPIRED' || award.status === 'TAKEN_BACK' ? colors.gray : colors.dark}>
        {awardText(award, m, language)}
      </AppText>
    </View>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  goal: { gap: spacing.md },
  spread: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: spacing.md },
  track: { height: 8, borderRadius: 4, backgroundColor: colors.line, overflow: 'hidden' },
  fill: { height: 8, borderRadius: 4, backgroundColor: colors.teal },
  list: { paddingVertical: spacing.xs },
  award: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, paddingVertical: spacing.md },
});
