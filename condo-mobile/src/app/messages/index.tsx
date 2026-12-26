import { useEffect, useRef } from 'react';
import { RefreshControl, StyleSheet, View } from 'react-native';

import { markRead, useMessages } from '@/api/messages';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { MessageList } from '@/components/messages/parts';
import { LoadFailed, Overline } from '@/components/trips/parts';
import { Button, EmptyState } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { groupMessages, messageDay } from '@/messages/view';
import { spacing } from '@/theme/tokens';
import { useFresh, useInFront, useNow, usePull } from '@/trips/hooks';

/** P14d, D15 All messages, newest first (Figma 87:521, 87:769). */
export default function MessagesScreen() {
  const i18n = useI18n();
  const { m } = i18n;
  const now = useNow();
  const query = useMessages();
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  const inFront = useInFront();
  const pages = query.data?.pages ?? [];
  const messages = pages.flatMap((page) => page.items);

  // Seen once the newest ones, just read from the server, are on a screen somebody looks at.
  const newest = messages[0]?.id;
  const unread = (pages[0]?.unread ?? 0) > 0;
  const settled = inFront && !query.isFetching && !query.isError;
  const marked = useRef<string>(undefined);
  useEffect(() => {
    if (!settled || !unread || !newest || marked.current === newest) return;
    marked.current = newest;
    void markRead(newest);
  }, [settled, unread, newest]);

  return (
    <StepScreen title={m.messages.title} refreshControl={<RefreshControl {...pull} />}>
      {query.data ? (
        <>
          {query.isError ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
          {messages.length === 0 ? <EmptyState icon="bell" title={m.messages.none} body={m.messages.noneBody} /> : null}
          {groupMessages(messages).map(({ day, items }) => (
            <View key={day} style={styles.group}>
              <Overline>{messageDay(day, now, m, i18n)}</Overline>
              <MessageList messages={items} now={now} />
            </View>
          ))}
          {query.hasNextPage ? <Button variant="soft" label={m.trips.more} loading={query.isFetchingNextPage} onPress={() => void query.fetchNextPage()} /> : null}
        </>
      ) : query.isError ? (
        <LoadFailed title={m.messages.loadFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : (
        <Loading />
      )}
    </StepScreen>
  );
}

const styles = StyleSheet.create({ group: { gap: spacing.sm } });
