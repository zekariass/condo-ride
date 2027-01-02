import { useRef, useState } from 'react';
import { Pressable, RefreshControl, ScrollView, StyleSheet, useWindowDimensions, View } from 'react-native';
import { useIsFocused, useLocalSearchParams, useRouter } from 'expo-router';
import { StatusBar } from 'expo-status-bar';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { ApiError } from '@/api/client';
import type { Booking } from '@/api/booking-types';
import { useBooking, useUserId } from '@/api/bookings';
import { ReachCards } from '@/components/contact/parts';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { BookingRepeat, RepeatOffer } from '@/components/repeats/parts';
import { Arrived } from '@/components/riding/arrived';
import { CancelSheet } from '@/components/riding/cancel-sheet';
import { FollowRide } from '@/components/riding/follow-ride';
import { JoinEnded, JoinWaiting } from '@/components/riding/join-answer';
import { LeaveReminder } from '@/components/riding/leave-reminder';
import { OtherRides } from '@/components/riding/other-rides';
import { PayBooking } from '@/components/riding/pay-booking';
import { Ticket } from '@/components/riding/ticket';
import { GetHelp } from '@/components/support/parts';
import { Divider, KeyValue, LoadFailed } from '@/components/trips/parts';
import { AppText, Button, Card, EmptyState, Icon, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, isoDateInAddis } from '@/lib/format';
import { pickupName } from '@/riding/block';
import { addToCalendar, calendarEntry } from '@/riding/calendar';
import { bookingPollMs, followable } from '@/riding/follow';
import { joinState } from '@/riding/join';
import { payState } from '@/riding/paying';
import { bookingStatus, cancelledText, carText } from '@/riding/texts';
import { serverNow } from '@/running/clock';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh, useInFront, useNow, usePull } from '@/trips/hooks';
import { dayText, nameOf } from '@/trips/texts';

/**
 * One booking (Figma 78:301), P08 right after it was made (`booked`, Figma 18:2, 78:251), and everything it becomes on
 * the day: to be paid (P07f–P07h, P12c), waiting for the driver (P12a), not accepted (P12b), the vehicle on its way (P09), on board (P10) and over
 * (P11). Always one address and always what the server says now, so it does not matter whether the app was open when
 * something changed. Works from the copy on this phone when there is no network, because that is where people stand at
 * the stop.
 */
