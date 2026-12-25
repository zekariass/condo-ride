import { useState } from 'react';
import { Pressable, RefreshControl, ScrollView, StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { StatusBar } from 'expo-status-bar';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { ApiError } from '@/api/client';
import type { Booking, BookingEnd } from '@/api/booking-types';
import { useBooking, useUserId } from '@/api/bookings';
import { Loading, Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { CancelSheet } from '@/components/riding/cancel-sheet';
import { QrCode } from '@/components/riding/qr-code';
import { Divider, KeyValue, LoadFailed } from '@/components/trips/parts';
import { AppText, Button, Card, EmptyState, Icon, Plate, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime, isoDateInAddis } from '@/lib/format';
import { bookingStatus, cancelledText, colourOf, seatsText } from '@/riding/texts';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh, useNow, usePull } from '@/trips/hooks';
import { dayText, nameOf } from '@/trips/texts';

/**
 * One booking (Figma 78:301), and P08 right after it was made (`booked`, Figma 18:2, 78:251). Works from the copy on
 * this phone when there is no network, because that is where people stand at the stop.
 */
export default function BookingScreen() {
  const { m } = useI18n();
  const router = useRouter();
  const { id, booked } = useLocalSearchParams<{ id: string; booked?: 'now' | 'earlier' }>();
  const dev = useDevParams();
  const { query, booking } = useBooking(id);
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  const refreshControl = <RefreshControl {...pull} />;
  const missing = query.error instanceof ApiError && query.error.problem.status === 404;

  if (booking && !missing) {
    const details = <Details key={dev.link} booking={booking} stale={query.isError} />;
    if (booked && booking.status === 'CONFIRMED') {
      return (
        <Booked booking={booking} earlier={booked === 'earlier'} refreshControl={refreshControl}>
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
  const status = bookingStatus(booking.status, m);
  return (
    <View style={styles.row}>
      <StatusPill tone={status.tone} label={status.label} />
      <AppText variant="captionStrong" color={colors.gray} style={styles.flex}>
        {dayText(isoDateInAddis(booking.pickup.at), now, m, i18n)}
      </AppText>
    </View>
  );
}

function Booked({ booking, earlier, refreshControl, children }: {
  booking: Booking;
  earlier: boolean;
  refreshControl: React.ComponentProps<typeof ScrollView>['refreshControl'];
  children: React.ReactNode;
}) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const router = useRouter();
  const now = useNow();
  const { top, bottom } = useSafeAreaInsets();
  const close = () => router.dismissTo('/rides');
  return (
    <View style={styles.booked}>
      <StatusBar style="light" />
      <ScrollView contentContainerStyle={{ paddingBottom: spacing.xl + bottom }} refreshControl={refreshControl}>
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
          {children}
          <Button variant="secondary" label={m.riding.seeBookings} onPress={close} />
        </View>
      </ScrollView>
    </View>
  );
}

function Details({ booking, stale }: { booking: Booking; stale: boolean }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const userId = useUserId();
  const dev = useDevParams();
  const [cancelling, setCancelling] = useState(dev.open === 'cancel');
  const { vehicle, driver, route } = booking.ride;
  return (
    <>
      {stale ? <Notice tone="warning" icon="wifiOff" body={booking.boarding ? m.riding.offlineSaved : m.common.offline} /> : null}
      {booking.status === 'CANCELLED' ? <Notice tone="danger" icon="info" {...(booking.paymentMethod === 'CASH' ? { title: cancelledText(booking, m), body: m.riding.cancelledBody } : { body: cancelledText(booking, m) })} /> : null}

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
        <Divider />
        <View style={styles.row}>
          <View style={styles.flex}>
            <AppText variant="bodyStrong">{driver.firstName}</AppText>
            <AppText variant="caption" color={colors.gray}>
              {`${vehicle.make} ${vehicle.model} · ${colourOf(vehicle, language)}`}
            </AppText>
          </View>
          <Plate text={vehicle.plate} />
        </View>
      </Card>

      <Card style={styles.card}>
        <KeyValue label={m.trips.route} value={`${route.code} · ${nameOf(route, language)}`} />
        <KeyValue label={m.riding.seats} value={seatsText(booking.seats, m)} />
        <KeyValue label={m.trips.payment} value={booking.paymentMethod === 'CASH' ? m.riding.cash : m.trips.paymentGateway} />
        <Divider />
        <KeyValue strong label={booking.status === 'CONFIRMED' ? m.riding.youPay : m.riding.fare} value={formatMoney(booking.fare.payable, language)} />
      </Card>

      {booking.cancellable ? <Button variant="dangerOutline" label={m.riding.cancel} onPress={() => setCancelling(true)} /> : null}
      {cancelling && booking.cancellable && userId ? <CancelSheet booking={booking} userId={userId} onClose={() => setCancelling(false)} /> : null}
    </>
  );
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
