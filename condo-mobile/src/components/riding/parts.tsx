/** Pieces of the passenger's ride and booking screens (Figma P03a–P08a, P13a–d). */
import { Pressable, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import type { Booking, PassengerRideStop, TimelineRide } from '@/api/booking-types';
import { Divider, Overline } from '@/components/trips/parts';
import { AppText, Avatar, Button, Card, Icon, RouteLine, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime, isoDateInAddis } from '@/lib/format';
import { serverNow } from '@/running/clock';
import { pickupName } from '@/riding/block';
import { followable } from '@/riding/follow';
import { bookingStatus, carText, freeText, seatsText, walkText } from '@/riding/texts';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';
import { dayAndDate, dayText, nameOf } from '@/trips/texts';

/** The teal ring where the passenger gets on, the amber square where they get off. */
export function StopMark({ end }: { end?: boolean }) {
  return <View style={[styles.mark, end && styles.markEnd]} />;
}

interface End {
  nameEn: string;
  nameAm: string;
  at: string;
  walkMeters?: number | null;
}

/** Pickup and drop-off with their times and, from a search, the walk to each. */
export function Section({ from, to, times = true }: { from: End; to: End; times?: boolean }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  return (
    <View style={styles.section}>
      {[from, to].map((stop, i) => {
        const walk = walkText(stop.walkMeters, m);
        return (
          <View key={i} style={styles.sectionRow} accessible accessibilityLabel={`${i ? m.riding.getOff : m.riding.getOn}: ${nameOf(stop, language)}, ${formatTime(stop.at, i18n)}${walk ? `, ${walk}` : ''}`}>
            <View style={styles.markSlot}>
              <StopMark end={i === 1} />
            </View>
            <View style={styles.flex}>
              <AppText variant="bodyStrong">{nameOf(stop, language)}</AppText>
              {walk ? (
                <AppText variant="caption" color={colors.gray}>
                  {walk}
                </AppText>
              ) : null}
            </View>
            {times || i === 1 ? (
              <AppText variant="caption" color={colors.gray}>
                {formatTime(stop.at, i18n)}
              </AppText>
            ) : null}
          </View>
        );
      })}
    </View>
  );
}

export function DepartureRow({ ride, now, onPress }: { ride: TimelineRide; now: Date; onPress: () => void }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const day = isoDateInAddis(ride.departureAt);
  const time = ride.onTheWay ? m.join.onTheWay : formatTime(ride.departureAt, i18n);
  const detail = [
    ride.onTheWay ? interpolate(m.join.left, { time: formatTime(ride.departureAt, i18n) }) : day === isoDateInAddis(now) ? null : dayText(day, now, m, i18n),
    ride.onTheWay ? m.join.ask : null,
    freeText(ride.seatsAvailable, m),
    ride.departureCommitment === 'CONDITIONAL' ? m.riding.conditional : null,
  ].filter(Boolean).join(' · ');
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={`${time}. ${detail}. ${formatMoney(ride.farePerSeat, language)}`} onPress={onPress} style={styles.departure}>
      <View style={styles.flex}>
        {ride.onTheWay ? <StatusPill icon="live" label={time} /> : <AppText variant="bodyStrong">{time}</AppText>}
        <AppText variant="caption" color={colors.gray}>
          {detail}
        </AppText>
      </View>
      <AppText variant="bodyStrong" color={colors.teal}>
        {formatMoney(ride.farePerSeat, language)}
      </AppText>
      <Icon name="chevronRight" size={16} color={colors.gray} />
    </Pressable>
  );
}

export function useOpenBooking(): (booking: Booking) => void {
  const router = useRouter();
  return (booking) => router.push({ pathname: '/riding/booking/[id]', params: { id: booking.id } });
}

