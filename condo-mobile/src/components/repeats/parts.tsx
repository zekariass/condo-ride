/** Pieces of the repeating bookings (Figma P16a–d, P08b, P13e). */
import { useState, type ReactNode } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import type { Booking } from '@/api/booking-types';
import type { Repeat, RepeatDay, RepeatStop } from '@/api/repeat-types';
import { DateSheet } from '@/components/driver/date-sheet';
import { Notice } from '@/components/driver/parts';
import { StopMark } from '@/components/riding/parts';
import { LinkCard, OptionRow } from '@/components/trips/parts';
import { AppText, Button, Card, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { isoDateInAddis } from '@/lib/format';
import type { Released } from '@/repeats/days';
import { cardLine, releasedText, repeatStatus, stayingTexts, whenText, type Tone } from '@/repeats/texts';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { fullDay, nameOf } from '@/trips/texts';

export interface RepeatFrom {
  rideId: string;
  pickup: string;
  dropoff: string;
  seats: number;
  /** Monday to Friday is what they asked for. */
  weekdays?: boolean;
}

export function useRepeatForm() {
  const router = useRouter();
  return ({ seats, weekdays, ...from }: RepeatFrom) => router.push({ pathname: '/riding/repeat/new', params: { ...from, seats: String(seats), ...(weekdays ? { weekdays: '1' } : {}) } });
}

const fromBooking = ({ ride, pickup, dropoff, seats }: Booking): RepeatFrom => ({ rideId: ride.id, pickup: pickup.placeId, dropoff: dropoff.placeId, seats });

/** On a ride that belongs to a driver's repeating trip. */
export function RepeatLink({ from, outlined }: { from: RepeatFrom; outlined?: boolean }) {
  const { m } = useI18n();
  const open = useRepeatForm();
  return <LinkCard outlined={outlined} icon="repeat" title={m.repeat.title} detail={m.repeat.linkBody} onPress={() => open(from)} />;
}

/** On a booking: the way to repeat it, or to what it is a day of. */
export function BookingRepeat({ booking }: { booking: Booking }) {
  const { m } = useI18n();
  const router = useRouter();
  const { recurringBookingId } = booking;
  if (recurringBookingId) {
    return <LinkCard icon="repeat" title={m.repeat.partOf} detail={m.repeat.partOfBody} onPress={() => router.push({ pathname: '/riding/repeat/[id]', params: { id: recurringBookingId } })} />;
  }
  return booking.repeatable ? <RepeatLink from={fromBooking(booking)} /> : null;
}

/** The same right after booking, when they are most likely to want it. */
export function RepeatOffer({ booking }: { booking: Booking }) {
  const { m } = useI18n();
  const open = useRepeatForm();
  if (!booking.repeatable || booking.recurringBookingId) return <BookingRepeat booking={booking} />;
  return (
    <View style={styles.offer}>
      <AppText variant="bodyStrong" color={colors.tealDark}>
        {m.repeat.offer}
      </AppText>
      <AppText variant="caption" color={colors.tealDark}>
        {m.repeat.offerBody}
      </AppText>
      <Button variant="secondary" label={m.repeat.title} onPress={() => open(fromBooking(booking))} />
    </View>
  );
}

/** Where they get on and off, the same every day. */
export function Way({ pickup, dropoff }: { pickup: RepeatStop; dropoff: RepeatStop }) {
  const { m, language } = useI18n();
  return (
    <View style={styles.way}>
      {[pickup, dropoff].map((stop, i) => (
        <View key={stop.placeId} style={styles.stop} accessible accessibilityLabel={`${i ? m.riding.getOff : m.riding.getOn}: ${nameOf(stop, language)}`}>
          <StopMark end={i === 1} />
          <AppText variant="bodyStrong" style={styles.flex}>
            {nameOf(stop, language)}
          </AppText>
        </View>
      ))}
    </View>
  );
}

/** A day with what is the matter with it. `onOpen`: its booking. */
export function DayRow({ day, label, tone, detail, onOpen, children }: { day: RepeatDay; label: string; tone: Tone; detail: string; onOpen?: () => void; children?: ReactNode }) {
  const i18n = useI18n();
  const { m } = i18n;
  const date = fullDay(day.date, i18n);
  return (
    <View style={styles.day}>
      <Pressable
        accessible
        accessibilityRole={onOpen ? 'button' : undefined}
        accessibilityHint={onOpen ? m.repeat.openBooking : undefined}
        accessibilityLabel={[date, label, detail].filter(Boolean).join('. ')}
        disabled={!onOpen}
        onPress={onOpen}
        style={({ pressed }) => [styles.dayText, pressed && styles.pressed]}>
        <View style={styles.dayName}>
          <AppText variant="bodyStrong">{date}</AppText>
          {detail ? (
            <AppText variant="caption" color={colors.gray}>
              {detail}
            </AppText>
          ) : null}
        </View>
        <View>
          <StatusPill tone={tone} label={label} />
        </View>
      </Pressable>
      {children}
    </View>
  );
}

/** Until it is stopped, or a last day. `min` and `max`: the days that can be the last. */
export function UntilChoice({ until, min, max, onChange }: { until: string | null; min: string; max?: string | null; onChange: (until: string | null) => void }) {
  const i18n = useI18n();
  const { m } = i18n;
  const dev = useDevParams();
  const [picking, setPicking] = useState(dev.open === 'date');
  return (
    <View style={styles.until} accessibilityRole="radiogroup">
      <OptionRow title={m.repeat.noEnd} detail={max ? interpolate(m.repeat.driverEnd, { day: fullDay(max, i18n) }) : m.repeat.noEndHelp} selected={until === null} onPress={() => onChange(null)} />
      <OptionRow title={m.repeat.lastDay} detail={until ? fullDay(until, i18n) : undefined} selected={until !== null} onPress={() => setPicking(true)} />
      {picking ? (
        <DateSheet
          title={m.repeat.lastDayTitle}
          value={until ?? undefined}
          min={min}
          max={max ?? undefined}
          onSelect={(date) => {
            setPicking(false);
            onChange(date);
          }}
          onClose={() => setPicking(false)}
        />
      ) : null}
    </View>
  );
}

/** What a change does to the days already booked. */
export function ReleaseNotes({ released }: { released: Released }) {
  const i18n = useI18n();
  const { m } = i18n;
  const cancels = releasedText(released, m);
  return (
    <>
      {cancels ? <AppText variant="body">{cancels}</AppText> : null}
      {stayingTexts(released, m, i18n).map(({ title, body }) => (
        <Notice key={title} tone="warning" title={title} body={body} />
      ))}
    </>
  );
}

/** In My rides. */
export function RepeatCard({ repeat }: { repeat: Repeat }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const status = repeatStatus(repeat.status, m);
  const way = `${nameOf(repeat.pickup, language)} → ${nameOf(repeat.dropoff, language)}`;
  const when = `${whenText(repeat, m, i18n)} · ${interpolate(m.repeat.withName, { name: repeat.driver.firstName })}`;
  const line = cardLine(repeat, m, i18n);
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={[m.repeat.running, way, when, status.label, line.text].join('. ')}
      onPress={() => router.push({ pathname: '/riding/repeat/[id]', params: { id: repeat.id } })}>
      <Card style={styles.card}>
        <View style={styles.head}>
          <AppText variant="heading" style={styles.headText}>
            {way}
          </AppText>
          <StatusPill tone={status.tone} label={status.label} />
        </View>
        <AppText variant="caption" color={colors.gray}>
          {when}
        </AppText>
        <AppText variant="caption" color={line.attention ? colors.amberDark : colors.teal}>
          {line.text}
        </AppText>
      </Card>
    </Pressable>
  );
}

export const todayInAddis = () => isoDateInAddis(new Date());

const styles = StyleSheet.create({
  flex: { flex: 1 },
  pressed: { opacity: 0.6 },
  offer: { gap: spacing.md, padding: spacing.lg, borderRadius: radius.lg, backgroundColor: colors.tealBg },
  way: { gap: spacing.sm },
  stop: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  day: { flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', justifyContent: 'flex-end', columnGap: spacing.md, minHeight: touchTarget },
  dayText: { flexGrow: 1, flexShrink: 1, flexBasis: 200, flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', gap: spacing.sm, paddingVertical: spacing.sm },
  dayName: { flexGrow: 1, flexShrink: 1, flexBasis: 110 },
  until: { gap: spacing.sm },
  card: { gap: spacing.xs },
  head: { flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', gap: spacing.sm },
  headText: { flexGrow: 1, flexShrink: 1, flexBasis: 160 },
});
