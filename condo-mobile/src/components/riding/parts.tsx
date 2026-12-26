/** Pieces of the passenger's ride and booking screens (Figma P03a–P08a, P13a–d). */
import { Pressable, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import type { SmartResult } from '@/api/alert-types';
import type { Booking, PassengerRideStop, TimelineRide } from '@/api/booking-types';
import { Notice } from '@/components/driver/parts';
import { Divider, Overline } from '@/components/trips/parts';
import { AppText, Card, Icon, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime, isoDateInAddis } from '@/lib/format';
import { serverNow } from '@/running/clock';
import { followable } from '@/riding/follow';
import { pillsOf } from '@/riding/pills';
import { awayText, bookingStatus, colourOf, conditionTitle, freeText, seatsText, walkText } from '@/riding/texts';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';
import { dayText, nameOf } from '@/trips/texts';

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

export function RideCard({ ride, now, anyTime, onPress }: { ride: SmartResult; now: Date; anyTime?: boolean; onPress: () => void }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const day = dayText(isoDateInAddis(ride.pickup.at), now, m, i18n);
  // Already on its way: its times are estimates, and a seat can only be asked for.
  const away = ride.enRoute ? awayText(ride.enRoute.waitingTimeMinutes, m) : null;
  const time = away ? interpolate(m.run.around, { time: formatTime(ride.pickup.at, i18n) }) : formatTime(ride.pickup.at, i18n);
  const pills = pillsOf(ride, m, language, anyTime);
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={`${away ? `${away}. ${m.join.ask}. ` : ''}${day}, ${time}. ${nameOf(ride.pickup, language)} – ${nameOf(ride.dropoff, language)}. ${formatMoney(ride.farePerSeat, language)} ${m.trips.perSeat}. ${freeText(ride.seatsAvailable, m)}${pills.map(({ label }) => `. ${label}`).join('')}`}
      onPress={onPress}>
      <Card style={styles.card}>
        {away ? <StatusPill icon="live" label={away} /> : null}
        <View style={styles.spreadTop}>
          <View style={styles.flex}>
            <AppText variant="title">{time}</AppText>
            <AppText variant="caption" color={colors.gray}>
              {away ? `${m.join.ask} · ${ride.route.code}` : `${day} · ${ride.route.code}`}
            </AppText>
          </View>
          <View style={styles.end}>
            <AppText variant="heading" color={colors.teal}>
              {formatMoney(ride.farePerSeat, language)}
            </AppText>
            <AppText variant="micro" color={colors.gray}>
              {m.trips.perSeat}
            </AppText>
          </View>
        </View>
        {ride.conditionalDeparture ? <StatusPill tone="amber" label={conditionTitle(ride.conditionalDeparture, m)} /> : null}
        {pills.length > 0 ? (
          <View style={styles.pills}>
            {pills.map(({ label, tone }) => (
              <StatusPill key={label} tone={tone} label={label} />
            ))}
          </View>
        ) : null}
        <Section from={ride.pickup} to={ride.dropoff} times={false} />
        <Divider />
        <View style={styles.spread}>
          <View style={styles.flex}>
            <AppText variant="captionStrong">{ride.driver.verified ? `${ride.driver.firstName} · ${m.riding.verified}` : ride.driver.firstName}</AppText>
            <Score rating={ride.driver.rating} />
            <AppText variant="caption" color={colors.gray}>
              {`${ride.vehicle.make} ${ride.vehicle.model} · ${colourOf(ride.vehicle, language)}`}
            </AppText>
          </View>
          <AppText variant="captionStrong" color={colors.teal}>
            {freeText(ride.seatsAvailable, m)}
          </AppText>
          <Icon name="chevronRight" size={16} color={colors.gray} />
        </View>
      </Card>
    </Pressable>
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
    <Pressable accessibilityRole="button" accessibilityLabel={`${time}. ${detail}. ${formatMoney(ride.farePerSeatFullRoute, language)}`} onPress={onPress} style={styles.departure}>
      <View style={styles.flex}>
        {ride.onTheWay ? <StatusPill icon="live" label={time} /> : <AppText variant="bodyStrong">{time}</AppText>}
        <AppText variant="caption" color={colors.gray}>
          {detail}
        </AppText>
      </View>
      <AppText variant="bodyStrong" color={colors.teal}>
        {formatMoney(ride.farePerSeatFullRoute, language)}
      </AppText>
      <Icon name="chevronRight" size={16} color={colors.gray} />
    </Pressable>
  );
}

export function useOpenBooking(): (booking: Booking) => void {
  const router = useRouter();
  return (booking) => router.push({ pathname: '/riding/booking/[id]', params: { id: booking.id } });
}