/** `days`: on which it repeats. `next`: the next ride on Home, framed. */
export function BookingCard({ booking, now, days, next }: { booking: Booking; now: Date; days?: string; next?: boolean }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const open = useOpenBooking();
  const status = bookingStatus(booking, m);
  const repeats = booking.status === 'CONFIRMED' && !!booking.recurringBookingId;
  const pill = repeats ? { tone: 'amber' as const, label: days ? `${m.riding.repeats} ${days}` : m.riding.repeats } : status;
  const day = isoDateInAddis(booking.pickup.at);
  const time = formatTime(booking.pickup.at, i18n);
  const { driver, vehicle } = booking.ride;
  const waiting = booking.status === 'PENDING_DRIVER_APPROVAL';
  const live = !waiting && (booking.status === 'BOARDED' || followable(booking, serverNow()));
  const more = waiting ? m.follow.cardWaiting : live ? null : booking.canRate ? m.rate.prompt : repeats ? m.riding.autoBooked : null;
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={[`${dayText(day, now, m, i18n)}, ${time}`, `${pickupName(booking, language)} – ${nameOf(booking.dropoff, language)}`, status.label, repeats ? pill.label : null, live ? m.follow.card : more, formatMoney(booking.fare.payable, language)].filter(Boolean).join('. ')}
      onPress={() => open(booking)}
      style={({ pressed }) => pressed && styles.pressed}>
      <Card style={next ? styles.next : styles.card}>
        <View style={styles.spreadTop}>
          <View style={styles.flex}>
            <Overline>{dayAndDate(day, now, m, i18n)}</Overline>
            <AppText variant="figure">{time}</AppText>
          </View>
          <StatusPill dot tone={pill.tone} label={pill.label} />
        </View>
        <RouteLine
          from={pickupName(booking, language)}
          to={nameOf(booking.dropoff, language)}
          aside={
            <AppText variant="subhead" color={colors.teal}>
              {formatMoney(booking.fare.payable, language)}
            </AppText>
          }
        />
        <Divider />
        <View style={styles.foot}>
          {more ? <Icon name={waiting ? 'hourglass' : booking.canRate ? 'star' : 'repeat'} size={18} color={booking.canRate ? colors.teal : colors.gray} /> : <Avatar name={driver.firstName} photoId={driver.photoId} size={32} />}
          <AppText variant={booking.canRate && more ? 'smallStrong' : 'small'} color={booking.canRate && more ? colors.teal : colors.gray} style={styles.flex}>
            {more ?? [driver.firstName, carText(vehicle, language), booking.seats > 1 ? seatsText(booking.seats, m) : null].filter(Boolean).join(' · ')}
          </AppText>
          {live ? <Button small variant="secondary" label={m.riding.track} onPress={() => open(booking)} /> : <Icon name="chevronRight" size={14} color={colors.gray} />}
        </View>
      </Card>
    </Pressable>
  );
}

/** The driver's average; absent until there are enough ratings. */
export function Score({ rating }: { rating?: number | null }) {
  const { m } = useI18n();
  if (rating == null) return null;
  const score = rating.toFixed(1);
  return (
    <View style={styles.score} accessible accessibilityLabel={interpolate(m.rate.score, { score })}>
      <Icon name="starFull" size={13} color={colors.amberDark} />
      <AppText variant="captionStrong">{score}</AppText>
    </View>
  );
}

