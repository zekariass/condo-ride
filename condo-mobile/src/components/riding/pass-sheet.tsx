/** The codes of a booking, large (Figma 78:301, 18:233). */
import { StyleSheet, View } from 'react-native';

import type { Booking } from '@/api/booking-types';
import { Divider, Sheet } from '@/components/trips/parts';
import { AppText, Button } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { colors } from '@/theme/tokens';

import { QrCode } from './qr-code';

/** PIN and QR large enough for the driver to read or scan. */
export function PassSheet({ boarding, onClose }: { boarding: NonNullable<Booking['boarding']>; onClose: () => void }) {
  const { m } = useI18n();
  return (
    <Sheet title={m.follow.passTitle} onClose={onClose} footer={<Button variant="secondary" label={m.trips.done} onPress={onClose} />}>
      <View style={styles.pass} accessible accessibilityLabel={`${m.riding.pin}: ${[...boarding.pin].join(' ')}`}>
        <AppText variant="caption" color={colors.gray}>
          {m.riding.pin}
        </AppText>
        <AppText variant="display" color={colors.teal} style={styles.digits}>
          {boarding.pin}
        </AppText>
      </View>
      <Divider />
      <QrCode payload={boarding.qrPayload} label={m.riding.qrLabel} />
      <AppText variant="caption" color={colors.gray} align="center">
        {m.riding.showDriver}
      </AppText>
    </Sheet>
  );
}

const styles = StyleSheet.create({
  pass: { alignItems: 'center' },
  digits: { letterSpacing: 8, marginRight: -8 },
});
