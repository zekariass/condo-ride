import { useRef, useState } from 'react';
import { Pressable, RefreshControl, ScrollView, StyleSheet, View } from 'react-native';
import { useIsFocused, useLocalSearchParams, useRouter } from 'expo-router';
import { StatusBar } from 'expo-status-bar';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { ApiError } from '@/api/client';
import type { Booking, BookingEnd } from '@/api/booking-types';
import { useBooking, useUserId } from '@/api/bookings';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { BookingRepeat, RepeatOffer } from '@/components/repeats/parts';
import { Arrived } from '@/components/riding/arrived';
import { DriverCard, OtherRides } from '@/components/riding/booking-parts';
import { CancelSheet } from '@/components/riding/cancel-sheet';
import { FollowRide } from '@/components/riding/follow-ride';
import { JoinEnded, JoinWaiting } from '@/components/riding/join-answer';
import { LeaveReminder } from '@/components/riding/leave-reminder';
import { QrCode } from '@/components/riding/qr-code';
import { GetHelp } from '@/components/support/parts';
import { Divider, KeyValue, LoadFailed } from '@/components/trips/parts';
import { AppText, Button, Card, EmptyState, Icon, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime, isoDateInAddis } from '@/lib/format';
import { bookingPollMs, followable } from '@/riding/follow';
import { joinState } from '@/riding/join';
import { bookingStatus, cancelledText, seatsText } from '@/riding/texts';
import { serverNow } from '@/running/clock';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh, useInFront, useNow, usePull } from '@/trips/hooks';
import { dayText, nameOf } from '@/trips/texts';

/**
 * One booking (Figma 78:301), P08 right after it was made (`booked`, Figma 18:2, 78:251), and everything it becomes on
 * the day: waiting for the driver (P12a), not accepted (P12b), the vehicle on its way (P09), on board (P10) and over
 * (P11). Always one address and always what the server says now, so it does not matter whether the app was open when
 * something changed. Works from the copy on this phone when there is no network, because that is where people stand at
 * the stop.
 */
