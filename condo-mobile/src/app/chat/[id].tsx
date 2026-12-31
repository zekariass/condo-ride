import { useEffect, useEffectEvent, useRef, useState } from 'react';
import { ActivityIndicator, Pressable, RefreshControl, ScrollView, StyleSheet, TextInput, View } from 'react-native';
import * as Crypto from 'expo-crypto';
import { useLocalSearchParams, useRouter } from 'expo-router';

import { chatRead, contactApi, MAX_CHAT_TEXT, messageSent, useChat, type Chat } from '@/api/contacts';
import { queryClient } from '@/api/queries';
import { CallButton, useCall } from '@/components/contact/parts';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { LoadFailed } from '@/components/trips/parts';
import { AppText, Button, Card, EmptyState, Icon } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatTime, isoDateInAddis } from '@/lib/format';
import { groupMessages, messageDay } from '@/messages/view';
import { notFound, sendOnce, type Attempt } from '@/support/help';
import { colors, fontFamily, radius, spacing, touchTarget, typography } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh, useInFront, useNow, usePull } from '@/trips/hooks';
import { dayText, nameOf } from '@/trips/texts';

/** P21 Passenger and driver of a booking write to each other (Figma 139:2), and P21a after the ride (139:53). */
export default function ChatScreen() {
  const { m } = useI18n();
  const { id } = useLocalSearchParams<{ id: string }>();
  const { link } = useDevParams();
  const inFront = useInFront();
  const query = useChat(id, inFront);
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  const missing = notFound(query.error);
  if (query.data && !missing) return <Conversation key={`${id}${link ?? ''}`} chat={query.data} updatedAt={query.dataUpdatedAt} stale={query.isError} inFront={inFront} refreshControl={<RefreshControl {...pull} />} />;
  return (
    <StepScreen title={m.contact.chat}>
      {missing ? (
        <EmptyState icon="chat" title={m.contact.missing} body={m.contact.missingBody} />
      ) : query.isError ? (
        <LoadFailed title={m.contact.failed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : (
        <Loading />
      )}
    </StepScreen>
  );
}

function Conversation({ chat, updatedAt, stale, inFront, refreshControl }: {
  chat: Chat;
  updatedAt: number;
  stale: boolean;
  inFront: boolean;
  refreshControl: React.ComponentProps<typeof StepScreen>['refreshControl'];
}) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const now = useNow();
  const { contact, trip, messages } = chat;
  const { bookingId, rideId, role, canWrite, unread } = contact;
  const name = contact.firstName ?? (role === 'DRIVER' ? m.contact.driver : m.contact.passenger);
  const call = useCall(bookingId, contact, false);

  // What is on the screen has been read. Tried again with every answer until the server has heard it.
  const newest = messages.findLast((message) => !message.mine)?.at;
  useEffect(() => {
    if (!inFront || unread === 0 || !newest) return;
    contactApi.read(bookingId, newest).then(
      () => chatRead(bookingId),
      () => undefined,
    );
  }, [bookingId, inFront, newest, unread, updatedAt]);

  const about = role === 'DRIVER' ? { booking: bookingId } : { ride: rideId };
  const help = () => router.push({ pathname: '/help', params: about });
  const days = groupMessages(messages.map((message) => ({ ...message, createdAt: message.at })));
  return (
    <StepScreen
      title={name}
      subtitle={`${nameOf({ nameEn: trip.fromEn, nameAm: trip.fromAm }, language)} → ${nameOf({ nameEn: trip.toEn, nameAm: trip.toAm }, language)} · ${dayText(isoDateInAddis(trip.pickupAt), now, m, i18n)} ${formatTime(trip.pickupAt, i18n)}`}
      aside={<CallButton call={call} name={name} />}
      refreshControl={refreshControl}
      endOn={messages.length}
      footer={canWrite ? <Write bookingId={bookingId} name={name} /> : undefined}
      aboveFooter={canWrite ? <Quick bookingId={bookingId} /> : undefined}>
      {stale ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      {messages.length === 0 && canWrite ? <Notice icon="chat" body={`${m.contact.start} ${m.contact.startReport}`} /> : null}
      {days.map(({ day, items }) => (
        <View key={day} style={styles.day}>
          <AppText variant="caption" color={colors.gray}>
            {messageDay(day, now, m, i18n)}
          </AppText>
          {items.map(({ id, mine, text, at, read }) => {
            const time = formatTime(at, i18n);
            const under = mine ? (read ? `${time} · ${m.contact.read}` : time) : `${name} · ${time}`;
            return (
              <View key={id} style={mine ? styles.mine : styles.theirs} accessible accessibilityLabel={`${mine ? m.contact.you : name}, ${time}: ${text}${mine && read ? `. ${m.contact.read}` : ''}`}>
                <View style={[styles.bubble, mine ? styles.bubbleMine : styles.bubbleTheirs]}>
                  <AppText variant="body" color={mine ? colors.onTeal : colors.dark}>
                    {text}
                  </AppText>
                </View>
                <AppText variant="caption" color={colors.gray}>
                  {under}
                </AppText>
              </View>
            );
          })}
        </View>
      ))}
      {canWrite ? (
        messages.length > 0 ? (
          <Pressable accessibilityRole="button" hitSlop={10} onPress={help} style={({ pressed }) => [styles.report, pressed && styles.pressed]}>
            <AppText variant="captionStrong" color={colors.gray}>
              {m.contact.report}
            </AppText>
          </Pressable>
        ) : null
      ) : (
        <>
          <Card style={styles.over}>
            <AppText variant="labelStrong">{m.contact.over}</AppText>
            <AppText variant="caption" color={colors.gray}>
              {role === 'DRIVER' ? m.contact.overBody : m.contact.overBodyDriver}
            </AppText>
          </Card>
          <Button variant="white" label={m.support.getHelp} onPress={help} />
        </>
      )}
    </StepScreen>
  );
}

/** The same words go again with the same key, and arrive once. */
function useSend(bookingId: string) {
  const { m } = useI18n();
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const attempt = useRef<Attempt<unknown> | null>(null);
  const send = async (text: string): Promise<boolean> => {
    if (sending || !text.trim()) return false;
    setSending(true);
    setError(null);
    const outcome = await sendOnce({ text: text.trim() }, attempt.current, { newKey: () => Crypto.randomUUID(), send: ({ key, body }) => contactApi.write(bookingId, body.text, key) });
    setSending(false);
    if (outcome.result === 'sent') {
      attempt.current = null;
      await messageSent(bookingId, outcome.answer);
      return true;
    }
    attempt.current = outcome.attempt;
    setError(outcome.attempt ? m.contact.unknown : driverErrorMessage(outcome.error, m));
    // It may be over by now, which the screen then says.
    if (!outcome.attempt) void queryClient.invalidateQueries({ queryKey: ['contact'] });
    return false;
  };
  return { send, sending, error };
}

function SendError({ text }: { text: string | null }) {
  return text ? (
    <AppText variant="caption" color={colors.danger} accessibilityRole="alert" accessibilityLiveRegion="polite">
      {text}
    </AppText>
  ) : null;
}

/** One tap: for somebody on foot, or with cold hands. */
function Quick({ bookingId }: { bookingId: string }) {
  const { m } = useI18n();
  const { send, sending, error } = useSend(bookingId);
  return (
    <View style={styles.quick}>
      {error ? (
        <View style={styles.quickError}>
          <SendError text={error} />
        </View>
      ) : null}
      <ScrollView horizontal showsHorizontalScrollIndicator={false} keyboardShouldPersistTaps="handled" contentContainerStyle={styles.quickRow}>
        {Object.entries(m.contact.quick).map(([key, text]) => (
          <Pressable key={key} accessibilityRole="button" accessibilityLabel={`${m.contact.send}: ${text}`} disabled={sending} onPress={() => void send(text)} style={({ pressed }) => [styles.chip, (pressed || sending) && styles.pressed]}>
            <AppText variant="captionStrong" color={colors.teal}>
              {text}
            </AppText>
          </Pressable>
        ))}
      </ScrollView>
    </View>
  );
}

function Write({ bookingId, name }: { bookingId: string; name: string }) {
  const { m, language } = useI18n();
  const dev = useDevParams();
  const pressNow = __DEV__ && dev.press === 'send';
  const [text, setText] = useState(pressNow ? m.contact.quick.where : '');
  const { send, sending, error } = useSend(bookingId);
  const ready = !!text.trim() && !sending;
  const submit = async () => {
    if (await send(text)) setText('');
  };

  const press = useEffectEvent(() => void submit());
  useEffect(() => {
    if (!pressNow) return;
    const timer = setTimeout(press, 1500);
    return () => clearTimeout(timer);
  }, [pressNow]);

  const label = interpolate(m.contact.writeTo, { name });
  return (
    <>
      <SendError text={error} />
      <View style={styles.write}>
        <TextInput
          accessibilityLabel={label}
          placeholder={label}
          placeholderTextColor={colors.gray}
          multiline
          maxLength={MAX_CHAT_TEXT}
          editable={!sending}
          value={text}
          onChangeText={setText}
          style={[styles.input, { fontFamily: language === 'am' ? fontFamily.ethiopic : fontFamily.latin }]}
        />
        <Pressable accessibilityRole="button" accessibilityLabel={m.contact.send} accessibilityState={{ disabled: !ready, busy: sending }} disabled={!ready} onPress={() => void submit()} style={({ pressed }) => [styles.send, !ready && !sending && styles.idle, pressed && styles.pressed]}>
          {sending ? <ActivityIndicator color={colors.onTeal} /> : <Icon name="send" size={20} color={colors.onTeal} />}
        </Pressable>
      </View>
    </>
  );
}

const styles = StyleSheet.create({
  day: { gap: spacing.md },
  mine: { alignSelf: 'flex-end', alignItems: 'flex-end', maxWidth: '82%', gap: spacing.xs },
  theirs: { alignSelf: 'flex-start', alignItems: 'flex-start', maxWidth: '82%', gap: spacing.xs },
  bubble: { paddingHorizontal: spacing.lg - spacing.xxs, paddingVertical: spacing.sm + spacing.xxs, borderRadius: radius.lg },
  bubbleMine: { backgroundColor: colors.teal },
  bubbleTheirs: { backgroundColor: colors.white },
  report: { alignSelf: 'flex-start' },
  over: { gap: spacing.xs },
  quick: { gap: spacing.sm, paddingBottom: spacing.md },
  quickError: { paddingHorizontal: spacing.xl },
  quickRow: { gap: spacing.sm, paddingHorizontal: spacing.xl },
  chip: { minHeight: 36, justifyContent: 'center', paddingHorizontal: spacing.md, borderRadius: 18, borderWidth: 1, borderColor: colors.teal, backgroundColor: colors.white },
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
