/** P11 The end of a ride: a rating that can be skipped, and what was paid (Figma 20:2). */
import { useState, useRef, useEffect, useEffectEvent } from 'react';
import { Pressable, StyleSheet, TextInput, View } from 'react-native';
import * as Crypto from 'expo-crypto';
import { useRouter } from 'expo-router';

import type { Booking, RatingTag } from '@/api/booking-types';
import { bookingApi, bookingChanged, useUserId } from '@/api/bookings';
import { Labelled, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { EmergencyTile, SosBanner } from '@/components/safety/parts';
import { GetHelp, TellMore } from '@/components/support/parts';
import { Divider, KeyValue } from '@/components/trips/parts';
import { AppText, Avatar, Button, Card, Icon } from '@/components/ui';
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

import { sameTrip } from './booking-parts';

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
  return (
    <StepScreen title={rating ? m.rate.arrived : m.riding.rideTitle} refreshControl={refreshControl}>
      <SosBanner rideId={booking.ride.id} />
      {stale ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
      <AppText variant="body" color={colors.gray}>
        {`${nameOf(booking.dropoff, language)} · ${formatTime(booking.droppedOffAt ?? booking.dropoff.at, i18n)}`}
      </AppText>
      {rating && userId ? (
        <RateCard
          key={dev.link}
          booking={booking}
          onRated={(next, tags) => {
            setGiven(next);
            setComplaint(complaintIn(tags));
            bookingChanged(userId, { ...booking, rating: { stars: next }, canRate: false });
          }}
          onClosed={() => bookingChanged(userId)}
        />
      ) : stars !== null ? (
        <Notice tone="success" icon="star" title={given ? m.rate.thanks : undefined} body={interpolate(m.rate.yours, { count: stars })} />
      ) : null}
      {complaint ? (
        <TellMore onPress={() => router.push(complaint.topic ? { pathname: '/help/new', params: { topic: complaint.topic, booking: booking.id } } : { pathname: '/help', params: { booking: booking.id } })} />
      ) : null}
      <Receipt booking={booking} />
      <Button
        variant="soft"
        icon="repeat"
        label={m.rate.again}
        onPress={() => router.push({ pathname: '/riding/results', params: { search: toParam(sameTrip(booking, new Date(), 3)) } })}
      />
      <GetHelp booking={booking.id} />
      {justOver(booking) ? <EmergencyTile rideId={booking.ride.id} /> : null}
    </StepScreen>
  );
}

const HELP_MS = 3 * 3_600_000;

/** Trouble does not always end with the ride. */
const justOver = (booking: Booking) => serverNow() - Date.parse(booking.droppedOffAt ?? booking.dropoff.at) < HELP_MS;

function RateCard({ booking, onRated, onClosed }: { booking: Booking; onRated: (stars: number, tags: RatingTag[]) => void; onClosed: () => void }) {
  const { m, language } = useI18n();
  const router = useRouter();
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
    <Card style={styles.rate}>
      <Avatar name={name} size={56} />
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
            <Icon name={i < stars ? 'starFull' : 'star'} size={34} color={i < stars ? colors.amber : colors.gray} />
          </Pressable>
        ))}
      </View>
      {stars > 0 ? (
        <>
          <AppText variant="bodyStrong" color={colors.amberDark}>
            {words[stars - 1]}
          </AppText>
          <AppText variant="caption" color={colors.gray}>
            {m.rate.tagsHelp}
          </AppText>
          <View style={styles.tags}>
            {tagsFor(stars).map((tag) => {
              const on = chosen.includes(tag);
              const full = !on && chosen.length >= MAX_TAGS;
              return (
                <Pressable
                  key={tag}
                  accessibilityRole="checkbox"
                  accessibilityState={{ checked: on, disabled: full }}
                  disabled={full}
                  onPress={() => setTags(toggleTag(chosen, tag))}
                  style={[styles.tag, on && styles.tagOn, full && styles.faded]}>
                  {on ? <Icon name="tick" size={14} color={colors.teal} /> : null}
                  <AppText variant="captionStrong" color={on ? colors.teal : colors.dark}>
                    {m.rate[tag]}
                  </AppText>
                </Pressable>
              );
            })}
          </View>
          <View style={styles.wide}>
            <Labelled label={m.rate.comment} help={interpolate(m.rate.privacy, { name })}>
              <TextInput
                accessibilityLabel={m.rate.comment}
                multiline
                maxLength={MAX_COMMENT}
                value={comment}
                onChangeText={setComment}
                placeholder={m.rate.commentExample}
                placeholderTextColor={colors.gray}
                style={[styles.comment, { fontFamily: language === 'am' ? fontFamily.ethiopic : fontFamily.latin }]}
              />
            </Labelled>
          </View>
        </>
      ) : null}
      {error ? (
        <AppText variant="caption" color={colors.danger} align="center" accessibilityRole="alert" accessibilityLiveRegion="polite">
          {error}
        </AppText>
      ) : null}
      <View style={styles.wide}>
        <Button variant="secondary" label={m.rate.submit} disabled={stars === 0} loading={sending} onPress={() => void send()} />
        <Button variant="ghost" label={m.rate.skip} disabled={sending} onPress={() => (router.canGoBack() ? router.back() : router.replace('/rides'))} />
      </View>
    </Card>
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
  const { fare, ride, pickup, dropoff } = booking;
  const money = (value: Booking['fare']['payable']) => formatMoney(value, language);
  const at = (label: string, stop: Booking['pickup'], time: string) => <KeyValue label={label} value={`${nameOf(stop, language)}, ${formatTime(time, i18n)}`} />;
  return (
    <Card style={styles.card}>
      <AppText variant="heading" accessibilityRole="header">
        {m.rate.receipt}
      </AppText>
      <KeyValue label={m.riding.code} value={booking.code} />
      <KeyValue label={m.rate.date} value={formatDate(booking.boardedAt ?? pickup.at, i18n)} />
      {at(m.rate.from, pickup, booking.boardedAt ?? pickup.at)}
      {at(m.rate.to, dropoff, booking.droppedOffAt ?? dropoff.at)}
      <KeyValue label={m.trips.route} value={`${ride.route.code} · ${nameOf(ride.route, language)}`} />
      <KeyValue label={ride.driver.firstName} value={`${ride.vehicle.make} ${ride.vehicle.model}${ride.vehicle.plate ? ` · ${ride.vehicle.plate}` : ''}`} />
      <Divider />
      <KeyValue label={`${m.riding.farePerSeat} · ${seatsText(booking.seats, m)}`} value={money(fare.farePerSeat)} />
      {fare.platformDiscount.amountMinor > 0 ? <KeyValue label={m.riding.discount} value={money({ ...fare.platformDiscount, amountMinor: -fare.platformDiscount.amountMinor })} /> : null}
      {fare.tax.amountMinor > 0 ? <KeyValue label={m.riding.tax} value={money(fare.tax)} /> : null}
      <KeyValue strong label={paidLabel(booking, m)} value={money(fare.payable)} />
      <AppText variant="caption" color={colors.gray}>
        {m.rate.receiptNote}
      </AppText>
    </Card>
  );
}

const styles = StyleSheet.create({
  card: { gap: spacing.md },
  rate: { gap: spacing.md, alignItems: 'center' },
  wide: { alignSelf: 'stretch', gap: spacing.xs },
  stars: { flexDirection: 'row' },
  star: { width: touchTarget + 4, height: touchTarget, alignItems: 'center', justifyContent: 'center' },
  tags: { flexDirection: 'row', flexWrap: 'wrap', justifyContent: 'center', gap: spacing.sm },
  tag: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.xs,
    minHeight: touchTarget - 4,
    paddingHorizontal: spacing.md,
    borderRadius: radius.pill,
    borderWidth: 1.5,
    borderColor: colors.line,
    backgroundColor: colors.white,
  },
  tagOn: { borderColor: colors.teal, backgroundColor: colors.tealBg },
  faded: { opacity: 0.45 },
  comment: {
    minHeight: 80,
    textAlignVertical: 'top',
    borderWidth: 1.5,
    borderColor: colors.line,
    borderRadius: radius.md,
    padding: spacing.md,
    fontSize: typography.body.fontSize,
    color: colors.dark,
  },
});
