import { useEffect, useEffectEvent } from 'react';
import { RefreshControl, Share, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import { useRideCredit, type CreditEntry, type EnteredCode, type Invitation } from '@/api/rewards';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { Divider, LoadFailed } from '@/components/trips/parts';
import { AppText, Button, Card } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatDay, formatMoney } from '@/lib/format';
import { creditAmount, creditName, lastDay, offerLimits, offerLine, pastDay } from '@/rewards/texts';
import { colors, radius, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh, useNow, usePull } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';

/** P19a Ride credit: what there is, how to get more, and where it came from (Figma 105:2). */
export default function RideCreditScreen() {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const query = useRideCredit();
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  const credit = query.data;
  if (!credit) {
    return (
      <StepScreen title={m.credit.title}>
        {query.isError ? <LoadFailed title={m.credit.failed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} /> : <Loading />}
      </StepScreen>
    );
  }
  return (
    <StepScreen title={m.credit.title} refreshControl={<RefreshControl {...pull} />}>
      {query.isError ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      <Card style={styles.card}>
        <View accessible>
          <AppText variant="caption" color={colors.gray}>
            {m.credit.yours}
          </AppText>
          <AppText variant="display">{formatMoney(credit.balance, language)}</AppText>
        </View>
        <AppText variant="caption" color={colors.gray}>
          {credit.usable ? m.credit.help : `${m.credit.help} ${m.credit.notYet}`}
        </AppText>
      </Card>
      {credit.enteredCode && !credit.enteredCode.rewarded ? <Entered code={credit.enteredCode} /> : null}
      {credit.offers.map((offer) => {
        const limits = offerLimits(offer, m, i18n);
        return (
          <Card key={offer.id} style={styles.offer}>
            <AppText variant="heading">{nameOf(offer, language)}</AppText>
            <AppText variant="body">{offerLine(offer, m, language)}</AppText>
            {limits ? (
              <AppText variant="caption" color={colors.gray}>
                {limits}
              </AppText>
            ) : null}
          </Card>
        );
      })}
      {credit.invitation ? <Invite invitation={credit.invitation} /> : null}
      {credit.canEnterCode ? <Button variant="soft" label={m.credit.haveCode} onPress={() => router.push('/riding/code')} /> : null}
      <AppText variant="heading" accessibilityRole="header">
        {m.credit.history}
      </AppText>
      {credit.history.length > 0 ? (
        <Card style={styles.list}>
          {credit.history.map((entry, i) => (
            // What was given and later expired has one id.
            <View key={`${entry.id} ${entry.type}`}>
              {i > 0 ? <Divider /> : null}
              <Entry entry={entry} />
            </View>
          ))}
        </Card>
      ) : (
        <AppText variant="caption" color={colors.gray}>
          {m.credit.empty}
        </AppText>
      )}
    </StepScreen>
  );
}

function Entered({ code }: { code: EnteredCode }) {
  const { m, language } = useI18n();
  const body = interpolate(code.rides === 1 ? m.credit.enteredBodyOne : m.credit.enteredBody, { amount: formatMoney(code.amount, language), count: code.rides, made: code.ridesMade });
  return <Notice title={m.credit.entered} body={body} icon="gift" />;
}

function Invite({ invitation }: { invitation: Invitation }) {
  const { m, language } = useI18n();
  const dev = useDevParams();
  const { code, rides, invited, rewarded } = invitation;
  const amount = formatMoney(invitation.amount, language);
  const friendAmount = formatMoney(invitation.friendAmount, language);
  // The sheet of the phone says itself when something cannot be sent.
  const send = () => void Share.share({ message: interpolate(m.credit.message, { code, amount: friendAmount }) }).catch(() => undefined);
  const press = useEffectEvent(send);
  const pressNow = __DEV__ && dev.press === 'send';
  useEffect(() => {
    if (!pressNow) return;
    const timer = setTimeout(press, 1500);
    return () => clearTimeout(timer);
  }, [pressNow]);
  return (
    <Card style={styles.card}>
      <AppText variant="heading">{m.credit.invite}</AppText>
      <AppText variant="body">{interpolate(rides === 1 ? m.credit.inviteBodyOne : m.credit.inviteBody, { amount, friendAmount, count: rides })}</AppText>
      <View style={styles.code}>
        <AppText variant="title" color={colors.teal} align="center" selectable>
          {code}
        </AppText>
      </View>
      <Button variant="secondary" icon="share" label={m.credit.send} onPress={send} />
      {invited > 0 ? (
        <AppText variant="caption" color={colors.gray}>
          {interpolate(m.credit.invited, { invited, rewarded })}
        </AppText>
      ) : null}
    </Card>
  );
}

function Entry({ entry }: { entry: CreditEntry }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const { text, more } = creditAmount(entry, language);
  const day = pastDay(entry.at, useNow(), m, i18n);
  return (
    <View style={styles.entry} accessible>
      <View style={styles.flex}>
        <AppText variant="body">{creditName(entry.type, m)}</AppText>
        <AppText variant="caption" color={colors.gray}>
          {more && entry.expiresAt ? `${day} · ${interpolate(m.rewards.until, { day: formatDay(lastDay(entry.expiresAt), i18n) })}` : day}
        </AppText>
      </View>
      <AppText variant="bodyStrong" color={more ? colors.success : colors.gray}>
        {text}
      </AppText>
    </View>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.md },
  offer: { gap: spacing.xs },
  code: { padding: spacing.lg, borderRadius: radius.md, backgroundColor: colors.tealBg },
  list: { paddingVertical: spacing.xs },
  entry: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, paddingVertical: spacing.md },
});
