/** Pieces of the earnings and commission screens (Figma D07a–D07d, D06a, D02c). */
import { Pressable, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import { useWallet } from '@/api/earnings';
import type { CashEligibility, DriverWallet } from '@/api/earnings-types';
import { Notice } from '@/components/driver/parts';
import { AppText, Card, Icon } from '@/components/ui';
import { limitsOf, standingOf, type Limit } from '@/earnings/standing';
import { limitText, whenText } from '@/earnings/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney } from '@/lib/format';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';

export function Segments<T extends string>({ items, selected, onSelect }: { items: { key: T; label: string }[]; selected: T; onSelect: (key: T) => void }) {
  return (
    <View style={styles.segments} accessibilityRole="tablist">
      {items.map(({ key, label }) => (
        <Pressable
          key={key}
          accessibilityRole="tab"
          accessibilityState={{ selected: key === selected }}
          onPress={() => onSelect(key)}
          style={[styles.segment, key === selected && styles.segmentOn]}>
          <AppText variant="captionStrong" align="center" color={key === selected ? colors.dark : colors.gray}>
            {label}
          </AppText>
        </Pressable>
      ))}
    </View>
  );
}

export function Tile({ value, label }: { value: string; label: string }) {
  return (
    <View style={styles.tile} accessible accessibilityLabel={`${label}: ${value}`}>
      <AppText variant="heading" color={colors.teal} align="center">
        {value}
      </AppText>
      <AppText variant="micro" color={colors.gray} align="center">
        {label}
      </AppText>
    </View>
  );
}

const LEVEL = { fine: colors.teal, near: colors.amber, full: colors.danger } as const;

function LimitBar({ label, value, limit }: { label: string; value: string; limit: Limit }) {
  return (
    <View style={styles.limit} accessible accessibilityLabel={`${label}: ${value}`}>
      <View style={styles.spread}>
        <AppText variant="caption" color={colors.gray}>
          {label}
        </AppText>
        <AppText variant="captionStrong" align="right" style={styles.shrink}>
          {value}
        </AppText>
      </View>
      <View style={styles.track}>
        <View style={[styles.fill, { width: `${limit.share * 100}%`, backgroundColor: LEVEL[limit.level] }]} />
      </View>
    </View>
  );
}

/** Both limits: reaching either one stops new cash bookings. */
export function Limits({ eligibility: e }: { eligibility: CashEligibility }) {
  const { m, language } = useI18n();
  const [rides, amount] = limitsOf(e);
  return (
    <>
      <LimitBar label={m.money.unpaidTrips} value={interpolate(m.money.ofLimit, { used: e.unsettledRides, max: e.maxRides })} limit={rides} />
      <LimitBar
        label={m.money.amount}
        value={interpolate(m.money.ofLimit, { used: formatMoney(e.outstanding, language), max: formatMoney(e.maxOutstanding, language) })}
        limit={amount}
      />
    </>
  );
}

/** On D07: what the standing means. Nothing while all is well. */
export function StandingNotice({ eligibility: e }: { eligibility: CashEligibility }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  switch (standingOf(e)) {
    case 'paused':
      return <Notice tone="danger" title={m.money.pausedTitle} body={m.money.pausedBody} />;
    case 'allowed':
      return <Notice title={interpolate(m.money.allowedTitle, { time: whenText(e.overrideUntil!, i18n) })} body={m.money.allowedBody} />;
    case 'near':
      return <Notice tone="warning" title={m.money.nearTitle} body={limitText(e, m.money.nearBody, language)} />;
    case 'fine':
      return null;
  }
}

/** The way from Earnings to the commission. */
export function CommissionCard({ wallet }: { wallet: DriverWallet }) {
  const { m, language } = useI18n();
  const router = useRouter();
  const e = wallet.cashEligibility;
  const standing = standingOf(e);
  const owes = wallet.commissionOwed.amountMinor > 0;
  const amount = owes ? formatMoney(wallet.commissionOwed, language) : m.money.nothingToPay;
  const detail =
    standing === 'paused'
      ? m.money.pausedShort
      : owes
        ? interpolate(m.money.standing, { rides: e.unsettledRides, maxRides: e.maxRides, amount: formatMoney(e.maxOutstanding, language) })
        : wallet.prepaidBalance.amountMinor > 0
          ? `${m.money.prepaid}: ${formatMoney(wallet.prepaidBalance, language)}`
          : null;
  const color = { paused: colors.danger, near: colors.amberDark, allowed: colors.gray, fine: colors.gray }[standing];
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={[m.money.toPay, amount, detail].filter(Boolean).join('. ')}
      onPress={() => router.push('/driving/commission')}>
      <Card style={styles.commission}>
        <View style={styles.flex}>
          <AppText variant="caption" color={colors.gray}>
            {m.money.toPay}
          </AppText>
          <AppText variant="title">{amount}</AppText>
          {detail ? (
            <AppText variant="caption" color={color}>
              {detail}
            </AppText>
          ) : null}
        </View>
        <Icon name="chevronRight" size={16} color={colors.gray} />
      </Card>
    </Pressable>
  );
}

