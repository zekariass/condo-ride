import { Pressable, RefreshControl, StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import { useRideContacts, type Contact } from '@/api/contacts';
import { useRide } from '@/api/rides';
import { CallButton, newText, useCall } from '@/components/contact/parts';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { LoadFailed } from '@/components/trips/parts';
import { AppText, Avatar, Card, EmptyState } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatTime, isoDateInAddis } from '@/lib/format';
import { colors, spacing } from '@/theme/tokens';
import { useFresh, useNow, usePull } from '@/trips/hooks';
import { dayText, nameOf } from '@/trips/texts';

/** D17 Everybody with a seat on the driver's trip: what they wrote last, and calling them (Figma 139:167). */
export default function ChatsScreen() {
  const i18n = useI18n();
  const { m, language } = i18n;
  const { id } = useLocalSearchParams<{ id: string }>();
  const now = useNow();
  const ride = useRide(id).data;
  const query = useRideContacts(id);
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  const { data } = query;
  return (
    <StepScreen
      title={m.contact.chats}
      subtitle={ride ? interpolate(m.run.subtitle, { code: ride.route.code, time: `${dayText(isoDateInAddis(ride.departureAt), now, m, i18n)} ${formatTime(ride.departureAt, i18n)} · ${nameOf(ride.route, language)}` }) : undefined}
      refreshControl={<RefreshControl {...pull} />}>
      {data ? (
        <>
          {query.isError ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
          {data.length === 0 ? <EmptyState icon="chat" title={m.contact.nobody} body={m.contact.nobodyBody} /> : data.map((contact) => <Person key={contact.bookingId} contact={contact} />)}
          {data.length > 0 ? (
            <AppText variant="small" color={colors.gray}>
              {m.contact.listNote}
            </AppText>
          ) : null}
        </>
      ) : query.isError ? (
        <LoadFailed title={m.contact.listFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : (
        <Loading />
      )}
    </StepScreen>
  );
}

function Person({ contact }: { contact: Contact }) {
  const i18n = useI18n();
  const { m } = i18n;
  const router = useRouter();
  const { bookingId, last, unread } = contact;
  const call = useCall(bookingId, contact, false);
  const name = contact.firstName ?? m.contact.passenger;
  const said = last ? (last.mine ? interpolate(m.contact.youSaid, { text: last.text }) : last.text) : m.contact.none;
  return (
    <Card style={styles.card}>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={[interpolate(m.contact.chatWith, { name }), unread > 0 ? newText(unread, m) : null, said].filter(Boolean).join('. ')}
        onPress={() => router.push({ pathname: '/chat/[id]', params: { id: bookingId } })}
        style={({ pressed }) => [styles.person, pressed && styles.pressed]}>
        <Avatar name={name} size={34} />
        <View style={styles.flex}>
          <AppText variant="labelStrong" numberOfLines={1}>
            {last ? `${name} · ${formatTime(last.at, i18n)}` : name}
          </AppText>
          <AppText variant={unread > 0 ? 'captionStrong' : 'caption'} color={unread > 0 ? colors.dark : colors.gray} numberOfLines={1}>
            {said}
          </AppText>
        </View>
        {unread > 0 ? (
          <View style={styles.badge}>
            <AppText variant="microStrong" color={colors.onTeal}>
              {unread}
            </AppText>
          </View>
        ) : null}
      </Pressable>
      <CallButton call={call} name={name} size={36} />
    </Card>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  pressed: { opacity: 0.7 },
  card: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, paddingVertical: spacing.md },
  person: { flex: 1, flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: 36 },
  badge: { minWidth: 21, height: 20, paddingHorizontal: 6, borderRadius: 10, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.teal },
});