export default function BookingScreen() {
  const { m } = useI18n();
  const router = useRouter();
  const { id, booked } = useLocalSearchParams<{ id: string; booked?: 'now' | 'earlier' }>();
  const dev = useDevParams();
  const inFront = useInFront();
  // Moves on by itself when the time to follow the ride has come.
  useNow();
  const { query, booking } = useBooking(id, (read) => inFront && bookingPollMs(read, serverNow()));
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  const refreshControl = <RefreshControl {...pull} />;
  const missing = query.error instanceof ApiError && query.error.problem.status === 404;

  if (booking && !missing) {
    const shared = { booking, stale: query.isError, refreshControl };
    const asked = joinState(booking);
    if (asked === 'waiting') return <JoinWaiting key={dev.link} {...shared} />;
    if (asked) return <JoinEnded booking={booking} state={asked} refreshControl={refreshControl} />;
    if (booking.status === 'COMPLETED') return <Arrived {...shared} />;
    const follows = followable(booking, serverNow());
    // Asked for and accepted: the vehicle is on its way already.
    const celebrates = !!booked && booking.status === 'CONFIRMED' && booking.participationType === 'ADVANCE';
    if (follows && !celebrates) return <FollowRide key={dev.link} {...shared} />;
    const details = <Details key={dev.link} booking={booking} stale={query.isError} justBooked={celebrates} />;
    if (celebrates) {
      return (
        <Booked booking={booking} earlier={booked === 'earlier'} onFollow={follows ? () => router.setParams({ booked: undefined }) : undefined} refreshControl={refreshControl}>
          {details}
        </Booked>
      );
    }
    return (
      <StepScreen title={m.riding.bookingTitle} refreshControl={refreshControl}>
        <Status booking={booking} />
        {details}
      </StepScreen>
    );
  }
  return (
    <StepScreen title={m.riding.bookingTitle}>
      {missing ? (
        <>
          <EmptyState icon="ticket" title={m.riding.bookingMissing} body={m.riding.bookingMissingBody} />
          <Button variant="secondary" label={m.riding.seeBookings} onPress={() => router.dismissTo('/rides')} />
        </>
      ) : query.isError ? (
        <LoadFailed title={m.riding.bookingFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
      ) : (
        <Loading />
      )}
    </StepScreen>
  );
}

function Status({ booking }: { booking: Booking }) {
  const i18n = useI18n();
  const { m } = i18n;
  const now = useNow();
  const status = bookingStatus(booking, m);
  return (
    <View style={styles.row}>
      <StatusPill tone={status.tone} label={status.label} />
      <AppText variant="captionStrong" color={colors.gray} style={styles.flex}>
        {dayText(isoDateInAddis(booking.pickup.at), now, m, i18n)}
      </AppText>
    </View>
  );
}

function Booked({ booking, earlier, onFollow, refreshControl, children }: {
  booking: Booking;
  earlier: boolean;
  /** The ride leaves soon enough to be followed. */
  onFollow?: () => void;
  refreshControl: React.ComponentProps<typeof ScrollView>['refreshControl'];
  children: React.ReactNode;
}) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const now = useNow();
  const { top, bottom } = useSafeAreaInsets();
  const dev = useDevParams();
  const scroll = useRef<React.ComponentRef<typeof ScrollView>>(null);
  const focused = useIsFocused();
  const close = () => router.dismissTo('/rides');
  return (
    <View style={styles.booked}>
      {/* Not under the screens opened from here, which are light. */}
      {focused ? <StatusBar style="light" /> : null}
      <ScrollView
        ref={scroll}
        onContentSizeChange={dev.scroll === 'end' ? () => scroll.current?.scrollToEnd({ animated: false }) : undefined}
        contentContainerStyle={{ paddingBottom: spacing.xl + bottom }}
        refreshControl={refreshControl}>
        <View style={[styles.hero, { paddingTop: top + spacing.sm }]}>
          <Pressable accessibilityRole="button" accessibilityLabel={m.drive.close} onPress={close} style={styles.close}>
            <Icon name="close" size={22} color={colors.onTeal} />
          </Pressable>
          <View style={styles.tick}>
            <Icon name="tick" size={30} color={colors.teal} />
          </View>
          <AppText variant="display" color={colors.onTeal} align="center" accessibilityRole="header">
            {earlier ? m.riding.earlierTitle : booking.seats === 1 ? m.riding.bookedTitle : m.riding.bookedTitleMany}
          </AppText>
          <AppText variant="body" color={colors.onTealMuted} align="center">
            {earlier ? m.riding.earlierBody : interpolate(m.riding.bookedBody, { amount: formatMoney(booking.fare.payable, language) })}
          </AppText>
          <AppText variant="bodyStrong" color={colors.onTeal} align="center">
            {`${dayText(isoDateInAddis(booking.pickup.at), now, m, i18n)}, ${formatTime(booking.pickup.at, i18n)}`}
          </AppText>
        </View>
        <View style={styles.sheet}>
          {onFollow ? <Button icon="live" label={m.follow.followLive} onPress={onFollow} /> : null}
          {children}
          <Button variant="secondary" label={m.riding.seeBookings} onPress={close} />
        </View>
      </ScrollView>
    </View>
  );
}

function Details({ booking, stale, justBooked }: { booking: Booking; stale: boolean; justBooked: boolean }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const userId = useUserId();
  const dev = useDevParams();
  const [cancelling, setCancelling] = useState(dev.open === 'cancel');
  const { route } = booking.ride;
  return (
    <>
      {stale ? <Notice tone="warning" icon="wifiOff" body={booking.boarding ? m.riding.offlineSaved : m.common.offline} /> : null}
      <Ended booking={booking} />

      <Card style={styles.card}>
        <View style={styles.codes}>
          <View style={styles.flex} accessible>
            <AppText variant="caption" color={colors.gray}>
              {m.riding.code}
            </AppText>
            <AppText variant="title" selectable>
              {booking.code}
            </AppText>
          </View>
          {booking.boarding ? (
            <View style={styles.pin} accessible accessibilityLabel={`${m.riding.pin}: ${[...booking.boarding.pin].join(' ')}`}>
              <AppText variant="caption" color={colors.gray}>
                {m.riding.pin}
              </AppText>
              <AppText variant="title" color={colors.teal} style={styles.digits}>
                {booking.boarding.pin}
              </AppText>
            </View>
          ) : null}
        </View>
        {booking.boarding ? (
          <>
            <Divider />
            <QrCode payload={booking.boarding.qrPayload} label={m.riding.qrLabel} />
            <AppText variant="caption" color={colors.gray} align="center">
              {m.riding.showDriver}
            </AppText>
          </>
        ) : null}
      </Card>

      <Card style={styles.card}>
        <End label={m.riding.getOn} end={booking.pickup} />
        <End label={m.riding.getOff} end={booking.dropoff} last />
      </Card>

      <DriverCard booking={booking} />
      <LeaveReminder booking={booking} />
      {justBooked ? <RepeatOffer booking={booking} /> : <BookingRepeat booking={booking} />}

      <Card style={styles.card}>
        <KeyValue label={m.trips.route} value={`${route.code} · ${nameOf(route, language)}`} />
        <KeyValue label={m.riding.seats} value={seatsText(booking.seats, m)} />
        <KeyValue label={m.trips.payment} value={booking.paymentMethod === 'CASH' ? m.riding.cash : m.trips.paymentGateway} />
        <Divider />
        <KeyValue strong label={booking.status === 'CONFIRMED' ? m.riding.youPay : m.riding.fare} value={formatMoney(booking.fare.payable, language)} />
      </Card>

      {booking.cancellable ? <Button variant="dangerOutline" label={m.riding.cancel} onPress={() => setCancelling(true)} /> : null}
      {lostToday(booking) ? <OtherRides booking={booking} /> : null}
      {justBooked ? null : <GetHelp booking={booking.id} />}
      {cancelling && booking.cancellable && userId ? <CancelSheet booking={booking} userId={userId} onClose={() => setCancelling(false)} /> : null}
    </>
  );
}