export function BookingCard({ booking, now, next }: { booking: Booking; now: Date; /** The next ride on Home: framed, with its day. */ next?: boolean }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const open = useOpenBooking();
  const status = bookingStatus(booking, m);
  const day = dayText(isoDateInAddis(booking.pickup.at), now, m, i18n);
  const time = formatTime(booking.pickup.at, i18n);
  const more =
    booking.status === 'PENDING_DRIVER_APPROVAL'
      ? m.follow.cardWaiting
      : booking.status === 'BOARDED'
        ? m.follow.cardAboard
        : followable(booking, serverNow())
          ? m.follow.card
          : booking.canRate
            ? m.rate.prompt
            : null;
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={`${day}, ${time}. ${nameOf(booking.pickup, language)} – ${nameOf(booking.dropoff, language)}. ${status.label}${more ? `. ${more}` : ''}`}
      onPress={() => open(booking)}>
      <Card style={next ? styles.next : styles.card}>
        <View style={styles.spreadTop}>
          <View style={styles.flex}>
            <AppText variant="title">{time}</AppText>
            {next ? (
              <AppText variant="caption" color={colors.gray}>
                {day}
              </AppText>
            ) : null}
          </View>
          <StatusPill tone={status.tone} label={status.label} />
        </View>
        <Section from={booking.pickup} to={booking.dropoff} times={false} />
        <Divider />
        <View style={styles.spread}>
          <AppText variant="captionStrong" color={colors.gray} style={styles.flex}>
            {`${booking.code} · ${seatsText(booking.seats, m)}`}
          </AppText>
          <AppText variant="bodyStrong" color={colors.teal}>
            {formatMoney(booking.fare.payable, language)}
          </AppText>
        </View>
        {more ? (
          <View style={styles.more}>
            <Icon name={booking.canRate ? 'star' : booking.status === 'PENDING_DRIVER_APPROVAL' ? 'hourglass' : 'live'} size={18} color={colors.teal} />
            <AppText variant="captionStrong" color={colors.teal} style={styles.flex}>
              {more}
            </AppText>
            <Icon name="chevronRight" size={16} color={colors.teal} />
          </View>
        ) : null}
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

/** Said wherever a passenger can ask: who decides, how long it takes and that it costs nothing until then. */
export function JoinNote({ name }: { name?: string }) {
  const { m } = useI18n();
  return <Notice tone="warning" icon="hourglass" body={`${interpolate(m.join.note, { name: name ?? m.join.theDriver })} ${m.join.once}`} />;
}

/** Every stop of the ride as a line; the passenger's section stands out. */
export function StopsLine({ stops, from, to }: { stops: PassengerRideStop[]; from: number; to: number }) {
  const i18n = useI18n();
  const { m, language, clock } = i18n;
  return (
    <View>
      {stops.map((stop, i) => {
        const inside = stop.seq >= from && stop.seq <= to;
        const own = stop.seq === from || stop.seq === to;
        const instructions = (language === 'am' && stop.instructionsAm) || stop.instructionsEn;
        const detail = stop.seq === from ? [m.riding.youGetOn, instructions].filter(Boolean).join(' · ') : stop.seq === to ? m.riding.youGetOff : null;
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
              <AppText variant={own ? 'bodyStrong' : 'body'} color={own ? colors.dark : colors.gray}>
                {nameOf(stop, language)}
              </AppText>
              {detail ? (
                <AppText variant="caption" color={colors.gray}>
                  {detail}
                </AppText>
              ) : null}
            </View>
          </View>
        );
      })}
    </View>
  );
}

/** Heading of a card with a way to change what it shows. */
export function CardHead({ title, action, onPress }: { title: string; action?: string; onPress?: () => void }) {
  return (
    <View style={styles.spread}>
      <View style={styles.flex}>
        <Overline>{title}</Overline>
      </View>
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
  end: { alignItems: 'flex-end' },
  pills: { flexDirection: 'row', flexWrap: 'wrap', gap: spacing.xs + spacing.xxs },
  card: { gap: spacing.md },
  next: { gap: spacing.md, borderWidth: 1.5, borderColor: colors.teal },
  score: { flexDirection: 'row', alignItems: 'center', gap: spacing.xs },
  more: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm, backgroundColor: colors.tealBg, borderRadius: radius.sm, padding: spacing.sm },
  spread: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  spreadTop: { flexDirection: 'row', alignItems: 'flex-start', gap: spacing.md },
  section: { gap: spacing.sm },
  sectionRow: { flexDirection: 'row', gap: spacing.md },
  markSlot: { height: 21, justifyContent: 'center' },
  mark: { width: 12, height: 12, borderRadius: 6, borderWidth: 3, borderColor: colors.teal, backgroundColor: colors.white },
  markEnd: { borderRadius: 2, borderColor: colors.amber, backgroundColor: colors.amber },
  departure: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: touchTarget + spacing.md, paddingVertical: spacing.sm },
  stop: { flexDirection: 'row', gap: spacing.md, minHeight: 40 },
  stopTime: { width: 42, alignSelf: 'center' },
  /** "10:45 afternoon" goes on two lines. */
  stopTimeWide: { width: 70, alignSelf: 'center' },
  stopText: { flex: 1, justifyContent: 'center', paddingVertical: spacing.xs },
  rail: { width: 12, alignItems: 'center' },
  line: { flex: 1, width: 3, backgroundColor: colors.line },
  lineOn: { backgroundColor: colors.teal },
  hidden: { opacity: 0 },
  pass: { width: 8, height: 8, borderRadius: radius.pill, backgroundColor: colors.line },
  passOn: { backgroundColor: colors.teal },
  count: { minWidth: 28 },
});
