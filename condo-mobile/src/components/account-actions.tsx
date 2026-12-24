import Constants from 'expo-constants';
import { StyleSheet, View } from 'react-native';

import { Card, ListRow } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { useSession } from '@/session/session';
import { radius } from '@/theme/tokens';

/** Role switch (only for approved drivers), sign-out and version. */
export function AccountActions() {
  const { m } = useI18n();
  const { session, canDrive, switchMode, signOut } = useSession();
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
        <ListRow icon="logout" label={m.account.signOut} onPress={signOut} />
        <ListRow label={m.account.version} value={Constants.expoConfig?.version ?? '—'} />
      </View>
    </Card>
  );
}

const styles = StyleSheet.create({
  card: { padding: 0, overflow: 'hidden' },
  list: { borderRadius: radius.lg },
});
