import { useState } from 'react';
import { RefreshControl, StyleSheet, View } from 'react-native';

import { useEarnings, useWallet } from '@/api/earnings';
import { useDriverRewards } from '@/api/rewards';
import type { DriverEarnings, EarningsPeriod } from '@/api/earnings-types';
import { Loading, Notice } from '@/components/driver/parts';
import { EarningsChart } from '@/components/earnings/chart';
import { CommissionCard, Segments, Tile } from '@/components/earnings/parts';
import { DriverRewardsCard } from '@/components/rewards/parts';
import { Divider, KeyValue, LoadFailed, RoundButton } from '@/components/trips/parts';
import { AppText, Card, Screen, StatusPill } from '@/components/ui';
import { changePercent, earlier, isCurrent, later, rangeOf } from '@/earnings/period';
import { less } from '@/earnings/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatDayRange, formatMoney, isoDateInAddis, monthNames, parseIsoDate } from '@/lib/format';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh, useNow, usePull } from '@/trips/hooks';
import { fullDay } from '@/trips/texts';

const PERIODS: Record<string, EarningsPeriod> = { day: 'DAY', week: 'WEEK', month: 'MONTH' };

/** D07 What the driver earned today, this week or this month, the periods before, and the commission owed (Figma 82:2). */
export default function EarningsScreen() {
  const dev = useDevParams();
  return <Earnings key={dev.link} open={dev.open} />;
}

/** `open`, in development: `month`, or `week-2` for two weeks back. */
function Earnings({ open }: { open?: string }) {
  const { m } = useI18n();
  const today = isoDateInAddis(useNow());
  const [[period, date], setShown] = useState<[EarningsPeriod, string | null]>(() => {
    const [name, back = '0'] = (open ?? 'week').split('-');
    const wanted = PERIODS[name] ?? 'WEEK';
    let start = today;
    for (let i = 0; i < Number(back); i++) start = earlier(wanted, start, today) ?? start;
    return [wanted, start === today ? null : start];
  });
  // The period of now has no date: it moves on by itself at midnight, and the server's clock decides.
  const shown = date ?? today;
  const earnings = useEarnings(period, rangeOf(period, shown).from, date);
  const wallet = useWallet();
  const rewards = useDriverRewards();
  useFresh(earnings.refetch);
  useFresh(wallet.refetch);
  useFresh(rewards.refetch);
  const pull = usePull(() => Promise.all([earnings.refetch(), wallet.refetch(), rewards.refetch()]));

  const move = (to: string | null) => to && setShown([period, isCurrent(period, to, today) ? null : to]);
  const [before, after] = [earlier(period, shown, today), later(period, shown, today)];

  return (
    <Screen title={m.driver.earningsTitle} refreshControl={<RefreshControl {...pull} />}>
      <Segments
        items={[
          { key: 'DAY', label: m.money.today },
          { key: 'WEEK', label: m.money.week },
          { key: 'MONTH', label: m.money.month },
        ]}
        selected={period}
        onSelect={(next) => setShown([next, null])}
      />
      {earnings.data && earnings.isError ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      <Card style={styles.card}>
        <View style={styles.period}>
          <RoundButton icon="chevronLeft" label={m.money.earlier} disabled={!before} onPress={() => move(before)} />
          <PeriodName period={period} date={shown} />
          <RoundButton icon="chevronRight" label={m.money.later} disabled={!after} onPress={() => move(after)} />
        </View>
        {earnings.data ? (
          <Total earnings={earnings.data} today={today} />
        ) : earnings.isError ? (
          <LoadFailed title={m.money.loadFailed} error={earnings.error} busy={earnings.isFetching} onRetry={() => void earnings.refetch()} />
        ) : (
          <Loading />
        )}
      </Card>
      {earnings.data && earnings.data.trips > 0 ? <Details earnings={earnings.data} /> : null}
      {wallet.data ? (
        <CommissionCard wallet={wallet.data} />
      ) : wallet.isError && !earnings.isError ? (
        <LoadFailed title={m.money.walletFailed} error={wallet.error} busy={wallet.isFetching} onRetry={() => void wallet.refetch()} />
      ) : null}
      <DriverRewardsCard />
    </Screen>
  );
}

function PeriodName({ period, date }: { period: EarningsPeriod; date: string }) {
  const i18n = useI18n();
  const { from, to } = rangeOf(period, date);
  const { year, month } = parseIsoDate(from);
  // The month is a Gregorian one for everybody: in the Ethiopian calendar only its first and last day say which.
  const name =
    period === 'DAY'
      ? fullDay(date, i18n)
      : period === 'MONTH' && i18n.calendar === 'gregorian'
        ? `${monthNames(i18n)[month - 1]} ${year}`
        : formatDayRange(from, to, i18n);
  return (
    <AppText variant="captionStrong" color={colors.gray} align="center" style={styles.flex} accessibilityLiveRegion="polite">
      {name}
    </AppText>
  );
}

function Total({ earnings, today }: { earnings: DriverEarnings; today: string }) {
  const { m, language } = useI18n();
  const { period, net, previousNet, days, trips } = earnings;
  const percent = changePercent(net.amountMinor, previousNet.amountMinor);
  const [more, fewer, same] = {
    DAY: [m.money.more, m.money.less, m.money.same],
    WEEK: [m.money.moreWeek, m.money.lessWeek, m.money.sameWeek],
    MONTH: [m.money.moreMonth, m.money.lessMonth, m.money.sameMonth],
  }[period];
  return (
    <>
      <View style={styles.total}>
        <AppText variant="display" accessibilityLabel={`${m.money.yours}: ${formatMoney(net, language)}`}>
          {formatMoney(net, language)}
        </AppText>
        {percent !== null ? (
          <StatusPill tone={percent > 0 ? 'success' : 'gray'} label={percent === 0 ? same : interpolate(percent > 0 ? more : fewer, { percent: Math.abs(percent) })} />
        ) : null}
      </View>
      {period === 'DAY' ? null : <EarningsChart days={days} today={today} />}
      {trips === 0 ? (
        <AppText variant="caption" color={colors.gray} align="center">
          {m.money.noTrips}
        </AppText>
      ) : null}
    </>
  );
}

function Details({ earnings: e }: { earnings: DriverEarnings }) {
  const { m, language } = useI18n();
  return (
    <>
      <View style={styles.tiles}>
        <Tile value={String(e.trips)} label={m.money.trips} />
        <Tile value={String(e.riders)} label={m.money.riders} />
        {e.seatFillPercent != null ? <Tile value={`${e.seatFillPercent}%`} label={m.money.seatFill} /> : null}
      </View>
      <Card style={styles.rows}>
        <KeyValue label={m.money.fares} value={formatMoney(e.cashFares, language)} />
        {e.digitalFares.amountMinor > 0 ? <KeyValue label={m.money.faresDigital} value={formatMoney(e.digitalFares, language)} /> : null}
        {e.pickupSurcharges?.amountMinor ? <KeyValue label={m.money.fromBlock} value={formatMoney(e.pickupSurcharges, language)} /> : null}
        <KeyValue label={m.money.commission} value={formatMoney(less(e.commission), language)} />
        <Divider />
        <KeyValue strong label={m.money.yours} value={formatMoney(e.net, language)} />
      </Card>
    </>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.lg },
  period: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
  total: { gap: spacing.sm },
  tiles: { flexDirection: 'row', gap: spacing.sm },
  rows: { gap: spacing.md },
});
