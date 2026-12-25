/** Scanning a rider's QR code. The PIN works without it, so every trouble with the camera leads back there. */
import { useRef, useState } from 'react';
import { Linking, Modal, StyleSheet, View } from 'react-native';
import { CameraView, useCameraPermissions } from 'expo-camera';
import { SafeAreaView } from 'react-native-safe-area-context';

import { AppText, Button } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { colors, radius, spacing } from '@/theme/tokens';

export function Scanner({ onCode, onClose }: { onCode: (payload: string) => void; onClose: () => void }) {
  const { m } = useI18n();
  const [permission, ask] = useCameraPermissions();
  const [failed, setFailed] = useState(false);
  // The camera reports the same code many times a second.
  const taken = useRef(false);
  const take = (payload: string) => {
    if (taken.current) return;
    taken.current = true;
    onCode(payload);
  };
  return (
    <Modal animationType="slide" onRequestClose={onClose}>
      <SafeAreaView style={styles.screen}>
        <AppText variant="heading" align="center" accessibilityRole="header">
          {m.run.scanTitle}
        </AppText>
        <View style={styles.frame}>
          {permission?.granted && !failed ? (
            <CameraView
              style={StyleSheet.absoluteFill}
              facing="back"
              barcodeScannerSettings={{ barcodeTypes: ['qr'] }}
              onBarcodeScanned={({ data }) => take(data)}
              onMountError={() => setFailed(true)}
            />
          ) : null}
          {failed ? (
            <AppText variant="body" align="center" color={colors.onTeal}>
              {m.run.noCamera}
            </AppText>
          ) : null}
        </View>
        {permission && !permission.granted ? (
          <>
            <AppText variant="body" align="center">
              {m.run.scanPermission}
            </AppText>
            <Button
              variant="secondary"
              icon="camera"
              label={permission.canAskAgain ? m.run.allowCamera : m.run.openSettings}
              onPress={() => void (permission.canAskAgain ? ask() : Linking.openSettings())}
            />
          </>
        ) : (
          <AppText variant="body" color={colors.gray} align="center">
            {m.run.scanHelp}
          </AppText>
        )}
        <Button variant="soft" label={m.run.usePin} onPress={onClose} />
      </SafeAreaView>
    </Modal>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.white, padding: spacing.xl, gap: spacing.lg, justifyContent: 'center' },
  frame: {
    width: '100%',
    aspectRatio: 1,
    borderRadius: radius.lg,
    overflow: 'hidden',
    backgroundColor: colors.dark,
    alignItems: 'center',
    justifyContent: 'center',
    padding: spacing.xl,
  },
});
