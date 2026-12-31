/** The ticket of a booking (Figma 18:2): the code to show, where to get on and off, and with whom. */
import { useState } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';

import type { Booking } from '@/api/booking-types';
import { Overline } from '@/components/trips/parts';
import { AppText, Avatar, Plate } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatMoney, formatTime, isoDateInAddis } from '@/lib/format';
import { pickupName } from '@/riding/block';
import { colourOf, seatsText } from '@/riding/texts';
import { colors, radius, shadow, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useNow } from '@/trips/hooks';
import { dayText, nameOf } from '@/trips/texts';

import { PassSheet } from './pass-sheet';
import { QrCode } from './qr-code';

const QR = 92;

export function Ticket({ booking, lifted }: { booking: Booking; /** Over the teal of a new booking. */ lifted?: boolean }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const now = useNow();
  const dev = useDevParams();
  const [showing, setShowing] = useState(dev.open === 'pass');
  const { boarding, blockPickup, pickup, dropoff, ride } = booking;
  const instructions = (language === 'am' && pickup.instructionsAm) || pickup.instructionsEn;
  const minutes = Math.round((Date.parse(dropoff.at) - Date.parse(pickup.at)) / 60_000);
  const open = booking.status === 'CONFIRMED';
  return (
    <View style={[styles.ticket, lifted && shadow.sheet, lifted && styles.lifted]}>
      <View style={styles.top}>
        <View style={styles.flex}>
          <View accessible>
            <Overline>{m.riding.code}</Overline>
            <AppText variant="display" selectable numberOfLines={1} adjustsFontSizeToFit style={styles.code}>
              {booking.code}
            </AppText>
          </View>
          {boarding ? (
            <>
              <AppText variant="small" color={colors.gray}>
                {m.riding.showAtPickup}
              </AppText>
              <View style={styles.pin} accessible accessibilityLabel={`${m.riding.pin}: ${[...boarding.pin].join(' ')}`}>
                <AppText variant="microStrong" color={colors.teal}>
                  {m.riding.pin}
                </AppText>
                <AppText variant="bodyStrong" color={colors.teal} style={styles.digits}>
                  {boarding.pin}
                </AppText>
              </View>
            </>
          ) : null}
        </View>
        {boarding ? (
          <Pressable accessibilityRole="button" accessibilityLabel={m.follow.pinShow} hitSlop={8} onPress={() => setShowing(true)} style={({ pressed }) => pressed && styles.pressed}>
            <QrCode payload={boarding.qrPayload} label={m.riding.qrLabel} size={QR} />
          </Pressable>
        ) : null}
      </View>

      <View style={styles.tear}>
        <View style={[styles.notch, styles.notchLeft]} />
        <View style={styles.dashes}>
          {Array.from({ length: DASHES }, (_, i) => (
            <View key={i} style={styles.dash} />
          ))}
        </View>
        <View style={[styles.notch, styles.notchRight]} />
      </View>

      <View style={styles.bottom}>
        <Stop
          label={`${m.riding.pickup} · ${dayText(isoDateInAddis(pickup.at), now, m, i18n)}`}
          title={`${pickupName(booking, language)} · ${formatTime(pickup.at, i18n)}`}
          detail={[
            open ? interpolate(blockPickup ? m.riding.beOutside : m.riding.beAtStop, { time: formatTime(pickup.at, i18n) }) : null,
            blockPickup ? interpolate(m.riding.blockNear, { stop: nameOf(pickup, language) }) : lifted ? null : instructions,
          ]
            .filter(Boolean)
            .join(' · ')}
        />
        <Stop
          end
          label={m.riding.dropoff}
          title={`${nameOf(dropoff, language)} · ~${formatTime(dropoff.at, i18n)}`}
          detail={interpolate(m.riding.routeMinutes, { code: ride.route.code, minutes })}
        />
        <View style={styles.line} />
        <View style={styles.driver}>
          <Avatar name={ride.driver.firstName} photoId={ride.driver.photoId} size={36} />
          <View style={styles.flex}>
            <AppText variant="captionStrong">{`${ride.driver.firstName} · ${ride.vehicle.make} ${ride.vehicle.model}`}</AppText>
            <AppText variant="small" color={colors.gray}>
              {[lifted ? null : colourOf(ride.vehicle, language), seatsText(booking.seats, m), formatMoney(booking.fare.payable, language), booking.paymentMethod === 'CASH' ? m.riding.cashShort : m.trips.paymentGateway].filter(Boolean).join(' · ')}
            </AppText>
          </View>
          {/* The server sends it once the booking is confirmed, not for a request. */}
          {ride.vehicle.plate ? <Plate text={ride.vehicle.plate} /> : null}
        </View>
      </View>
      {showing && boarding ? <PassSheet boarding={boarding} onClose={() => setShowing(false)} /> : null}
    </View>
  );
}

function Stop({ label, title, detail, end }: { label: string; title: string; detail: string; end?: boolean }) {
  return (
    <View style={styles.stop} accessible>
      <View style={[styles.bar, end && styles.barEnd]} />
      <View style={styles.flex}>
        <Overline>{label}</Overline>
        <AppText variant="bodyStrong">{title}</AppText>
        {detail ? (
          <AppText variant="small" color={colors.gray}>
            {detail}
          </AppText>
        ) : null}
      </View>
    </View>
  );
}

const NOTCH = 20;
const DASHES = 28;

const styles = StyleSheet.create({
  flex: { flex: 1 },
  pressed: { opacity: 0.7 },
  ticket: { borderRadius: radius.ticket, backgroundColor: colors.white },
  lifted: { shadowOffset: { width: 0, height: 6 } },
  top: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, paddingLeft: spacing.xl, paddingRight: spacing.md, paddingTop: spacing.lg, paddingBottom: spacing.sm },
  code: { letterSpacing: 0.5 },
  pin: { flexDirection: 'row', alignItems: 'center', alignSelf: 'flex-start', gap: spacing.sm, marginTop: spacing.sm, paddingHorizontal: 10, paddingVertical: spacing.xs, borderRadius: radius.sm, backgroundColor: colors.tealBg },
  digits: { fontWeight: '700', letterSpacing: 2, marginRight: -2 },
  tear: { height: NOTCH, justifyContent: 'center', overflow: 'hidden' },
  dashes: { flexDirection: 'row', justifyContent: 'space-between', marginHorizontal: spacing.xl },
  dash: { width: 6, height: 1.5, backgroundColor: colors.line },
  notch: { position: 'absolute', width: NOTCH, height: NOTCH, borderRadius: NOTCH / 2, backgroundColor: colors.bg },
  notchLeft: { left: -NOTCH / 2 },
  notchRight: { right: -NOTCH / 2 },
  bottom: { gap: 14, paddingHorizontal: spacing.xl, paddingTop: spacing.sm, paddingBottom: spacing.xl },
  stop: { flexDirection: 'row', gap: spacing.md },
  bar: { width: 4, borderRadius: 2, backgroundColor: colors.teal },
  barEnd: { backgroundColor: colors.amber },
  line: { height: 1, backgroundColor: colors.line },
  driver: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
});
