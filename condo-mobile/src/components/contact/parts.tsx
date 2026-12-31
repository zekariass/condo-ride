/** Ways to reach the other person of a booking (Figma P09, P13f, D04, D05, D17). */
import { useState } from 'react';
import { Linking, Pressable, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import { useContact, useRideContacts, type Contact } from '@/api/contacts';
import { useUserId } from '@/api/bookings';
import { LinkCard } from '@/components/trips/parts';
import { AppText, Icon, type IconName } from '@/components/ui';
import { callOf, type Call } from '@/contact/call';
import { savedNumbers } from '@/contact/saved-numbers';
import { interpolate, useI18n } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { formatTime } from '@/lib/format';
import { formatE164 } from '@/lib/phone';
import { serverNow } from '@/running/clock';
import { colors, radius, spacing } from '@/theme/tokens';
import { useNow } from '@/trips/hooks';

export function newText(unread: number, m: Messages): string {
  return unread === 1 ? m.contact.newOne : interpolate(m.contact.newMany, { count: unread });
}

/** The number on this phone counts only while the server cannot be asked. */
export function useCall(bookingId: string, contact: Contact | undefined, failed: boolean): Call | null {
  const userId = useUserId();
  // Moves on by itself when the time to call has come or is over.
  useNow();
  const now = serverNow();
  return callOf(contact, failed && userId ? savedNumbers.of(userId, bookingId, now) : null, now);
}

/** The phone's own dialler. A tablet may have none: then it says the number. */
function useDial(): { dial: (phone: string) => void; failed: string | null } {
  const { m } = useI18n();
  const [failed, setFailed] = useState<string | null>(null);
  return {
    dial: (phone) => void Linking.openURL(`tel:${phone}`).then(() => setFailed(null), () => setFailed(interpolate(m.contact.callFailed, { number: formatE164(phone) }))),
    failed,
  };
}

function CallFailed({ text }: { text: string | null }) {
  return text ? (
    <AppText variant="caption" color={colors.danger} selectable accessibilityRole="alert" accessibilityLiveRegion="polite">
      {text}
    </AppText>
  ) : null;
}

export function RoundButton({ icon, label, size = 44, dot, onPress }: { icon: IconName; label: string; size?: number; dot?: boolean; onPress: () => void }) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={label}
      hitSlop={Math.max(0, (44 - size) / 2)}
      onPress={onPress}
      style={({ pressed }) => [styles.round, { width: size, height: size, borderRadius: size / 2 }, pressed && styles.pressed]}>
      <Icon name={icon} size={size < 40 ? 16 : 20} color={colors.teal} />
      {dot ? <View style={styles.dot} /> : null}
    </Pressable>
  );
}

/** Nothing while they cannot call. */
export function CallButton({ call, name, size }: { call: Call | null; name: string; size?: number }) {
  const { m } = useI18n();
  const { dial, failed } = useDial();
  if (!call || !('phone' in call)) return null;
  return (
    <View style={styles.call}>
      <RoundButton icon="phone" size={size} label={interpolate(m.contact.callName, { name })} onPress={() => dial(call.phone)} />
      <CallFailed text={failed} />
    </View>
  );
}

/** Beside the driver on the passenger's trip. */
export function ReachDriver({ bookingId, name }: { bookingId: string; name: string }) {
  const { m } = useI18n();
  const router = useRouter();
  const { data, isError } = useContact(bookingId);
  const call = useCall(bookingId, data, isError);
  const chat = data && (data.canWrite || data.last);
  if (!chat && !(call && 'phone' in call)) return null;
  const label = interpolate(m.contact.chatWith, { name });
  return (
    <View style={styles.reach}>
      {chat ? <RoundButton icon="chat" dot={data.unread > 0} label={data.unread > 0 ? `${label}. ${newText(data.unread, m)}` : label} onPress={() => router.push({ pathname: '/chat/[id]', params: { id: bookingId } })} /> : null}
      <CallButton call={call} name={name} />
    </View>
  );
}