/** On Today: paused, or close to it (Figma D02c). Silent while the wallet cannot be read. */
export function CashNotice() {
  const { m, language } = useI18n();
  const router = useRouter();
  const { data } = useWallet();
  if (!data) return null;
  const standing = standingOf(data.cashEligibility);
  const amount = formatMoney(data.commissionOwed, language);
  if (standing === 'near') {
    const text = interpolate(m.money.todayNear, { amount });
    return (
      <Pressable accessibilityRole="button" accessibilityLabel={text} onPress={() => router.push('/driving/commission')} style={[styles.small, styles.near]}>
        <AppText variant="caption" color={colors.amberDark} style={styles.flex}>
          {text}
        </AppText>
        <Icon name="chevronRight" size={14} color={colors.amberDark} />
      </Pressable>
    );
  }
  if (standing !== 'paused') return null;
  const body = interpolate(m.money.todayPaused, { amount });
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={`${m.money.pausedTitle}. ${body} ${m.money.howToPay}`}
      onPress={() => router.push('/driving/how-to-pay')}
      style={styles.paused}>
      <AppText variant="captionStrong" color={colors.danger}>
        {m.money.pausedTitle}
      </AppText>
      <AppText variant="caption" color={colors.danger}>
        {body}
      </AppText>
      <View style={styles.link}>
        <AppText variant="captionStrong" color={colors.danger}>
          {m.money.howToPay}
        </AppText>
        <Icon name="chevronRight" size={12} color={colors.danger} />
      </View>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  shrink: { flexShrink: 1 },
  segments: { flexDirection: 'row', padding: spacing.xs, borderRadius: radius.md, backgroundColor: colors.line },
  segment: { flex: 1, minHeight: touchTarget - spacing.sm, alignItems: 'center', justifyContent: 'center', borderRadius: radius.sm, paddingHorizontal: spacing.xs },
  segmentOn: { backgroundColor: colors.white },
  tile: {
    flex: 1,
    paddingVertical: spacing.sm,
    paddingHorizontal: spacing.xs,
    borderRadius: radius.md,
    borderWidth: 1,
    borderColor: colors.line,
    backgroundColor: colors.white,
  },
  limit: { gap: spacing.xs + spacing.xxs },
  spread: { flexDirection: 'row', justifyContent: 'space-between', gap: spacing.md },
  track: { height: 8, borderRadius: 4, backgroundColor: colors.line, overflow: 'hidden' },
  fill: { height: 8, borderRadius: 4 },
  commission: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  small: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm, minHeight: touchTarget, padding: spacing.md, borderRadius: radius.md },
  near: { backgroundColor: colors.amberLight },
  paused: { gap: spacing.xs, padding: spacing.lg, borderRadius: radius.lg, backgroundColor: colors.dangerLight },
  link: { flexDirection: 'row', alignItems: 'center', gap: spacing.xs, marginTop: spacing.xxs },
});
