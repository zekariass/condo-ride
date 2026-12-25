/**
 * The boarding QR, drawn on this phone so that it also works without a network. `qrcode-generator` (MIT, no
 * dependencies, no native code) makes the picture itself; showing it as one image is far lighter than a view per square.
 */
import { StyleSheet, View } from 'react-native';
import { Image } from 'expo-image';
import createQrCode from 'qrcode-generator';

import { colors, spacing } from '@/theme/tokens';

const CELL = 8;

export function qrPicture(payload: string): string {
  const qr = createQrCode(0, 'M');
  qr.addData(payload, 'Byte');
  qr.make();
  // The standard asks for four empty squares around the code.
  return qr.createDataURL(CELL, CELL * 4);
}

export function QrCode({ payload, label, size = 232 }: { payload: string; label: string; size?: number }) {
  const uri = qrPicture(payload);
  return (
    <View style={styles.frame} accessible accessibilityRole="image" accessibilityLabel={label}>
      <Image source={{ uri }} style={{ width: size, height: size }} contentFit="contain" cachePolicy="none" />
    </View>
  );
}

const styles = StyleSheet.create({ frame: { alignSelf: 'center', backgroundColor: colors.white, padding: spacing.xs } });
