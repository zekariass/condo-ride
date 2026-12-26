/** Pieces of the messages screens (Figma P14a, P14c, P14d, P15a, D02d, D15). */
import { Pressable, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import type { Message } from '@/api/message-types';
import { openedMessage, useNewestMessages } from '@/api/messages';
import { Divider } from '@/components/trips/parts';
import { AppText, Card, Icon, ListRow } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { destinationOf } from '@/messages/target';
import { sentText, signOf } from '@/messages/view';
import { usePushState } from '@/push/keeper';
import { push } from '@/push/push';
import { targets } from '@/push/targets';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';
import { useFresh } from '@/trips/hooks';

/** `withDay`: the messages are not under the name of their day. */
export function MessageList({ messages, now, withDay }: { messages: Message[]; now: Date; withDay?: boolean }) {
  return (
    <Card style={styles.list}>
      {messages.map((message, i) => (
        <View key={message.id}>
          {i > 0 ? <Divider /> : null}
          <MessageRow message={message} now={now} withDay={withDay} />
        </View>
      ))}
    </Card>
  );
}

function MessageRow({ message, now, withDay }: { message: Message; now: Date; withDay?: boolean }) {
  const i18n = useI18n();
  const { m } = i18n;
  const { icon, attention } = signOf(message);
  const sent = sentText(message.createdAt, now, m, i18n, withDay);
  const to = destinationOf(message.target, message.type);
  const open = () => {
    if (!message.read) openedMessage(message.id);
    if (to) targets.open(to);
  };
  return (
    <Pressable
      accessibilityRole={to ? 'button' : undefined}
      accessibilityLabel={`${message.read ? '' : `${m.messages.unread}. `}${message.title}. ${message.body}. ${sent}`}
      onPress={open}
      style={({ pressed }) => [styles.row, pressed && styles.pressed]}>
      <View style={[styles.sign, attention && styles.signAttention]}>
        <Icon name={icon} size={18} color={attention ? colors.amberDark : colors.teal} />
      </View>
      <View style={styles.text}>
        <AppText variant="bodyStrong">{message.title}</AppText>
        <AppText variant="caption" color={colors.gray} numberOfLines={withDay ? 2 : undefined}>
          {message.body}
        </AppText>
        <AppText variant="micro" color={colors.gray}>
          {sent}
        </AppText>
      </View>
      {message.read ? null : <View style={styles.dot} />}
    </Pressable>
  );
}

/** Only when this phone could receive messages and does not. */
export function PushNotice({ driving }: { driving?: boolean }) {
  const { m } = useI18n();
  const state = usePushState();
  if (state !== 'off' && state !== 'blocked') return null;
  return (
    <View style={styles.notice}>
      <AppText variant="captionStrong" color={colors.amberDark}>
        {m.messages.offTitle}
      </AppText>
      <AppText variant="caption" color={colors.amberDark}>
        {driving ? m.messages.offBodyDriver : m.messages.offBody}
      </AppText>
      <Pressable accessibilityRole="button" hitSlop={{ top: 8, bottom: 8, right: 40 }} onPress={() => void push.turnOn()} style={styles.turnOn}>
        <AppText variant="captionStrong" color={colors.teal}>
          {state === 'blocked' ? m.drive.openSettings : m.messages.turnOn}
        </AppText>
      </Pressable>
    </View>
  );
}

/** On the driver's Today. */
export function MessagesBell() {
  const { m } = useI18n();
  const router = useRouter();
  const newest = useNewestMessages();
  useFresh(newest.refetch);
  const unread = newest.data?.unread ?? 0;
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={unread > 0 ? interpolate(m.messages.openUnread, { count: unread }) : m.messages.title}
      onPress={() => router.push('/messages')}
      style={styles.bell}>
      <Icon name="bell" size={24} />
      {unread > 0 ? <View style={styles.bellDot} /> : null}
    </Pressable>
  );
}

export function MessageSettingsRow() {
  const { m } = useI18n();
  const router = useRouter();
  return (
    <Card style={styles.settings}>
      <ListRow icon="bell" label={m.messages.settings} onPress={() => router.push('/messages/settings')} />
    </Card>
  );
}

const styles = StyleSheet.create({
  list: { paddingVertical: spacing.xs },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, paddingVertical: spacing.md, minHeight: touchTarget },
  pressed: { opacity: 0.6 },
  sign: { width: 36, height: 36, borderRadius: 18, backgroundColor: colors.tealBg, alignItems: 'center', justifyContent: 'center' },
  signAttention: { backgroundColor: colors.amberLight },
  text: { flex: 1, gap: spacing.xxs },
  dot: { width: 8, height: 8, borderRadius: 4, backgroundColor: colors.teal },
  notice: { gap: spacing.xs, padding: spacing.lg, borderRadius: radius.md, backgroundColor: colors.amberLight },
  turnOn: { alignSelf: 'flex-start', paddingVertical: spacing.xs },
  bell: { width: 44, height: 44, alignItems: 'center', justifyContent: 'center' },
  bellDot: { position: 'absolute', top: 8, right: 8, width: 11, height: 11, borderRadius: 6, borderWidth: 1.5, borderColor: colors.bg, backgroundColor: colors.teal },
  settings: { padding: 0, overflow: 'hidden' },
});
