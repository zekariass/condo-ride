import { useState } from 'react';
import { RefreshControl, StyleSheet, View } from 'react-native';

import type { MessageSettings } from '@/api/message-types';
import { changeSetting, useMessageSettings } from '@/api/messages';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { PushNotice } from '@/components/messages/parts';
import { Divider, LoadFailed, SwitchRow } from '@/components/trips/parts';
import { AppText, Card } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { useSession } from '@/session/session';
import { colors, spacing } from '@/theme/tokens';
import { useFresh, usePull } from '@/trips/hooks';

type Name = keyof MessageSettings;

/** P15a What is sent to the phone (Figma 87:611). */
export default function MessageSettingsScreen() {
  const { m } = useI18n();
  const { session } = useSession();
  const query = useMessageSettings();
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  const [busy, setBusy] = useState<Name | null>(null);
  const [failed, setFailed] = useState(false);
  const rows: { name: Name; title: string; detail: string }[] = [
    { name: 'routeAlerts', title: m.messages.routeAlerts, detail: m.messages.routeAlertsHelp },
    { name: 'reminders', title: m.messages.reminders, detail: m.messages.remindersHelp },
    { name: 'news', title: m.messages.news, detail: m.messages.newsHelp },
  ];
  const change = async (name: Name, on: boolean) => {
    setBusy(name);
    setFailed(false);
    try {
      await changeSetting(name, on);
    } catch {
      setFailed(true);
    } finally {
      setBusy(null);
    }
  };
  const settings = query.data;
  return (
    <StepScreen title={m.messages.settings} refreshControl={<RefreshControl {...pull} />}>
      <PushNotice driving={session.status === 'signedIn' && session.mode === 'driver'} />
      {settings ? (
        <>
          {query.isError ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
          {failed ? <Notice tone="danger" body={m.messages.settingFailed} /> : null}
          <Card style={styles.card}>
            {rows.map(({ name, title, detail }, i) => (
              <View key={name} style={styles.row}>
                {i > 0 ? <Divider /> : null}
                <SwitchRow title={title} detail={detail} value={settings[name]} disabled={busy !== null} onChange={(on) => void change(name, on)} />
              </View>
            ))}
          </Card>
          <AppText variant="caption" color={colors.gray}>
            {m.messages.always}
          </AppText>
        </>
      ) : query.isError ? (
        <LoadFailed title={m.messages.settingsFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : (
        <Loading />
      )}
    </StepScreen>
  );
}

const styles = StyleSheet.create({
  card: { gap: spacing.md },
  row: { gap: spacing.md },
});