/** Why there is no ride, and what that means for the passenger. */
function Ended({ booking }: { booking: Booking }) {
  const { m } = useI18n();
  const cash = booking.paymentMethod === 'CASH';
  if (booking.status === 'NO_SHOW') {
    return <Notice tone="warning" title={m.follow.noShowTitle} body={interpolate(cash ? m.follow.noShowBody : m.follow.noShowBodyPaid, { name: booking.ride.driver.firstName })} />;
  }
  if (booking.status !== 'CANCELLED') return null;
  const why = cancelledText(booking, m);
  if (!cash) return <Notice tone="danger" icon="info" body={why} />;
  return <Notice tone="danger" icon="info" title={why} body={booking.cancelReason === 'RIDE_NOT_OPERATED' ? m.follow.notRunBody : m.riding.cancelledBody} />;
}

const LOST_MS = 12 * 3_600_000;

/** The ride was taken from them not long ago: they still have to get there. */
function lostToday(booking: Booking): boolean {
  const lost = booking.status === 'NO_SHOW' || (booking.status === 'CANCELLED' && booking.cancelledBy !== 'PASSENGER');
  return lost && Math.abs(Date.parse(booking.pickup.at) - serverNow()) < LOST_MS;
}

function End({ label, end, last }: { label: string; end: BookingEnd; last?: boolean }) {
  const i18n = useI18n();
  const { language } = i18n;
  const instructions = (language === 'am' && end.instructionsAm) || end.instructionsEn;
  return (
    <View style={styles.stop} accessible>
      <View style={[styles.bar, last && styles.barEnd]} />
      <View style={styles.flex}>
        <AppText variant="caption" color={colors.gray}>
          {label}
        </AppText>
        <AppText variant="heading">{`${formatTime(end.at, i18n)} · ${nameOf(end, language)}`}</AppText>
        {instructions ? (
          <AppText variant="caption" color={colors.gray}>
            {instructions}
          </AppText>
        ) : null}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  card: { gap: spacing.md },
  codes: { flexDirection: 'row', alignItems: 'flex-start', gap: spacing.md },
  pin: { alignItems: 'flex-end' },
  digits: { letterSpacing: 5, marginRight: -5 },
  stop: { flexDirection: 'row', gap: spacing.md },
  bar: { width: 4, borderRadius: 2, backgroundColor: colors.teal },
  barEnd: { backgroundColor: colors.amber },
  booked: { flex: 1, backgroundColor: colors.bg },
  hero: { backgroundColor: colors.teal, alignItems: 'center', gap: spacing.sm, paddingHorizontal: spacing.xl, paddingBottom: spacing.xxxl * 2 },
  close: { alignSelf: 'flex-start', width: 44, height: 44, marginLeft: -spacing.md, alignItems: 'center', justifyContent: 'center' },
  tick: { width: 60, height: 60, borderRadius: 30, backgroundColor: colors.white, alignItems: 'center', justifyContent: 'center' },
  sheet: { marginTop: -spacing.xxxl, paddingHorizontal: spacing.xl, gap: spacing.lg },
});
