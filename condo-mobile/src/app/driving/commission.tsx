import type { ReactNode } from 'react';
import { RefreshControl, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import { useTransactions, useUnpaidTrips, useWallet } from '@/api/earnings';
import type { Liability, WalletTransaction } from '@/api/earnings-types';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { Limits, StandingNotice } from '@/components/earnings/parts';
import { RewardBalance } from '@/components/rewards/parts';
import { Divider, KeyValue, LoadFailed, Overline } from '@/components/trips/parts';
import { AppText, Button, Card } from '@/components/ui';
import { standingOf } from '@/earnings/standing';
import { transactionAmount, transactionName, whenText } from '@/earnings/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney } from '@/lib/format';
import { colors, spacing } from '@/theme/tokens';
import { useFresh, usePull } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';

/** D07b, D07c, D07e The commission owed, against both limits, for which trips, and how it changed (Figma 82:122, 82:272, 105:226). */
export default function CommissionScreen() {
  const { m, language } = useI18n();
  const router = useRouter();
  const wallet = useWallet();
  const unpaid = useUnpaidTrips();
  const latest = useTransactions();
  useFresh(wallet.refetch);
  useFresh(unpaid.refetch);
  useFresh(latest.refetch);
  const all = [wallet, unpaid, latest];
  const reload = () => Promise.all([wallet.refetch(), unpaid.refetch(), latest.refetch()]);
  const pull = usePull(reload);

  if (!wallet.data) {
    return (
      <StepScreen title={m.money.toPay}>
        {wallet.isError ? <LoadFailed title={m.money.walletFailed} error={wallet.error} busy={wallet.isFetching} onRetry={() => void reload()} /> : <Loading />}
      </StepScreen>
    );
  }

  const { commissionOwed, prepaidBalance, cashEligibility } = wallet.data;
  // What has stopped comes first; a warning explains the bars above it.
  const paused = standingOf(cashEligibility) === 'paused';
  const trips = unpaid.data?.pages.flatMap((page) => page.items) ?? [];
  const changes = latest.data?.pages.flatMap((page) => page.items) ?? [];
  const failed = all.some((query) => query.isError);
  return (
    <StepScreen
      title={m.money.toPay}
      refreshControl={<RefreshControl {...pull} />}
      footer={commissionOwed.amountMinor > 0 ? <Button variant="secondary" label={m.money.howToPay} onPress={() => router.push('/driving/how-to-pay')} /> : undefined}>
      {failed ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      {paused ? <StandingNotice eligibility={cashEligibility} /> : null}
      <Card style={styles.card}>
        <View accessible>
          <AppText variant="caption" color={colors.gray}>
            {m.money.youOwe}
          </AppText>
          <AppText variant="display">{formatMoney(commissionOwed, language)}</AppText>
        </View>
        <Limits eligibility={cashEligibility} />
      </Card>
      {paused ? null : <StandingNotice eligibility={cashEligibility} />}
      <RewardBalance wallet={wallet.data} />
      {prepaidBalance.amountMinor > 0 ? (
        <Card style={styles.card}>
          <KeyValue label={m.money.prepaid} value={formatMoney(prepaidBalance, language)} />
          <AppText variant="caption" color={colors.gray}>
            {m.money.prepaidHelp}
          </AppText>
        </Card>
      ) : null}
      {trips.length > 0 ? (
        <Rows title={m.money.oldest} more={unpaid.hasNextPage} busy={unpaid.isFetchingNextPage} onMore={() => void unpaid.fetchNextPage()}>
          {trips.map((trip) => (
            <UnpaidTrip key={trip.id} trip={trip} />
          ))}
        </Rows>
      ) : null}
      {changes.length > 0 ? (
        <Rows title={m.money.latest} more={latest.hasNextPage} busy={latest.isFetchingNextPage} onMore={() => void latest.fetchNextPage()}>
          {changes.map((change) => (
            <Change key={change.id} change={change} />
          ))}
        </Rows>
      ) : latest.data ? (
        <AppText variant="caption" color={colors.gray} align="center">
          {m.money.nothingYet}
        </AppText>
      ) : null}
    </StepScreen>
  );
}

function Rows({ title, more, busy, onMore, children }: { title: string; more: boolean; busy: boolean; onMore: () => void; children: ReactNode[] }) {
  const { m } = useI18n();
  return (
    <Card style={styles.card}>
      <Overline>{title}</Overline>
      {children.map((row, i) => (
        <View key={i} style={styles.item}>
          {i > 0 ? <Divider /> : null}
          {row}
        </View>
      ))}
      {more ? <Button variant="soft" label={m.money.showMore} loading={busy} onPress={onMore} /> : null}
    </Card>
  );
}

function Row({ title, detail, value, under }: { title: string; detail: string; value: string; under?: string }) {
  return (
    <View style={styles.row} accessible accessibilityLabel={[title, detail, under ? `${value} ${under}` : value].join('. ')}>
      <View style={styles.flex}>
        <AppText variant="captionStrong">{title}</AppText>
        <AppText variant="caption" color={colors.gray}>
          {detail}
        </AppText>
      </View>
      <View>
        <AppText variant="captionStrong" align="right">
          {value}
        </AppText>
        {under ? (
          <AppText variant="micro" color={colors.gray} align="right">
            {under}
          </AppText>
        ) : null}
      </View>
    </View>
  );
}

function UnpaidTrip({ trip }: { trip: Liability }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const partly = trip.outstanding.amountMinor < trip.amount.amountMinor;
  return (
    <Row
      title={`${trip.route.code} · ${nameOf(trip.route, language)}`}
      detail={whenText(trip.completedAt, i18n)}
      value={formatMoney(trip.outstanding, language)}
      under={partly ? interpolate(m.money.ofAmount, { amount: formatMoney(trip.amount, language) }) : undefined}
    />
  );
}

function Change({ change }: { change: WalletTransaction }) {
  const i18n = useI18n();
  return <Row title={transactionName(change, i18n.m)} detail={whenText(change.at, i18n)} value={transactionAmount(change, i18n.language)} />;
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.md },
  item: { gap: spacing.md },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
});