/** On the booking, as two buttons with words. */
export function ReachCards({ bookingId, name }: { bookingId: string; name: string }) {
  const i18n = useI18n();
  const { m } = i18n;
  const router = useRouter();
  const { data, isError } = useContact(bookingId);
  const call = useCall(bookingId, data, isError);
  const { dial, failed } = useDial();
  const chat = data && (data.canWrite || data.last);
  if (!chat && !call) return null;
  const phone = call && 'phone' in call ? call.phone : null;
  return (
    <>
      <View style={styles.cards}>
        {chat ? (
          <ReachCard
            icon="chat"
            title={interpolate(m.contact.chatWith, { name })}
            detail={data.unread > 0 ? newText(data.unread, m) : data.canWrite ? undefined : m.contact.over}
            fresh={data.unread > 0}
            onPress={() => router.push({ pathname: '/chat/[id]', params: { id: bookingId } })}
          />
        ) : null}
        {call ? (
          <ReachCard icon="phone" title={phone ? interpolate(m.contact.callName, { name }) : m.contact.call} detail={'from' in call ? interpolate(m.contact.callFrom, { time: formatTime(call.from, i18n) }) : undefined} onPress={phone ? () => dial(phone) : undefined} />
        ) : null}
      </View>
      <CallFailed text={failed} />
    </>
  );
}

/** Without `onPress` it is not time yet. */
function ReachCard({ icon, title, detail, fresh, onPress }: { icon: IconName; title: string; detail?: string; fresh?: boolean; onPress?: () => void }) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={detail ? `${title}. ${detail}` : title}
      accessibilityState={{ disabled: !onPress }}
      disabled={!onPress}
      onPress={onPress}
      style={({ pressed }) => [styles.card, !onPress && styles.later, pressed && styles.pressed]}>
      <Icon name={icon} size={20} color={colors.teal} />
      <View style={styles.flex}>
        <AppText variant="captionStrong">{title}</AppText>
        {detail ? (
          <AppText variant="small" color={fresh ? colors.teal : colors.gray}>
            {detail}
          </AppText>
        ) : null}
      </View>
    </Pressable>
  );
}

const unreadOf = (contacts: Contact[] | undefined) => (contacts ?? []).reduce((sum, contact) => sum + contact.unread, 0);

/** For the driver: the chats of a trip. */
export function ChatsButton({ rideId }: { rideId: string }) {
  const { m } = useI18n();
  const router = useRouter();
  const unread = unreadOf(useRideContacts(rideId).data);
  return <RoundButton icon="chat" dot={unread > 0} label={unread > 0 ? `${m.contact.chats}. ${newText(unread, m)}` : m.contact.chats} onPress={() => router.push({ pathname: '/driving/chats/[id]', params: { id: rideId } })} />;
}

/** The same on the page of a trip, also after it. Nothing when nobody has a seat. */
export function ChatsCard({ rideId }: { rideId: string }) {
  const { m } = useI18n();
  const router = useRouter();
  const { data } = useRideContacts(rideId);
  if (!data || data.length === 0) return null;
  const unread = unreadOf(data);
  return <LinkCard icon="chat" title={m.contact.chats} detail={unread > 0 ? newText(unread, m) : undefined} onPress={() => router.push({ pathname: '/driving/chats/[id]', params: { id: rideId } })} />;
}

/** Beside a passenger while driving: only calling, because nobody writes at the wheel. */
export function CallRider({ rideId, bookingId, name }: { rideId: string; bookingId: string; name: string }) {
  const { data, isError } = useRideContacts(rideId);
  const call = useCall(bookingId, data?.find((contact) => contact.bookingId === bookingId), isError && !data);
  return <CallButton call={call} name={name} size={36} />;
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  pressed: { opacity: 0.7 },
  round: { alignItems: 'center', justifyContent: 'center', backgroundColor: colors.tealBg },
  dot: { position: 'absolute', top: 1, right: 1, width: 12, height: 12, borderRadius: 6, borderWidth: 2, borderColor: colors.white, backgroundColor: colors.danger },
  call: { alignItems: 'flex-end', gap: spacing.xs, flexShrink: 1 },
  reach: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, flexShrink: 0 },
  cards: { flexDirection: 'row', gap: 10 },
  card: { flex: 1, flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: 54, paddingHorizontal: spacing.md, paddingVertical: spacing.sm, borderRadius: radius.button, borderWidth: 1, borderColor: colors.line, backgroundColor: colors.white },
  later: { opacity: 0.55 },
});
