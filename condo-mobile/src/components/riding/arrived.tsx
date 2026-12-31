/** P11 The end of a ride: a rating that can be skipped, and what was paid (Figma 20:2). */
import { useState, useRef, useEffect, useEffectEvent, type ReactNode } from 'react';
import { Pressable, StyleSheet, TextInput, View } from 'react-native';
import * as Crypto from 'expo-crypto';
import { useRouter } from 'expo-router';

import type { Booking, RatingTag } from '@/api/booking-types';
import { bookingApi, bookingChanged, useUserId } from '@/api/bookings';
import { ReachCards } from '@/components/contact/parts';
import { Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { EmergencyTile, SosBanner } from '@/components/safety/parts';
import { GetHelp, TellMore } from '@/components/support/parts';
import { Divider, KeyValue, Sheet } from '@/components/trips/parts';
import { AppText, Avatar, Button, Icon } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { formatDate, formatMoney, formatTime } from '@/lib/format';
import { toParam } from '@/riding/params';
import { MAX_COMMENT, MAX_TAGS, rateRide, ratingOf, tagsFor, toggleTag, type RatingAttempt } from '@/riding/rating';
import { seatsText } from '@/riding/texts';
import { serverNow } from '@/running/clock';
import { complaintIn } from '@/support/help';
import { colors, fontFamily, radius, spacing, touchTarget, typography } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { nameOf } from '@/trips/texts';

import { sameTrip } from './other-rides';

export function Arrived({ booking, stale, refreshControl }: { booking: Booking; stale: boolean; refreshControl: React.ComponentProps<typeof StepScreen>['refreshControl'] }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const userId = useUserId();
  const dev = useDevParams();
  const [given, setGiven] = useState<number | null>(null);
  const [complaint, setComplaint] = useState<ReturnType<typeof complaintIn>>(null);
  const stars = given ?? booking.rating?.stars ?? null;
  const rating = stars === null && !!booking.canRate;
  const at = booking.droppedOffAt ?? booking.dropoff.at;
  const receipt = <Receipt booking={booking} />;
  return (
    <StepScreen white closes refreshControl={refreshControl}>
      <SosBanner rideId={booking.ride.id} />
      <View style={styles.head}>
        <AppText variant="display" align="center" accessibilityRole="header" style={styles.title}>
          {justOver(booking) ? m.rate.arrived : m.riding.rideTitle}
        </AppText>
        <AppText variant="caption" color={colors.gray} align="center">
          {[nameOf(booking.dropoff, language), justOver(booking) ? null : formatDate(at, i18n), formatTime(at, i18n), booking.droppedOffAt ? punctual(booking.dropoff.at, booking.droppedOffAt, m) : null].filter(Boolean).join(' · ')}
        </AppText>
      </View>
      {stale ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      {rating && userId ? (
        <Rate
          key={dev.link}
          booking={booking}
          onRated={(next, tags) => {
            setGiven(next);
            setComplaint(complaintIn(tags));
            bookingChanged(userId, { ...booking, rating: { stars: next }, canRate: false });
          }}
          onClosed={() => bookingChanged(userId)}>
          {receipt}
        </Rate>
      ) : (
        <>
          {stars !== null ? <Notice tone="success" icon="star" title={given ? m.rate.thanks : undefined} body={interpolate(m.rate.yours, { count: stars })} /> : null}
          {complaint ? (
            <TellMore onPress={() => router.push(complaint.topic ? { pathname: '/help/new', params: { topic: complaint.topic, booking: booking.id } } : { pathname: '/help', params: { booking: booking.id } })} />
          ) : null}
          {receipt}
        </>
      )}
      <Button variant="white" icon="repeat" label={m.rate.again} onPress={() => router.push({ pathname: '/riding/results', params: { search: toParam(sameTrip(booking, new Date(), 3)) } })} />
      {justOver(booking) ? <ReachCards bookingId={booking.id} name={booking.ride.driver.firstName} /> : null}
      <GetHelp booking={booking.id} />
      {justOver(booking) ? <EmergencyTile rideId={booking.ride.id} /> : null}
    </StepScreen>
  );
}

/** Against the time it was booked for. */
function punctual(planned: string, was: string, m: Messages): string {
  const minutes = Math.round((Date.parse(was) - Date.parse(planned)) / 60_000);
  return minutes === 0 ? m.rate.onTime : interpolate(minutes < 0 ? m.rate.early : m.rate.late, { minutes: Math.abs(minutes) });
}

const HELP_MS = 3 * 3_600_000;

/** Trouble does not always end with the ride. */
const justOver = (booking: Booking) => serverNow() - Date.parse(booking.droppedOffAt ?? booking.dropoff.at) < HELP_MS;

/** `children`: between the rating and the button that sends it. */
function Rate({ booking, onRated, onClosed, children }: { booking: Booking; onRated: (stars: number, tags: RatingTag[]) => void; onClosed: () => void; children: ReactNode }) {
  const { m, language } = useI18n();
  const dev = useDevParams();
  const name = booking.ride.driver.firstName;
  // `open=4` chooses four stars, and `tag=RUDE` what it says, for a look from a link.
  const [stars, setStars] = useState(__DEV__ && dev.open ? Math.min(5, Number(dev.open) || 0) : 0);
  const [tags, setTags] = useState<RatingTag[]>(__DEV__ && dev.tag ? [dev.tag as RatingTag] : []);
  const [comment, setComment] = useState('');
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const attempt = useRef<RatingAttempt | null>(null);
  const words = [m.rate.star1, m.rate.star2, m.rate.star3, m.rate.star4, m.rate.star5];
  const chosen = tags.filter((tag) => tagsFor(stars).includes(tag));

  const send = async () => {
    if (sending || stars === 0) return;
    setSending(true);
    setError(null);
    const outcome = await rateRide(ratingOf(stars, tags, comment), attempt.current, {
      newKey: () => Crypto.randomUUID(),
      send: ({ key, body }) => bookingApi.rate(booking.id, body, key),
    });
    setSending(false);
    if (outcome.result === 'rated') return onRated(outcome.stars, chosen);
    if (outcome.result === 'closed') {
      setError(m.rate.closed);
      return onClosed();
    }
    attempt.current = outcome.attempt;
    setError(outcome.attempt ? m.rate.unknown : driverErrorMessage(outcome.error, m));
  };

  const press = useEffectEvent(() => void send());
  const pressNow = __DEV__ && dev.press === 'rate' && stars > 0 && !sending && !error;
  useEffect(() => {
    if (!pressNow) return;
    const timer = setTimeout(press, 1500);
    return () => clearTimeout(timer);
  }, [pressNow]);

  return (
    <>
      <View style={styles.rate}>
        <Avatar name={name} photoId={booking.ride.driver.photoId} size={72} />
        <AppText variant="heading" align="center">
          {interpolate(m.rate.how, { name })}
        </AppText>
        <View style={styles.stars} accessibilityRole="radiogroup">
          {words.map((word, i) => (
            <Pressable
              key={word}
              accessibilityRole="radio"
              accessibilityState={{ selected: stars === i + 1 }}
              accessibilityLabel={`${interpolate(m.rate.star, { count: i + 1 })}, ${word}`}
              onPress={() => setStars(i + 1)}
              style={styles.star}>
              <Icon name="starFull" size={34} color={i < stars ? colors.amber : colors.handle} />
            </Pressable>
          ))}
        </View>
        {stars > 0 ? (
          <>
            <AppText variant="captionStrong" color={colors.amberDark}>
              {words[stars - 1]}
            </AppText>
            <View style={styles.tags} accessibilityHint={m.rate.tagsHelp}>
              {tagsFor(stars).map((tag) => {
                const on = chosen.includes(tag);
                const full = !on && chosen.length >= MAX_TAGS;
                return (
                  <Pressable
                    key={tag}
                    accessibilityRole="checkbox"
                    accessibilityState={{ checked: on, disabled: full }}
                    disabled={full}
                    hitSlop={{ top: 5, bottom: 5 }}
                    onPress={() => setTags(toggleTag(chosen, tag))}
                    style={[styles.tag, on && styles.tagOn, full && styles.faded]}>
                    {on ? <Icon name="tick" size={12} color={colors.teal} /> : null}
                    <AppText variant="captionStrong" color={on ? colors.teal : colors.dark}>
                      {m.rate[tag]}
                    </AppText>
                  </Pressable>
                );
              })}
            </View>
            <View style={styles.wide}>
              <TextInput
                accessibilityLabel={m.rate.comment}
                accessibilityHint={interpolate(m.rate.privacy, { name })}
                multiline
                maxLength={MAX_COMMENT}
                value={comment}
                onChangeText={setComment}
                placeholder={m.rate.comment}
                placeholderTextColor={colors.gray}
                style={[styles.comment, { fontFamily: language === 'am' ? fontFamily.ethiopic : fontFamily.latin }]}
              />
              <AppText variant="small" color={colors.gray} align="center">
                {interpolate(m.rate.privacy, { name })}
              </AppText>
            </View>
          </>
        ) : null}
      </View>
      {children}
      {error ? (
        <AppText variant="caption" color={colors.danger} align="center" accessibilityRole="alert" accessibilityLiveRegion="polite">
          {error}
        </AppText>
      ) : null}
      <Button variant="secondary" label={m.rate.submit} disabled={stars === 0} loading={sending} onPress={() => void send()} />
    </>
  );
}

function paidLabel({ paymentMethod, cashCollectionStatus }: Booking, m: Messages): string {
  if (paymentMethod !== 'CASH') return m.rate.paidApp;
  if (cashCollectionStatus === 'COLLECTED') return m.rate.paidCash;
  if (cashCollectionStatus === 'NOT_COLLECTED') return m.rate.notPaid;
  return cashCollectionStatus === 'DISPUTED' ? m.rate.disputed : m.rate.payOpen;
}

/** From the booking alone. Not a tax receipt, and it says so. */
function Receipt({ booking }: { booking: Booking }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const dev = useDevParams();
  const [open, setOpen] = useState(dev.open === 'receipt');
  const { fare, ride, pickup, dropoff } = booking;
  const money = (value: Booking['fare']['payable']) => formatMoney(value, language);
  const [from, to] = [booking.boardedAt ?? pickup.at, booking.droppedOffAt ?? dropoff.at];
  const at = (label: string, stop: Booking['pickup'], time: string) => <KeyValue label={label} value={`${nameOf(stop, language)}, ${formatTime(time, i18n)}`} />;
  const title = `${paidLabel(booking, m)} · ${money(fare.payable)}`;
  const detail = [seatsText(booking.seats, m), interpolate(m.home.minutes, { minutes: Math.max(1, Math.round((Date.parse(to) - Date.parse(from)) / 60_000)) }), booking.code].join(' · ');
  return (
    <>
      <Pressable accessibilityRole="button" accessibilityLabel={`${title}. ${detail}. ${m.rate.receipt}`} onPress={() => setOpen(true)} style={({ pressed }) => [styles.receipt, pressed && styles.pressed]}>
        <View style={styles.receiptIcon}>
          <Icon name="receipt" size={18} color={colors.teal} />
        </View>
        <View style={styles.flex}>
          <AppText variant="subhead">{title}</AppText>
          <AppText variant="small" color={colors.gray}>
            {detail}
          </AppText>
        </View>
        <AppText variant="captionStrong" color={colors.teal}>
          {m.rate.receipt}
        </AppText>
        <Icon name="chevronRight" size={12} color={colors.teal} />
      </Pressable>
      {open ? (
        <Sheet title={m.rate.receipt} onClose={() => setOpen(false)} footer={<Button variant="secondary" label={m.trips.done} onPress={() => setOpen(false)} />}>
          <KeyValue label={m.riding.code} value={booking.code} />
          <KeyValue label={m.rate.date} value={formatDate(from, i18n)} />
          {at(m.rate.from, pickup, from)}
          {at(m.rate.to, dropoff, to)}
          <KeyValue label={m.trips.route} value={`${ride.route.code} · ${nameOf(ride.route, language)}`} />
          <KeyValue label={ride.driver.firstName} value={`${ride.vehicle.make} ${ride.vehicle.model}${ride.vehicle.plate ? ` · ${ride.vehicle.plate}` : ''}`} />
          <Divider />
          <KeyValue label={`${m.riding.farePerSeat} · ${seatsText(booking.seats, m)}`} value={money(fare.farePerSeat)} />
          {fare.platformDiscount.amountMinor > 0 ? <KeyValue label={m.riding.discount} value={money({ ...fare.platformDiscount, amountMinor: -fare.platformDiscount.amountMinor })} /> : null}
          {fare.pickupSurcharge?.amountMinor ? <KeyValue label={m.riding.fromBlock} value={money(fare.pickupSurcharge)} /> : null}
          {fare.tax.amountMinor > 0 ? <KeyValue label={m.riding.tax} value={money(fare.tax)} /> : null}
          <KeyValue strong label={paidLabel(booking, m)} value={money(fare.payable)} />
          <AppText variant="caption" color={colors.gray}>
            {m.rate.receiptNote}
          </AppText>
        </Sheet>
      ) : null}
    </>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  pressed: { opacity: 0.7 },
  head: { gap: spacing.xs, marginTop: -spacing.md, marginBottom: spacing.xs },
  title: { fontSize: 24, lineHeight: 30 },
  rate: { alignItems: 'center', gap: spacing.md, padding: spacing.xl, borderRadius: radius.ticket, backgroundColor: colors.bg },
  wide: { alignSelf: 'stretch', gap: spacing.sm, marginTop: spacing.xs },
  stars: { flexDirection: 'row' },
  star: { width: touchTarget, height: touchTarget - 8, alignItems: 'center', justifyContent: 'center' },
  tags: { flexDirection: 'row', flexWrap: 'wrap', justifyContent: 'center', gap: 10 },
  tag: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
    minHeight: 38,
    paddingHorizontal: 14,
    borderRadius: 20,
    borderWidth: 1.5,
    borderColor: colors.line,
    backgroundColor: colors.white,
  },
  tagOn: { borderColor: colors.teal, backgroundColor: colors.tealBg },
  faded: { opacity: 0.45 },
  comment: {
    minHeight: 64,
    textAlignVertical: 'top',
    borderWidth: 1,
    borderColor: colors.line,
    borderRadius: radius.md,
    backgroundColor: colors.white,
    padding: 14,
    fontSize: typography.label.fontSize,
    color: colors.dark,
  },
  receipt: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: 68, padding: spacing.lg, borderRadius: radius.lg, borderWidth: 1, borderColor: colors.line, backgroundColor: colors.white },
  receiptIcon: { width: 36, height: 36, borderRadius: 18, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.tealBg },
});
