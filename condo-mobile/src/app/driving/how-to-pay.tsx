import { useEffect, useEffectEvent, useState, type ReactNode } from 'react';
import { AccessibilityInfo, Alert, RefreshControl, StyleSheet, View } from 'react-native';
import * as Clipboard from 'expo-clipboard';

import { useWallet } from '@/api/earnings';
import type { PayToAccount } from '@/api/earnings-types';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { Divider, KeyValue, LoadFailed } from '@/components/trips/parts';
import { AppText, Button, Card } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney } from '@/lib/format';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh, usePull } from '@/trips/hooks';

const COPIED_MS = 3_000;

/** D07d A transfer to Condo Ride's account, which two people there confirm (Figma 82:414). The only way to pay for now. */
export default function HowToPayScreen() {
  const { m, language } = useI18n();
  const wallet = useWallet();
  useFresh(wallet.refetch);
  const pull = usePull(wallet.refetch);
  if (!wallet.data) {
    return (
      <StepScreen title={m.money.howToPay}>
        {wallet.isError ? <LoadFailed title={m.money.walletFailed} error={wallet.error} busy={wallet.isFetching} onRetry={() => void wallet.refetch()} /> : <Loading />}
      </StepScreen>
    );
  }
  const { commissionOwed, payTo } = wallet.data;
  const owes = commissionOwed.amountMinor > 0;
  const several = payTo.length > 1;
  const transfer = owes ? (several ? m.money.transferOne : m.money.transfer) : several ? m.money.transferAnyOne : m.money.transferAny;
  return (
    <StepScreen title={m.money.howToPay} refreshControl={<RefreshControl {...pull} />}>
      {wallet.isError ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      {payTo.length > 0 ? (
        <Step number={1} title={interpolate(transfer, { amount: formatMoney(commissionOwed, language) })}>
          {payTo.map((account, i) => (
            <View key={`${account.bankEn}${account.accountNumber}`} style={styles.account}>
              {i > 0 ? <Divider /> : null}
              <Account account={account} />
            </View>
          ))}
        </Step>
      ) : (
        <Step number={1} title={m.money.noAccount} body={m.money.noAccountBody} />
      )}
      <Step number={2} title={m.money.receipt} body={m.money.receiptBody} />
      <Step number={3} title={m.money.confirm} body={m.money.confirmBody} />
    </StepScreen>
  );
}

function Step({ number, title, body, children }: { number: number; title: string; body?: string; children?: ReactNode }) {
  return (
    <Card style={styles.card}>
      <AppText variant="bodyStrong" accessibilityRole="header">{`${number}  ${title}`}</AppText>
      {body ? (
        <AppText variant="caption" color={colors.gray}>
          {body}
        </AppText>
      ) : null}
      {children}
    </Card>
  );
}

function Account({ account }: { account: PayToAccount }) {
  const { m, language } = useI18n();
  const dev = useDevParams();
  const [copied, setCopied] = useState(false);
  useEffect(() => {
    if (!copied) return;
    const timer = setTimeout(() => setCopied(false), COPIED_MS);
    return () => clearTimeout(timer);
  }, [copied]);
  const copy = async () => {
    // Condo Ride's own account, not the driver's: nothing secret. Digits only, as banking apps want them.
    const done = await Clipboard.setStringAsync(account.accountNumber.replace(/\s/g, '')).catch(() => false);
    if (!done) {
      Alert.alert(m.money.copyFailed);
      return;
    }
    setCopied(true);
    AccessibilityInfo.announceForAccessibility(m.money.copied);
  };
  const press = useEffectEvent(() => void copy());
  useEffect(() => {
    if (!__DEV__ || dev.press !== 'copy') return;
    const timer = setTimeout(press, 1000);
    return () => clearTimeout(timer);
  }, [dev.press, dev.link]);
  return (
    <>
      <KeyValue label={m.money.bank} value={language === 'am' ? account.bankAm : account.bankEn} />
      <KeyValue label={m.money.accountName} value={account.accountName} />
      <KeyValue label={m.money.accountNumber} value={account.accountNumber} />
      <Button variant="soft" icon={copied ? 'tick' : undefined} label={copied ? m.money.copied : m.money.copy} onPress={() => void copy()} />
    </>
  );
}

const styles = StyleSheet.create({
  card: { gap: spacing.md },
  account: { gap: spacing.md },
});
