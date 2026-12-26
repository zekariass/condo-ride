import { useEffect, useEffectEvent, useRef, useState } from 'react';
import { ActivityIndicator, Pressable, RefreshControl, StyleSheet, TextInput, View } from 'react-native';
import * as Crypto from 'expo-crypto';
import { useLocalSearchParams, useRouter } from 'expo-router';

import { conversationChanged, MAX_TEXT, supportApi, useConversation, type SupportConversation } from '@/api/support';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { LoadFailed } from '@/components/trips/parts';
import { AppText, Button, EmptyState, Icon } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { useI18n } from '@/i18n/i18n';
import { formatTime, isoDateInAddis } from '@/lib/format';
import { sentText } from '@/messages/view';
import { notFound, sendOnce, type Attempt } from '@/support/help';
import { colors, fontFamily, radius, spacing, touchTarget, typography } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh, useInFront, useNow, usePull } from '@/trips/hooks';
import { dayText, nameOf } from '@/trips/texts';

/** P18c One request: what was said, by the person and by Condo Ride (Figma 102:188). */
export default function ConversationScreen() {
  const { m } = useI18n();
  const router = useRouter();
  const { id } = useLocalSearchParams<{ id: string }>();
  const { link } = useDevParams();
  const query = useConversation(id, useInFront());
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  const missing = notFound(query.error);
  if (query.data && !missing) return <Conversation key={`${id}${link ?? ''}`} conversation={query.data} stale={query.isError} refreshControl={<RefreshControl {...pull} />} />;
  return (
    <StepScreen title={m.support.title}>
      {missing ? (
        <>
          <EmptyState icon="help" title={m.support.missing} body={m.support.missingBody} />
          <Button variant="secondary" label={m.support.title} onPress={() => router.replace('/help')} />
        </>
      ) : query.isError ? (
        <LoadFailed title={m.support.caseFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : (
        <Loading />
      )}
    </StepScreen>
  );
}

function Conversation({ conversation, stale, refreshControl }: { conversation: SupportConversation; stale: boolean; refreshControl: React.ComponentProps<typeof StepScreen>['refreshControl'] }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const now = useNow();
  const { supportCase: one, messages } = conversation;
  const { trip, status } = one;
  const unanswered = status === 'OPEN' && messages.every((message) => message.mine);
  return (
    <StepScreen title={m.support.topic[one.topic]} refreshControl={refreshControl} endOn={messages.length} footer={one.canReply ? <Write id={one.id} /> : undefined}>
      {stale ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      <AppText variant="caption" color={colors.gray} selectable>
        {[one.code, trip ? `${nameOf({ nameEn: trip.fromEn, nameAm: trip.fromAm }, language)} → ${nameOf({ nameEn: trip.toEn, nameAm: trip.toAm }, language)}, ${dayText(isoDateInAddis(trip.departureAt), now, m, i18n)} ${formatTime(trip.departureAt, i18n)}` : null]
          .filter(Boolean)
          .join(' · ')}
      </AppText>
      {messages.map(({ id, mine, text, at }) => {
        const sent = sentText(at, now, m, i18n, true);
        return (
          <View key={id} style={mine ? styles.mine : styles.theirs} accessible accessibilityLabel={`${mine ? m.support.you : 'Condo Ride'}, ${sent}: ${text}`}>
            <View style={[styles.bubble, mine ? styles.bubbleMine : styles.bubbleTheirs]}>
              <AppText variant="body" color={mine ? colors.onTeal : colors.dark}>
                {text}
              </AppText>
            </View>
            <AppText variant="caption" color={colors.gray}>
              {mine ? sent : `Condo Ride · ${sent}`}
            </AppText>
          </View>
        );
      })}
      {unanswered ? <Notice icon="tick" body={m.support.received} /> : null}
      {status === 'CLOSED' ? <Notice icon="info" title={m.support.closedTitle} body={one.canReply ? m.support.closedReply : m.support.closedOver} /> : null}
      {one.canReply ? null : <Button variant="soft" label={m.support.newOne} onPress={() => router.dismissTo('/help')} />}
    </StepScreen>
  );
}

function Write({ id }: { id: string }) {
  const { m, language } = useI18n();
  const dev = useDevParams();
  const pressNow = __DEV__ && dev.press === 'send';
  const [text, setText] = useState(pressNow ? m.support.example.OTHER : '');
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const attempt = useRef<Attempt<unknown> | null>(null);
  const ready = !!text.trim() && !sending;

  const send = async () => {
    if (!ready) return;
    setSending(true);
    setError(null);
    const outcome = await sendOnce({ id, text: text.trim() }, attempt.current, { newKey: () => Crypto.randomUUID(), send: ({ key, body }) => supportApi.write(body.id, body.text, key) });
    setSending(false);
    if (outcome.result === 'sent') {
      attempt.current = null;
      setText('');
      return conversationChanged(outcome.conversation);
    }
    attempt.current = outcome.attempt;
    setError(outcome.attempt ? m.support.unknown : driverErrorMessage(outcome.error, m));
  };

  const press = useEffectEvent(() => void send());
  useEffect(() => {
    if (!pressNow) return;
    const timer = setTimeout(press, 1500);
    return () => clearTimeout(timer);
  }, [pressNow]);

  return (
    <>
      {error ? (
        <AppText variant="caption" color={colors.danger} accessibilityRole="alert" accessibilityLiveRegion="polite">
          {error}
        </AppText>
      ) : null}
      <View style={styles.write}>
        <TextInput
          accessibilityLabel={m.support.write}
          placeholder={m.support.write}
          placeholderTextColor={colors.gray}
          multiline
          maxLength={MAX_TEXT}
          editable={!sending}
          value={text}
          onChangeText={setText}
          style={[styles.input, { fontFamily: language === 'am' ? fontFamily.ethiopic : fontFamily.latin }]}
        />
        <Pressable accessibilityRole="button" accessibilityLabel={m.support.send} accessibilityState={{ disabled: !ready, busy: sending }} disabled={!ready} onPress={() => void send()} style={({ pressed }) => [styles.send, !ready && !sending && styles.idle, pressed && styles.pressed]}>
          {sending ? <ActivityIndicator color={colors.onTeal} /> : <Icon name="send" size={20} color={colors.onTeal} />}
        </Pressable>
      </View>
    </>
  );
}

const styles = StyleSheet.create({
  mine: { alignSelf: 'flex-end', alignItems: 'flex-end', maxWidth: '82%', gap: spacing.xs },
  theirs: { alignSelf: 'flex-start', alignItems: 'flex-start', maxWidth: '82%', gap: spacing.xs },
  bubble: { paddingHorizontal: spacing.lg - spacing.xxs, paddingVertical: spacing.sm + spacing.xxs, borderRadius: radius.lg },
  bubbleMine: { backgroundColor: colors.teal },
  bubbleTheirs: { backgroundColor: colors.white },
  write: { flexDirection: 'row', alignItems: 'flex-end', gap: spacing.sm },
  input: {
    flex: 1,
    minHeight: touchTarget,
    maxHeight: 130,
    borderWidth: 1.5,
    borderColor: colors.line,
    borderRadius: radius.xl,
    backgroundColor: colors.white,
    paddingHorizontal: spacing.lg,
    paddingTop: spacing.md,
    paddingBottom: spacing.md,
    fontSize: typography.body.fontSize,
    color: colors.dark,
  },
  send: { width: touchTarget, height: touchTarget, borderRadius: touchTarget / 2, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.teal },
  idle: { opacity: 0.45 },
  pressed: { opacity: 0.7 },
});
