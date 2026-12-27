import { useEffect, useEffectEvent, useState } from 'react';
import { StyleSheet } from 'react-native';
import { useRouter } from 'expo-router';

import { ApiError } from '@/api/client';
import { myDataApi, readDeletionAgain, useAccountDeletion, type AccountDeletion } from '@/api/my-data';
import { Loading, Notice, Tips } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { LinkCard, LoadFailed } from '@/components/trips/parts';
import { AppText, Button, Card } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney } from '@/lib/format';
import { waysToFinish } from '@/my-data/open-business';
import { targets } from '@/push/targets';
import { useUnsent } from '@/running/hooks';
import { useSession } from '@/session/session';
import { closedAccount } from '@/storage/closed-account';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh } from '@/trips/hooks';

/** P20b and P20c Deleting the account (Figma 117:67, 117:129): what it means, or what has to be finished first. */
export default function DeleteAccountScreen() {
  const { m } = useI18n();
  const deletion = useAccountDeletion();
  // Coming back from cancelling a ride or paying.
  useFresh(deletion.refetch);
  if (deletion.data) return <Decide deletion={deletion.data} />;
  return (
    <StepScreen title={m.myData.delete}>
      {deletion.isError ? <LoadFailed title={m.myData.failed} error={deletion.error} busy={deletion.isFetching} onRetry={() => void deletion.refetch()} /> : <Loading />}
    </StepScreen>
  );
}

function Decide({ deletion }: { deletion: AccountDeletion }) {
  const { m, language } = useI18n();
  const router = useRouter();
  const { signOut } = useSession();
  const dev = useDevParams();
  // What a trip has not sent yet goes with the account.
  const unsent = useUnsent();
  const [deleting, setDeleting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const blocked = deletion.open.length > 0;

  const remove = async () => {
    if (deleting || blocked) return;
    setDeleting(true);
    setError(null);
    try {
      const { eraseAfter } = await myDataApi.deleteAccount();
      closedAccount.remember(eraseAfter);
      // The server has ended every session; the guards then show the welcome screen.
      await signOut();
    } catch (e) {
      // Something was booked or owed in the meantime: this screen then says what.
      if (e instanceof ApiError && e.code === 'ACCOUNT_IN_USE') await readDeletionAgain();
      else setError(driverErrorMessage(e, m));
      setDeleting(false);
    }
  };

  const press = useEffectEvent(() => void remove());
  const pressNow = __DEV__ && dev.press === 'delete';
  useEffect(() => {
    if (!pressNow) return;
    const timer = setTimeout(press, 1500);
    return () => clearTimeout(timer);
  }, [pressNow]);

  const button = <Button variant="danger" label={m.myData.delete} disabled={blocked} loading={deleting} onPress={() => void remove()} />;

  if (blocked) {
    return (
      <StepScreen title={m.myData.delete} footer={button}>
        <Notice tone="warning" title={m.myData.openTitle} body={m.myData.openBody} />
        {waysToFinish(deletion.open).map(({ code, icon, to }) => (
          <LinkCard key={code} icon={icon} title={m.myData.open[code].title} detail={m.myData.open[code].detail} onPress={() => targets.open(to)} />
        ))}
      </StepScreen>
    );
  }

  return (
    <StepScreen
      title={m.myData.delete}
      error={error}
      footer={
        <>
          {button}
          <Button variant="soft" label={m.myData.keep} disabled={deleting} onPress={() => (router.canGoBack() ? router.back() : router.replace('/my-data'))} />
        </>
      }>
      <Card style={styles.card}>
        <AppText variant="bodyStrong">{m.myData.happens}</AppText>
        <Tips items={[m.myData.happensOut, interpolate(m.myData.happensDays, { days: deletion.daysToChangeMind }), m.myData.happensThen]} />
      </Card>
      <Card style={styles.card}>
        <AppText variant="bodyStrong">{m.myData.keepTitle}</AppText>
        <AppText variant="caption" color={colors.gray}>
          {m.myData.keepBody}
        </AppText>
      </Card>
      {deletion.creditLost.amountMinor > 0 ? (
        <Notice tone="warning" title={interpolate(m.myData.creditTitle, { amount: formatMoney(deletion.creditLost, language) })} body={m.myData.creditBody} />
      ) : null}
      {unsent > 0 ? <Notice tone="warning" title={m.run.signOutTitle} body={unsent === 1 ? m.run.signOutOne : interpolate(m.run.signOutMany, { count: unsent })} /> : null}
    </StepScreen>
  );
}

const styles = StyleSheet.create({
  card: { gap: spacing.sm },
});
