/**
 * Paying for a seat that is held (Figma 162:171), what became of it when no money came in time (162:256) or too late
 * (162:339), and the same after the driver has accepted somebody on the way (162:421). The payment itself happens on
 * the provider's page. Coming back from there proves nothing: this screen follows what the server says of the booking.
 */
import { useEffect, useEffectEvent, useRef, useState } from 'react';
import { Platform, StyleSheet, View } from 'react-native';
import * as Crypto from 'expo-crypto';
import { useRouter } from 'expo-router';
import { dismissBrowser, openBrowserAsync } from 'expo-web-browser';
import Animated, { Easing, useAnimatedStyle, useReducedMotion, useSharedValue, withRepeat, withTiming } from 'react-native-reanimated';

import { ApiError } from '@/api/client';
import type { Booking, OnlinePayment } from '@/api/booking-types';
import { bookingApi, bookingKeys, seatsChanged, useBookingPayment, useUserId } from '@/api/bookings';
import { queryClient } from '@/api/queries';
import { Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { AppText, Button, Card, Icon, type IconName } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { formatMoney, formatTime } from '@/lib/format';
import { blockParams } from '@/riding/block';
import { toParam } from '@/riding/params';
import { isOver, type PayState } from '@/riding/paying';
import { useTick } from '@/running/hooks';
import { clockText, secondsLeft } from '@/running/timing';
import { colors, radius, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useInFront } from '@/trips/hooks';
import { outcomeUnknown } from '@/trips/submit';

import { CancelSheet } from './cancel-sheet';
import { sameTrip } from './other-rides';
import { TripCard } from './pay-parts';

interface Props {
  booking: Booking;
  stale: boolean;
}

export function PayBooking({ booking, stale, state, payNow }: Props & { state: Exclude<PayState, null>; /** They have just agreed to the fare: the page opens by itself, once. */ payNow: boolean }) {
  // Seats, lists and departures show what came of it.
  useEffect(() => seatsChanged, []);
  return state === 'open' ? <Paying booking={booking} stale={stale} payNow={payNow} /> : <NotBooked booking={booking} stale={stale} late={state === 'tooLate'} />;
}

function Paying({ booking, stale, payNow }: Props & { payNow: boolean }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const userId = useUserId();
  const dev = useDevParams();
  const now = useTick();
  const inFront = useInFront();
  const [started, setStarted] = useState<OnlinePayment | null>(null);
  const [opening, setOpening] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [givingUp, setGivingUp] = useState(dev.open === 'cancel');
  const busy = useRef(false);
  // The same key until the server has answered: nobody starts two payments by pressing again.
  const key = useRef<string | null>(null);

  const followed = useBookingPayment(started?.id, inFront);
  const payment = followed.data ?? started ?? undefined;
  const readBooking = () => void queryClient.invalidateQueries({ queryKey: bookingKeys.booking(booking.id) });

  const pay = async () => {
    if (busy.current) return;
    busy.current = true;
    setOpening(true);
    setError(null);
    try {
      key.current ??= Crypto.randomUUID();
      const next = await bookingApi.pay(booking.id, key.current);
      key.current = null;
      setStarted(next);
      queryClient.setQueryData(bookingKeys.payment(next.id), next);
      // Once it is paid: "Seat booked!", also for somebody who came here from My Rides.
      router.setParams({ booked: 'now', pay: undefined });
      if (next.checkoutUrl) {
        setOpening(false);
        busy.current = false;
        await openBrowserAsync(next.checkoutUrl).catch(() => setError(m.pay.pageFailed));
      }
    } catch (e) {
      if (!outcomeUnknown(e)) key.current = null;
      setError(payError(e, m));
    }
    busy.current = false;
    setOpening(false);
    // It may be paid, or its time may be over.
    readBooking();
  };

  const start = useEffectEvent(() => void pay());
  useEffect(() => {
    if (!payNow) return;
    // After the screen has come in: iOS shows no page over one that is still moving.
    const timer = setTimeout(start, 600);
    return () => clearTimeout(timer);
  }, [payNow]);

  // The money is there: the booking says so at once.
  const arrived = payment?.status === 'SUCCEEDED';
  const read = useEffectEvent(readBooking);
  useEffect(() => {
    if (arrived) read();
  }, [arrived]);
  // On iOS the page lies over this screen and would hide the good news.
  useEffect(() => () => void (Platform.OS === 'ios' && dismissBrowser().catch(() => undefined)), []);

  const joined = booking.participationType === 'EN_ROUTE';
  const name = booking.ride.driver.firstName;
  const amount = formatMoney(booking.fare.payable, language);
  const left = booking.holdExpiresAt ? secondsLeft(booking.holdExpiresAt, now) : null;
  const time = booking.holdExpiresAt ? formatTime(booking.holdExpiresAt, i18n) : '';
  const over = left === 0;
  const failed = isOver(payment);
  const asks = joined && !started;
  const body = over
    ? m.pay.checkingBody
    : failed
      ? interpolate(m.pay.failedBody, { time })
      : joined && left !== null
        ? interpolate(m.pay.acceptedBody, { time: clockText(left), name })
        : interpolate(m.pay.waitingBody, { time });

  return (
    <>
      <StepScreen
        title={m.riding.confirmTitle}
        topOn={error}
        footer={
          <>
            <Button variant="secondary" label={started && !failed ? m.pay.openAgain : interpolate(m.pay.now, { amount })} loading={opening || arrived} disabled={over || stale} onPress={() => void pay()} />
            {booking.cancellable ? <Button variant="soft" label={joined ? m.pay.doNotJoin : m.riding.doNotBook} disabled={over || opening || arrived} onPress={() => setGivingUp(true)} /> : null}
          </>
        }>
        {stale ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
        {error && !over ? <Notice tone="danger" body={error} /> : null}
        <Hero
          look={over ? 'waiting' : failed ? 'failed' : asks ? 'accepted' : 'waiting'}
          amount={amount}
          title={over ? m.pay.checkingTitle : failed ? m.pay.failedTitle : asks ? interpolate(m.join.acceptedTitle, { name }) : m.pay.waitingTitle}
          body={body}
        />
        <BookingTrip booking={booking} />
        {joined ? <Notice tone="warning" icon={null} body={interpolate(m.pay.stopsWhenPaid, { name })} /> : <Notice icon={null} body={m.pay.bookedWhenPaid} />}
      </StepScreen>
      {givingUp && booking.cancellable && userId ? <CancelSheet booking={booking} userId={userId} onClose={() => setGivingUp(false)} /> : null}
    </>
  );
}

function NotBooked({ booking, stale, late }: Props & { late: boolean }) {
  const { m, language } = useI18n();
  const router = useRouter();
  const now = useTick();
  const joined = booking.participationType === 'EN_ROUTE';
  const { ride, pickup, dropoff, seats, blockPickup, refund } = booking;
  const others = () => router.push({ pathname: '/riding/results', params: { search: toParam(sameTrip(booking, new Date())) } });
  // Somebody can ask for a ride on its way only once.
  const again = !late && !joined && Date.parse(pickup.at) > now;
  const retry = () =>
    router.replace({
      pathname: '/riding/confirm',
      params: {
        rideId: ride.id,
        pickup: pickup.placeId,
        dropoff: dropoff.placeId,
        seats: String(seats),
        seen: String(booking.fare.payable.amountMinor),
        ...blockParams(blockPickup ?? null),
      },
    });
  const help = <Button variant="soft" label={m.pay.askHelp} onPress={() => router.push({ pathname: '/help', params: { booking: booking.id } })} />;
  return (
    <StepScreen
      title={m.riding.confirmTitle}
      footer={
        again ? (
          <>
            <Button variant="secondary" label={m.common.retry} disabled={stale} onPress={retry} />
            <Button variant="soft" label={m.pay.otherRides} onPress={others} />
          </>
        ) : (
          <>
            <Button variant="secondary" label={m.pay.otherRides} onPress={others} />
            {help}
          </>
        )
      }>
      {stale ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      <Hero
        look={late ? 'back' : 'failed'}
        title={late ? m.pay.lateTitle : m.pay.notPaidTitle}
        body={late ? interpolate(m.pay.lateBody, { amount: formatMoney(refund?.amount ?? booking.fare.payable, language) }) : m.pay.notPaidBody}
      />
      <BookingTrip booking={booking} />
      {late ? <Notice icon={null} body={refund?.sent ? m.pay.sentBody : m.pay.backBody} /> : <Notice tone="warning" icon={null} title={m.pay.leftTitle} body={joined ? m.pay.leftBodyJoin : m.pay.leftBody} />}
    </StepScreen>
  );
}

function BookingTrip({ booking: { pickup, dropoff, seats, participationType, status, blockPickup } }: { booking: Booking }) {
  const { m } = useI18n();
  return <TripCard trip={{ pickup, dropoff, pickupAt: pickup.at, from: blockPickup?.label }} seats={seats} when={participationType === 'EN_ROUTE' && status === 'HELD' ? m.pay.onItsWay : undefined} />;
}

function payError(error: unknown, m: Messages): string {
  if (error instanceof ApiError) {
    // The screen says so itself: the time is over, or it is paid.
    if (error.code === 'PROVIDER_UNAVAILABLE' || error.code === 'PAYMENT_METHOD_NOT_ALLOWED') return m.pay.providerDown;
  }
  return driverErrorMessage(error, m);
}

const LOOKS = {
  waiting: { around: colors.tealBg, inside: colors.teal, icon: 'mobile', color: colors.white },
  accepted: { around: colors.successLight, inside: colors.success, icon: 'tick', color: colors.white },
  failed: { around: colors.dangerLight, inside: colors.danger, icon: 'close', color: colors.white },
  back: { around: colors.amberLight, inside: colors.amber, icon: 'undo', color: colors.onAmber },
} as const satisfies Record<string, { around: string; inside: string; icon: IconName; color: string }>;

function Hero({ look, amount, title, body }: { look: keyof typeof LOOKS; amount?: string; title: string; body: string }) {
  const { around, inside, icon, color } = LOOKS[look];
  return (
    <Card style={styles.hero}>
      <View style={[styles.around, { backgroundColor: around }]} accessible={false}>
        <View style={[styles.inside, { backgroundColor: inside }]}>
          <Icon name={icon} size={32} color={color} />
        </View>
        {look === 'waiting' ? <Turning /> : null}
      </View>
      {amount ? (
        <AppText variant="page" align="center">
          {amount}
        </AppText>
      ) : null}
      <View style={styles.words} accessible accessibilityLiveRegion="polite">
        <AppText variant="field" align="center" accessibilityRole="header">
          {title}
        </AppText>
        <AppText variant="label" color={colors.gray} align="center" style={styles.regular}>
          {body}
        </AppText>
      </View>
    </Card>
  );
}

const TURN_MS = 1_600;

/** A quarter of the ring, going round; standing still for people who asked their phone for less movement. */
function Turning() {
  const still = useReducedMotion();
  const turn = useSharedValue(0);
  useEffect(() => {
    if (!still) turn.value = withRepeat(withTiming(1, { duration: TURN_MS, easing: Easing.linear }), -1);
  }, [still, turn]);
  const style = useAnimatedStyle(() => ({ transform: [{ rotate: `${45 + turn.value * 360}deg` }] }));
  return <Animated.View style={[styles.arc, style]} pointerEvents="none" />;
}

const RING = 104;

const styles = StyleSheet.create({
  regular: { fontWeight: '400' },
  hero: { alignItems: 'center', gap: spacing.md, paddingVertical: spacing.xxl, borderRadius: radius.lg, borderWidth: 0 },
  words: { gap: spacing.sm },
  around: { width: RING, height: RING, borderRadius: RING / 2, alignItems: 'center', justifyContent: 'center' },
  inside: { width: 72, height: 72, borderRadius: 36, alignItems: 'center', justifyContent: 'center' },
  arc: { position: 'absolute', width: RING, height: RING, borderRadius: RING / 2, borderWidth: 4, borderColor: 'transparent', borderTopColor: colors.teal },
});