export default function BookingScreen() {
  const { m } = useI18n();
  const router = useRouter();
  const { id, booked, pay } = useLocalSearchParams<{ id: string; booked?: 'now' | 'earlier'; pay?: 'now' }>();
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
    const paying = payState(booking);
    if (paying) return <PayBooking key={dev.link} booking={booking} stale={query.isError} state={paying} payNow={pay === 'now' && booking.participationType === 'ADVANCE'} />;
    const asked = joinState(booking);
    if (asked === 'waiting') return <JoinWaiting key={dev.link} booking={booking} stale={query.isError} />;
    if (asked) return <JoinEnded key={dev.link} booking={booking} state={asked} />;
    if (booking.status === 'COMPLETED') return <Arrived {...shared} />;
    const follows = followable(booking, serverNow());
    // Asked for and accepted: the vehicle is on its way already.
    const celebrates = !!booked && booking.status === 'CONFIRMED' && booking.participationType === 'ADVANCE';
    if (follows && !celebrates) return <FollowRide key={dev.link} {...shared} />;
    if (celebrates) {
      return <Booked key={dev.link} booking={booking} earlier={booked === 'earlier'} onFollow={follows ? () => router.setParams({ booked: undefined }) : undefined} refreshControl={refreshControl} />;
    }
    return (
      <StepScreen title={m.riding.bookingTitle} refreshControl={refreshControl}>
        <Status booking={booking} />
        <Details key={dev.link} booking={booking} stale={query.isError} />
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

function Booked({ booking, earlier, onFollow, refreshControl }: {
  booking: Booking;
  earlier: boolean;
  /** The ride leaves soon enough to be followed. */
  onFollow?: () => void;
  refreshControl: React.ComponentProps<typeof ScrollView>['refreshControl'];
}) {
  const { m } = useI18n();
  const router = useRouter();
  const { top, bottom } = useSafeAreaInsets();
  const dev = useDevParams();
  const scroll = useRef<React.ComponentRef<typeof ScrollView>>(null);
  const focused = useIsFocused();
  const close = () => router.dismissTo('/rides');
  return (
    <View style={styles.booked}>
      {/* Not under the screens opened from here, which are light. */}
      {focused ? <StatusBar style="light" /> : null}
      {/* Pulled down, there is teal above it too. */}
      <View style={styles.above} />
      <ScrollView
        ref={scroll}
        onContentSizeChange={dev.scroll === 'end' ? () => scroll.current?.scrollToEnd({ animated: false }) : undefined}
        contentContainerStyle={{ paddingBottom: spacing.xl + bottom }}
        refreshControl={refreshControl}>
        <View style={[styles.hero, { paddingTop: top + spacing.xs }]}>
          <View style={[styles.circle, styles.circleRight]} />
          <View style={[styles.circle, styles.circleLeft]} />
          <DottedWay />
          <Pressable accessibilityRole="button" accessibilityLabel={m.drive.close} onPress={close} style={styles.close}>
            <Icon name="close" size={20} color={colors.onTeal} />
          </Pressable>
          <View style={styles.tick}>
            <Icon name="tick" size={28} color={colors.teal} />
          </View>
          <AppText variant="display" color={colors.onTeal} align="center" accessibilityRole="header">
            {earlier ? m.riding.earlierTitle : booking.seats === 1 ? m.riding.bookedTitle : m.riding.bookedTitleMany}
          </AppText>
          <AppText variant="label" color={colors.tealLight} align="center" style={styles.regular}>
            {earlier ? m.riding.earlierBody : interpolate(m.riding.bookedNotify, { name: booking.ride.driver.firstName })}
          </AppText>
        </View>
        <View style={styles.sheet}>
          <Ticket booking={booking} lifted />
          <ReachCards bookingId={booking.id} name={booking.ride.driver.firstName} />
          <LeaveReminder booking={booking} />
          <View style={styles.buttons}>
            {onFollow ? <Button variant="secondary" icon="send" label={m.follow.followLive} onPress={onFollow} /> : <Button variant="secondary" icon="ticket" label={m.riding.seeBookings} onPress={close} />}
            <CalendarButton booking={booking} />
          </View>
          <RepeatOffer booking={booking} />
          <Cancel booking={booking} />
        </View>
      </ScrollView>
    </View>
  );
}

/** A way across the teal, in amber dots (Figma 18:2). */
function DottedWay() {
  const { width } = useWindowDimensions();
  const count = Math.ceil(width / 10);
  return (
    <View style={styles.way} pointerEvents="none">
      {Array.from({ length: count }, (_, i) => (
        <View key={i} style={[styles.dot, { left: i * 10, top: 14 - 12 * Math.sin((i / count) * 2 * Math.PI - 0.6) }]} />
      ))}
    </View>
  );
}

function Details({ booking, stale }: { booking: Booking; stale: boolean }) {
  const { m, language } = useI18n();
  const upcoming = booking.status === 'CONFIRMED';
  return (
    <>
      {stale ? <Notice tone="warning" icon="wifiOff" body={booking.boarding ? m.riding.offlineSaved : m.common.offline} /> : null}
      <Ended booking={booking} />
      <MoneyBack booking={booking} />
      <Ticket booking={booking} />
      <ReachCards bookingId={booking.id} name={booking.ride.driver.firstName} />
      {lostToday(booking) ? <OtherRides booking={booking} /> : null}
      <LeaveReminder booking={booking} />
      <Card style={styles.card}>
        <KeyValue label={m.trips.route} value={nameOf(booking.ride.route, language)} />
        <KeyValue label={m.trips.payment} value={booking.paymentMethod === 'CASH' ? m.riding.cash : m.trips.paymentGateway} />
        <Divider />
        <KeyValue strong label={upcoming ? m.riding.youPay : m.riding.fare} value={formatMoney(booking.fare.payable, language)} />
      </Card>
      <BookingRepeat booking={booking} />
      {upcoming ? <CalendarButton booking={booking} /> : null}
      <Cancel booking={booking} />
      <GetHelp booking={booking.id} />
    </>
  );
}

function Cancel({ booking }: { booking: Booking }) {
  const { m } = useI18n();
  const userId = useUserId();
  const dev = useDevParams();
  const [cancelling, setCancelling] = useState(dev.open === 'cancel');
  if (!booking.cancellable || !userId) return null;
  return (
    <>
      <Button variant="dangerGhost" label={m.riding.cancel} onPress={() => setCancelling(true)} />
      {cancelling ? <CancelSheet booking={booking} userId={userId} onClose={() => setCancelling(false)} /> : null}
    </>
  );
}

/** For the calendar of the phone, which also works without this app. */
function CalendarButton({ booking }: { booking: Booking }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const [failed, setFailed] = useState(false);
  const add = async () => {
    const { ride, pickup, dropoff } = booking;
    setFailed(false);
    try {
      const entry = calendarEntry(
        booking,
        {
          title: `Condo Ride: ${pickupName(booking, language)} → ${nameOf(dropoff, language)}`,
          place: (booking.blockPickup ? [booking.blockPickup.label, nameOf(pickup, language)] : [nameOf(pickup, language), (language === 'am' && pickup.instructionsAm) || pickup.instructionsEn]).filter(Boolean).join(', '),
          notes: [`${ride.driver.firstName} · ${carText(ride.vehicle, language)}`, ride.vehicle.plate, `${m.riding.code}: ${booking.code}`].filter(Boolean).join('\n'),
        },
        new Date(),
      );
      await addToCalendar(entry, m.riding.addCalendar);
    } catch {
      setFailed(true);
    }
  };
  return (
    <>
      <Button variant="white" icon="calendar" label={m.riding.addCalendar} onPress={() => void add()} />
      {failed ? (
        <AppText variant="caption" color={colors.danger} align="center" accessibilityRole="alert" accessibilityLiveRegion="polite">
          {m.riding.calendarFailed}
        </AppText>
      ) : null}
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
  // What was paid is said below.
  if (!cash) return <Notice tone="danger" icon="info" body={why} />;
  return <Notice tone="danger" icon="info" title={why} body={booking.cancelReason === 'RIDE_NOT_OPERATED' ? m.follow.notRunBody : m.riding.cancelledBody} />;
}

/** Of what was paid online, all or a part goes back. */
function MoneyBack({ booking: { refund } }: { booking: Booking }) {
  const { m, language } = useI18n();
  if (!refund) return null;
  return <Notice title={interpolate(refund.sent ? m.pay.sentTitle : m.pay.backTitle, { amount: formatMoney(refund.amount, language) })} body={refund.sent ? m.pay.sentBody : m.pay.backBody} />;
}

/** The ticket lies this much over the teal. */
const LAPS = 50;
const LOST_MS = 12 * 3_600_000;

/** The ride was taken from them not long ago: they still have to get there. */
function lostToday(booking: Booking): boolean {
  const lost = booking.status === 'NO_SHOW' || (booking.status === 'CANCELLED' && booking.cancelledBy !== 'PASSENGER');
  return lost && Math.abs(Date.parse(booking.pickup.at) - serverNow()) < LOST_MS;
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  regular: { fontWeight: '400' },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  card: { gap: spacing.md },
  booked: { flex: 1, backgroundColor: colors.bg },
  above: { position: 'absolute', top: 0, left: 0, right: 0, height: 200, backgroundColor: colors.teal },
  hero: { backgroundColor: colors.teal, alignItems: 'center', gap: spacing.xs + spacing.xxs, paddingHorizontal: spacing.xl, paddingBottom: spacing.xxl + LAPS, overflow: 'hidden' },
  circle: { position: 'absolute', backgroundColor: colors.onTealFaint },
  circleRight: { width: 180, height: 180, borderRadius: 90, top: -50, right: -40 },
  circleLeft: { width: 140, height: 140, borderRadius: 70, bottom: -20, left: -40 },
  way: { position: 'absolute', left: 0, right: 0, bottom: LAPS + spacing.xs, height: 28 },
  dot: { position: 'absolute', width: 4, height: 4, borderRadius: 2, backgroundColor: colors.amber, opacity: 0.55 },
  close: { alignSelf: 'flex-start', width: 44, height: 44, marginLeft: -spacing.md, alignItems: 'center', justifyContent: 'center' },
  tick: { width: 64, height: 64, borderRadius: 32, marginTop: -spacing.sm, marginBottom: spacing.sm, backgroundColor: colors.white, alignItems: 'center', justifyContent: 'center' },
  sheet: { marginTop: -LAPS, paddingHorizontal: spacing.xl, gap: spacing.md },
  buttons: { gap: 10, marginTop: spacing.xs },
});
