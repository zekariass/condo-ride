/** The end of a trip: what was driven and earned (API specification §3.8). */
import { StyleSheet } from 'react-native';
import { useRouter } from 'expo-router';

import type { Completion } from '@/api/run-types';
import { Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { Divider, KeyValue } from '@/components/trips/parts';
import { AppText, Button, Card } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime } from '@/lib/format';
import type { StoredAction } from '@/running/store';
import type { RunView } from '@/running/view';
import { colors, spacing } from '@/theme/tokens';
import { nameOf } from '@/trips/texts';

import { Problems, SyncNotice } from './parts';

export function Summary({ view, actions, completion }: { view: RunView | null; actions: StoredAction[]; completion: Completion | null }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const waiting = view?.completing && !completion;
  const count = (...statuses: string[]) => view?.passengers.filter((p) => statuses.includes(p.status)).reduce((sum, p) => sum + p.seats, 0) ?? 0;
  const earnings = completion?.earnings;
  return (
    <StepScreen title={m.run.completedTitle} footer={<Button variant="secondary" label={m.run.toToday} onPress={() => router.dismissTo('/today')} />}>
      {waiting ? (
        <>
          <Notice tone="warning" icon="clock" title={m.run.completingTitle} body={m.run.completingBody} />
          <SyncNotice />
        </>
      ) : (
        <Notice tone="success" title={m.run.completedTitle} body={m.run.completedBody} />
      )}
      {view ? <Problems view={view} actions={actions} /> : null}
      <Card style={styles.card}>
        {view ? <AppText variant="bodyStrong">{nameOf(view.ride.route, language)}</AppText> : null}
        {completion ? (
          <AppText variant="caption" color={colors.gray}>
            {formatTime(completion.completedAt, i18n)}
          </AppText>
        ) : null}
        <Divider />
        <KeyValue label={m.run.travelled} value={String(completion?.passengers ?? count('BOARDED', 'COMPLETED'))} />
        <KeyValue label={m.run.noShows} value={String(completion?.noShows ?? count('NO_SHOW'))} />
      </Card>
      {earnings ? (
        <Card style={styles.card}>
          <KeyValue label={m.run.cashFares} value={formatMoney(earnings.cashFares, language)} />
          {earnings.digitalFares.amountMinor > 0 ? <KeyValue label={m.run.digitalFares} value={formatMoney(earnings.digitalFares, language)} /> : null}
          <KeyValue label={m.run.fee} value={formatMoney({ ...earnings.commission, amountMinor: -earnings.commission.amountMinor }, language)} />
          <Divider />
          <KeyValue strong label={m.run.youEarn} value={formatMoney(earnings.net, language)} />
          <AppText variant="caption" color={colors.gray}>
            {m.run.earningsNote}
          </AppText>
        </Card>
      ) : null}
    </StepScreen>
  );
}

const styles = StyleSheet.create({ card: { gap: spacing.md } });
