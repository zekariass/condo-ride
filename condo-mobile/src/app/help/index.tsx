import { useState } from 'react';
import { Pressable, RefreshControl, StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import { useSupportCases, type SupportCase, type SupportTopic } from '@/api/support';
import { Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { AboutTrip, useRole, type About } from '@/components/support/parts';
import { Divider, LoadFailed } from '@/components/trips/parts';
import { AppText, Button, Card, Icon, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { sentText } from '@/messages/view';
import { recentCases, STATUS_TONE, TOPIC_ICON, topicsFor } from '@/support/help';
import { colors, spacing, touchTarget } from '@/theme/tokens';
import { useFresh, useNow, usePull } from '@/trips/hooks';

/** P18a Help: my requests, and what a new one is about (Figma 102:2). `booking` or `ride`: opened from that trip. */
export default function HelpScreen() {
  const { m } = useI18n();
  const router = useRouter();
  const { booking, ride } = useLocalSearchParams<{ booking?: string; ride?: string }>();
  const about: About = { ...(booking ? { booking } : {}), ...(ride ? { ride } : {}) };
  const aboutTrip = !!booking || !!ride;
  const query = useSupportCases();
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  const { questions, safety } = topicsFor(useRole(about), aboutTrip);
  const choose = (topic: SupportTopic) => router.push({ pathname: '/help/new', params: { topic, ...about } });
  return (
    <StepScreen title={aboutTrip ? m.support.getHelp : m.support.title} refreshControl={<RefreshControl {...pull} />}>
      {aboutTrip ? (
        <AboutTrip {...about} />
      ) : query.data ? (
        <Requests cases={query.data} stale={query.isError} />
      ) : query.isError ? (
        <LoadFailed title={m.support.casesFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : null}
      <Topics title={m.support.need} topics={questions} color={colors.teal} onChoose={choose} />
      <Topics title={m.support.report} topics={safety} color={colors.danger} onChoose={choose} />
      {aboutTrip ? null : (
        <AppText variant="caption" color={colors.gray}>
          {m.support.tripHint}
        </AppText>
      )}
    </StepScreen>
  );
}

function Requests({ cases, stale }: { cases: SupportCase[]; stale: boolean }) {
  const { m } = useI18n();
  const [all, setAll] = useState(false);
  const recent = recentCases(cases);
  const shown = all ? cases : recent;
  return (
    <>
      {stale ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      {cases.length > 0 ? (
        <Section title={m.support.yours}>
          <Card style={styles.list}>
            {shown.map((one, i) => (
              <View key={one.id}>
                {i > 0 ? <Divider /> : null}
                <Request one={one} />
              </View>
            ))}
          </Card>
          {all || cases.length === recent.length ? null : <Button variant="ghost" label={interpolate(m.support.showAll, { count: cases.length })} onPress={() => setAll(true)} />}
        </Section>
      ) : null}
    </>
  );
}

function Request({ one }: { one: SupportCase }) {
  const i18n = useI18n();
  const { m } = i18n;
  const router = useRouter();
  const now = useNow();
  return (
    <Pressable accessibilityRole="button" onPress={() => router.push({ pathname: '/help/[id]', params: { id: one.id } })} style={({ pressed }) => [styles.line, pressed && styles.pressed]}>
      <View style={styles.flex}>
        <AppText variant="bodyStrong">{m.support.topic[one.topic]}</AppText>
        <AppText variant="caption" color={colors.gray}>
          {`${one.code} · ${sentText(one.lastMessageAt, now, m, i18n, true)}`}
        </AppText>
      </View>
      <StatusPill tone={STATUS_TONE[one.status]} label={m.support.status[one.status]} />
      <Icon name="chevronRight" size={16} color={colors.gray} />
    </Pressable>
  );
}

function Topics({ title, topics, color, onChoose }: { title: string; topics: SupportTopic[]; color: string; onChoose: (topic: SupportTopic) => void }) {
  const { m } = useI18n();
  return (
    <Section title={title}>
      <Card style={styles.list}>
        {topics.map((topic, i) => (
          <View key={topic}>
            {i > 0 ? <Divider /> : null}
            <Pressable accessibilityRole="button" onPress={() => onChoose(topic)} style={({ pressed }) => [styles.line, pressed && styles.pressed]}>
              <Icon name={TOPIC_ICON[topic]} size={20} color={color} />
              <AppText variant="body" style={styles.flex}>
                {m.support.topic[topic]}
              </AppText>
              <Icon name="chevronRight" size={16} color={colors.gray} />
            </Pressable>
          </View>
        ))}
      </Card>
    </Section>
  );
}

function Section({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <View style={styles.section}>
      <AppText variant="heading" accessibilityRole="header">
        {title}
      </AppText>
      {children}
    </View>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  section: { gap: spacing.md },
  list: { paddingVertical: spacing.xs },
  line: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: touchTarget + 4, paddingVertical: spacing.sm },
  pressed: { opacity: 0.6 },
});
