/** Ways into rewards and ride credit (Figma 105:2, 105:125), and what their screens share. */
import { useRef, useState } from 'react';
import { StyleSheet, View } from 'react-native';
import * as Crypto from 'expo-crypto';
import { useRouter } from 'expo-router';

import { earningsApi, earningsKeys, moneyChanged } from '@/api/earnings';
import type { DriverWallet } from '@/api/earnings-types';
import { queryClient } from '@/api/queries';
import { useDriverRewards, useRideCredit, type FreeJourneys, type RideCredit } from '@/api/rewards';
import { Notice } from '@/components/driver/parts';
import { LinkCard } from '@/components/trips/parts';
import { AppText, Button, Card, ListRow } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatDay, formatMoney } from '@/lib/format';
import { journeysLeft, journeysText, lastDay } from '@/rewards/texts';
import { colors, radius, spacing } from '@/theme/tokens';
import { useFresh } from '@/trips/hooks';
import { outcomeUnknown } from '@/trips/submit';

/** On the driver's profile. */
export function DriverRewardsRow() {
  const { m } = useI18n();
  const router = useRouter();
  return (
    <Card style={styles.row}>
      <ListRow icon="gift" label={m.rewards.title} onPress={() => router.push('/driving/rewards')} />
    </Card>
  );
}

/** On Earnings, while there is something to use or to earn. */
export function DriverRewardsCard() {
  const { m } = useI18n();
  const router = useRouter();
  const { data } = useDriverRewards();
  if (!data) return null;
  const left = journeysLeft(data.freeJourneys);
  const goals = data.programmes.filter((goal) => !goal.reached).length;
  if (left === 0 && goals === 0) return null;
  const detail = [left > 0 ? (left === 1 ? m.rewards.freeTitleOne : interpolate(m.rewards.freeTitle, { count: left })) : null, goals > 0 ? interpolate(m.rewards.rowGoals, { count: goals }) : null]
    .filter(Boolean)
    .join(' · ');
  return <LinkCard icon="gift" title={m.rewards.title} detail={detail} onPress={() => router.push('/driving/rewards')} />;
}

/** Nothing to have and nothing to win: no need to know about it. */
const isEmpty = (credit: RideCredit) =>
  credit.balance.amountMinor === 0 && credit.offers.length === 0 && !credit.invitation && !credit.canEnterCode && !credit.enteredCode && credit.history.length === 0;

/** On the passenger's account, while there is an offer or something to look at. */
export function RideCreditRow() {
  const { m, language } = useI18n();
  const router = useRouter();
  const { data, refetch } = useRideCredit();
  useFresh(refetch);
  if (!data || isEmpty(data)) return null;
  return (
    <Card style={styles.row}>
      <ListRow icon="gift" label={m.credit.title} value={data.balance.amountMinor > 0 ? formatMoney(data.balance, language) : undefined} onPress={() => router.push('/riding/credit')} />
    </Card>
  );
}

export function FreeJourneysCard({ all }: { all: FreeJourneys[] }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const left = journeysLeft(all);
  if (left === 0) return null;
  const values = ({ maxPerJourney, expiresAt }: FreeJourneys) => ({ amount: formatMoney(maxPerJourney, language), day: formatDay(lastDay(expiresAt), i18n) });
  return (
    <View style={styles.free}>
      <AppText variant="heading" color={colors.tealDark}>
        {left === 1 ? m.rewards.freeTitleOne : interpolate(m.rewards.freeTitle, { count: left })}
      </AppText>
      <AppText variant="caption" color={colors.tealDark}>
        {all.length > 1 ? m.rewards.freeIntro : interpolate(left === 1 ? m.rewards.freeBodyOne : m.rewards.freeBody, values(all[0]))}
      </AppText>
      {all.length > 1
        ? all.map((one) => (
            <AppText key={one.awardId} variant="caption" color={colors.tealDark}>
              {interpolate(m.rewards.freeLine, { journeys: journeysText(one.left, m), ...values(one) })}
            </AppText>
          ))
        : null}
    </View>
  );
}

/** D07e On the commission screen: money from rewards pays it when the driver says so (Figma 105:226). */
export function RewardBalance({ wallet: { earningsBalance, commissionOwed } }: { wallet: DriverWallet }) {
  const { m, language } = useI18n();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [paid, setPaid] = useState(false);
  // Kept while it is not known whether the payment arrived, so that it is made once.
  const key = useRef<string | null>(null);
  const amount = Math.min(earningsBalance.amountMinor, commissionOwed.amountMinor);

  const pay = async () => {
    if (busy) return;
    setBusy(true);
    setError(null);
    key.current ??= Crypto.randomUUID();
    try {
      queryClient.setQueryData(earningsKeys.wallet, await earningsApi.payFromEarnings(key.current));
      key.current = null;
      setPaid(true);
      moneyChanged();
    } catch (cause) {
      if (!outcomeUnknown(cause)) key.current = null;
      setError(driverErrorMessage(cause, m));
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      {paid ? <Notice tone="success" body={m.rewards.paid} /> : null}
      {earningsBalance.amountMinor > 0 ? (
        <Card style={styles.balance}>
          <View style={styles.spread} accessible>
            <AppText variant="bodyStrong">{m.rewards.balance}</AppText>
            <AppText variant="bodyStrong">{formatMoney(earningsBalance, language)}</AppText>
          </View>
          <AppText variant="caption" color={colors.gray}>
            {amount > 0 ? m.rewards.balanceHelp : m.rewards.balanceKeep}
          </AppText>
          {amount > 0 ? <Button variant="soft" label={interpolate(m.rewards.pay, { amount: formatMoney({ ...earningsBalance, amountMinor: amount }, language) })} loading={busy} onPress={() => void pay()} /> : null}
          {error ? <Notice tone="danger" body={error} /> : null}
        </Card>
      ) : null}
    </>
  );
}

const styles = StyleSheet.create({
  row: { padding: 0, overflow: 'hidden' },
  free: { gap: spacing.xs, padding: spacing.lg, borderRadius: radius.lg, backgroundColor: colors.tealBg },
  balance: { gap: spacing.md },
  spread: { flexDirection: 'row', justifyContent: 'space-between', gap: spacing.md },
});
