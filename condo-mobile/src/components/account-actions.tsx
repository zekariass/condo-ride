import { useState } from 'react';
import { useRouter } from 'expo-router';
import Constants from 'expo-constants';
import { StyleSheet, View } from 'react-native';

import { LegalRows } from '@/components/legal-links';
import { Sheet } from '@/components/trips/parts';
import { AppText, Button, Card, ListRow } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { useUnsent } from '@/running/hooks';
import { useDevParams } from '@/trips/dev-params';
import { useSession } from '@/session/session';
import { radius } from '@/theme/tokens';

/** Role switch (only for approved drivers), one's own data, sign-out and version. */
export function AccountActions() {
  const { m } = useI18n();
  const router = useRouter();
  const { session, canDrive, switchMode, signOut } = useSession();
  // Signing out removes what a trip has not sent yet, for example recorded cash: say so first.
  const unsent = useUnsent();
  const [warning, setWarning] = useState(useDevParams().open === 'signout');
  const driving = session.status === 'signedIn' && session.mode === 'driver';

  return (
    <Card style={styles.card}>
      <View style={styles.list}>
        {canDrive ? (
          driving ? (
            <ListRow icon="person" label={m.account.switchToPassenger} onPress={() => switchMode('passenger')} />
          ) : (
            <ListRow icon="car" label={m.account.switchToDriver} onPress={() => switchMode('driver')} />
          )
        ) : null}
        <ListRow icon="file" label={m.myData.title} onPress={() => router.push('/my-data')} />
        <ListRow icon="logout" label={m.account.signOut} onPress={() => (unsent > 0 ? setWarning(true) : void signOut())} />
        <LegalRows />
        <ListRow label={m.account.version} value={Constants.expoConfig?.version ?? '—'} />
      </View>
      {warning && unsent > 0 ? (
        <Sheet
          title={m.run.signOutTitle}
          onClose={() => setWarning(false)}
          footer={
            <>
              <Button variant="secondary" label={m.run.staySignedIn} onPress={() => setWarning(false)} />
              <Button variant="dangerOutline" label={m.run.signOutAnyway} onPress={() => void signOut()} />
            </>
          }>
          <AppText variant="body">{unsent === 1 ? m.run.signOutOne : interpolate(m.run.signOutMany, { count: unsent })}</AppText>
        </Sheet>
      ) : null}
    </Card>
  );
}

const styles = StyleSheet.create({
  card: { padding: 0, overflow: 'hidden' },
  list: { borderRadius: radius.lg },
});
