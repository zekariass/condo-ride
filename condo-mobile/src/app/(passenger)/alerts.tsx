import { RefreshControl } from 'react-native';
import { useRouter } from 'expo-router';

import { useAlerts } from '@/api/alerts';
import { useNewestMessages } from '@/api/messages';
import { AlertCard, NewAlertButton } from '@/components/alerts/parts';
import { Loading, Notice } from '@/components/driver/parts';
import { MessageList, PushNotice } from '@/components/messages/parts';
import { LoadFailed } from '@/components/trips/parts';
import { AppText, Button, EmptyState, Screen } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { usePushState } from '@/push/keeper';
import { useFresh, useNow, usePull } from '@/trips/hooks';

/** P14 Route alerts and the newest messages (Figma 87:261, 87:383). */
export default function Alerts() {
  const { m } = useI18n();
  const router = useRouter();
  const now = useNow();
  const alerts = useAlerts();
  const newest = useNewestMessages();
  useFresh(alerts.refetch);
  useFresh(newest.refetch);
  const pull = usePull(() => Promise.all([alerts.refetch(), newest.refetch()]));
  const pushState = usePushState();
  const off = pushState === 'off' || pushState === 'blocked';
  const messages = newest.data?.items ?? [];
  const create = () => router.push('/riding/alert');

  return (
    <Screen title={m.tabs.alerts} action={alerts.data?.length ? <NewAlertButton onPress={create} /> : undefined} refreshControl={<RefreshControl {...pull} />}>
      <PushNotice />
      {alerts.data ? (
        <>
          {alerts.isError ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
          {alerts.data.length === 0 ? (
            <>
              <EmptyState icon="bell" title={m.alerts.noneTitle} body={m.alerts.noneBody} />
              <Button variant="secondary" label={m.alerts.create} onPress={create} />
            </>
          ) : (
            <>
              {off ? null : <Notice icon="live" body={m.alerts.intro} />}
              <AppText variant="heading" accessibilityRole="header">
                {m.alerts.yours}
              </AppText>
              {alerts.data.map((alert) => (
                <AlertCard key={alert.id} alert={alert} now={now} />
              ))}
            </>
          )}
        </>
      ) : alerts.isError ? (
        <LoadFailed title={m.alerts.loadFailed} error={alerts.error} busy={alerts.isFetching} onRetry={() => void pull.onRefresh()} />
      ) : (
        <Loading />
      )}
      {messages.length > 0 ? (
        <>
          <AppText variant="heading" accessibilityRole="header">
            {m.messages.title}
          </AppText>
          <MessageList messages={messages} now={now} withDay />
          <Button variant="ghost" label={m.messages.all} onPress={() => router.push('/messages')} />
        </>
      ) : null}
    </Screen>
  );
}
