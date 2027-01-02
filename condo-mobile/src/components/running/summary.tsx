/** D06a The end of a trip: what was driven and earned, and what it added to the commission owed (Figma 82:539). */
import { StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import type { CommissionStatus } from '@/api/earnings-types';
import type { Completion } from '@/api/run-types';
import { Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { Limits } from '@/components/earnings/parts';
import { KeyValue } from '@/components/trips/parts';
import { AppText, Button, Card } from '@/components/ui';
import { standingOf } from '@/earnings/standing';
import { less, limitText, whenText } from '@/earnings/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney } from '@/lib/format';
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
  const commission = completion?.commissionStatus;
  const subtitle = [view ? nameOf(view.ride.route, language) : null, completion ? whenText(completion.completedAt, i18n) : null].filter(Boolean).join(' · ');
  return (
    <StepScreen
      title={m.run.completedTitle}
      subtitle={subtitle || undefined}
      footer={
        <>
          <Button variant="secondary" label={m.run.toToday} onPress={() => router.dismissTo('/today')} />
          {commission && commission.totalOwed.amountMinor > 0 ? (
            <Button variant="soft" label={m.money.howToPay} onPress={() => router.push('/driving/how-to-pay')} />
          ) : null}
        </>
      }>
      {waiting ? (
        <>
          <Notice tone="warning" icon="clock" title={m.run.completingTitle} body={m.run.completingBody} />
          <SyncNotice />
        </>
      ) : completion ? null : (
        <Notice tone="success" title={m.run.completedTitle} body={m.run.completedBody} />
      )}
      {view ? <Problems view={view} actions={actions} /> : null}
      {completion ? (
        <Earned completion={completion} />
      ) : (
        <Card style={styles.card}>
          <KeyValue label={m.run.travelled} value={String(count('BOARDED', 'COMPLETED'))} />
          <KeyValue label={m.run.noShows} value={String(count('NO_SHOW'))} />
        </Card>
      )}
      {commission ? <Owed status={commission} /> : null}
    </StepScreen>
  );
}

function Earned({ completion: { earnings, passengers, noShows } }: { completion: Completion }) {
  const { m, language } = useI18n();
  return (
    <Card style={styles.card}>
      <View accessible>
        <AppText variant="caption" color={colors.gray}>
          {m.run.yours}
        </AppText>
        <AppText variant="display" color={colors.teal}>
          {formatMoney(earnings.net, language)}
        </AppText>
      </View>
      <KeyValue label={passengers === 1 ? m.run.riderCash : interpolate(m.run.ridersCash, { count: passengers })} value={formatMoney(earnings.cashFares, language)} />
      {earnings.digitalFares.amountMinor > 0 ? <KeyValue label={m.run.digitalFares} value={formatMoney(earnings.digitalFares, language)} /> : null}
      {earnings.pickupSurcharges?.amountMinor ? <KeyValue label={m.money.fromBlock} value={formatMoney(earnings.pickupSurcharges, language)} /> : null}
      <KeyValue label={m.money.commission} value={formatMoney(less(earnings.commission), language)} />
      {noShows > 0 ? <KeyValue label={m.run.noShows} value={String(noShows)} /> : null}
    </Card>
  );
}

function Owed({ status: { waived, owedForThisRide, paidFromPrepaid, paidFromEarnings, totalOwed, cashEligibility } }: { status: CommissionStatus }) {
  const { m, language } = useI18n();
  const standing = standingOf(cashEligibility);
  // A trip completed before there were rewards may still be on this phone.
  const free = waived ? waived.amountMinor > 0 : false;
  const text = [
    free ? interpolate(m.run.waived, { amount: formatMoney(waived, language) }) : null,
    paidFromPrepaid.amountMinor > 0 ? interpolate(m.run.fromPrepaid, { amount: formatMoney(paidFromPrepaid, language) }) : null,
    paidFromEarnings?.amountMinor ? interpolate(m.run.fromEarnings, { amount: formatMoney(paidFromEarnings, language) }) : null,
    owedForThisRide.amountMinor > 0 ? interpolate(m.run.owedAdded, { amount: formatMoney(owedForThisRide, language) }) : free || paidFromPrepaid.amountMinor > 0 || paidFromEarnings?.amountMinor ? null : m.run.owedNone,
    standing === 'paused' ? m.money.stoppedNow : standing === 'near' ? limitText(cashEligibility, m.money.stopAt, language) : null,
  ];
  return (
    <Card style={styles.card}>
      <View style={styles.owed} accessible>
        <AppText variant="bodyStrong">{m.money.toPay}</AppText>
        <AppText variant="bodyStrong">{formatMoney(totalOwed, language)}</AppText>
      </View>
      <Limits eligibility={cashEligibility} />
      <AppText variant="caption" color={{ paused: colors.danger, near: colors.amberDark, allowed: colors.gray, fine: colors.gray }[standing]}>
        {text.filter(Boolean).join(' ')}
      </AppText>
    </Card>
  );
}

const styles = StyleSheet.create({
  card: { gap: spacing.md },
  owed: { flexDirection: 'row', justifyContent: 'space-between', gap: spacing.md },
});