/** Every stop of the ride as a line; the passenger's section stands out (Figma 17:2). */
export function StopsLine({ stops, from, to }: { stops: PassengerRideStop[]; from: number; to: number }) {
  const i18n = useI18n();
  const { m, language, clock } = i18n;
  return (
    <View>
      {stops.map((stop, i) => {
        const inside = stop.seq >= from && stop.seq <= to;
        const own = stop.seq === from || stop.seq === to;
        const instructions = stop.seq === from ? (language === 'am' && stop.instructionsAm) || stop.instructionsEn : null;
        return (
          <View key={stop.seq} style={styles.stop} accessible>
            <AppText variant="captionStrong" color={colors.gray} style={clock === 'ethiopian' ? styles.stopTimeWide : styles.stopTime}>
              {formatTime(i === stops.length - 1 || stop.seq === to ? stop.plannedArrivalAt : stop.plannedDepartureAt, i18n)}
            </AppText>
            <View style={styles.rail}>
              <View style={[styles.line, i === 0 && styles.hidden, stop.seq > from && stop.seq <= to && styles.lineOn]} />
              {own ? <StopMark end={stop.seq === to} /> : <View style={[styles.pass, inside && styles.passOn]} />}
              <View style={[styles.line, i === stops.length - 1 && styles.hidden, stop.seq >= from && stop.seq < to && styles.lineOn]} />
            </View>
            <View style={styles.stopText}>
              <AppText variant={own ? 'labelStrong' : 'label'} color={inside ? colors.dark : colors.gray} style={own ? null : styles.regular}>
                {nameOf(stop, language)}
              </AppText>
              {instructions ? (
                <AppText variant="small" color={colors.gray}>
                  {instructions}
                </AppText>
              ) : null}
            </View>
            {own ? <StatusPill tone={stop.seq === to ? 'amber' : 'teal'} label={stop.seq === to ? m.riding.dropoff : m.riding.pickup} /> : null}
          </View>
        );
      })}
    </View>
  );
}

/** Heading of a part of a sheet or card, with a way to change what it shows. */
export function PartHead({ title, action, onPress }: { title: string; action?: string; onPress?: () => void }) {
  return (
    <View style={styles.spread}>
      <AppText variant="subhead" accessibilityRole="header" style={styles.flex}>
        {title}
      </AppText>
      {action ? (
        <Pressable accessibilityRole="button" accessibilityLabel={`${action}: ${title}`} hitSlop={14} onPress={onPress}>
          <AppText variant="captionStrong" color={colors.teal}>
            {action}
          </AppText>
        </Pressable>
      ) : null}
    </View>
  );
}

export function SeatsLine({ seats }: { seats: number }) {
  const { m } = useI18n();
  return (
    <AppText variant="title" align="center" style={styles.count} accessibilityLabel={seatsText(seats, m)}>
      {seats}
    </AppText>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.md },
  next: { gap: spacing.md, borderWidth: 1.5, borderColor: colors.teal },
  score: { flexDirection: 'row', alignItems: 'center', gap: spacing.xs },
  pressed: { opacity: 0.8 },
  foot: { flexDirection: 'row', alignItems: 'center', gap: 10, minHeight: 36 },
  spread: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  spreadTop: { flexDirection: 'row', alignItems: 'flex-start', gap: spacing.md },
  section: { gap: spacing.sm },
  sectionRow: { flexDirection: 'row', gap: spacing.md },
  markSlot: { height: 21, justifyContent: 'center' },
  mark: { width: 12, height: 12, borderRadius: 6, borderWidth: 3, borderColor: colors.teal, backgroundColor: colors.white },
  markEnd: { borderRadius: 2, borderColor: colors.amber, backgroundColor: colors.amber },
  departure: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: touchTarget + spacing.md, paddingVertical: spacing.sm },
  regular: { fontWeight: '400' },
  stop: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: 32 },
  stopTime: { width: 40 },
  /** "10:45 afternoon" goes on two lines. */
  stopTimeWide: { width: 70 },
  stopText: { flex: 1, justifyContent: 'center', paddingVertical: spacing.xs },
  rail: { width: 12, alignSelf: 'stretch', alignItems: 'center' },
  line: { flex: 1, width: 3, backgroundColor: colors.line },
  lineOn: { backgroundColor: colors.teal },
  hidden: { opacity: 0 },
  pass: { width: 8, height: 8, borderRadius: radius.pill, backgroundColor: colors.line },
  passOn: { backgroundColor: colors.teal },
  count: { minWidth: 28 },
});
