/** P01c (Figma 145:2): this version is older than the server supports. */
import { useState } from 'react';
import { Linking, Platform } from 'react-native';
import { StatusBar } from 'expo-status-bar';

import { useAppConfig } from '@/api/queries';
import { Notice } from '@/components/driver/parts';
import { Button } from '@/components/ui';
import { WelcomeScreen } from '@/components/welcome-screen';
import { interpolate, useI18n } from '@/i18n/i18n';
import { emergencyNumbers } from '@/safety/numbers';

export function UpdateApp() {
  const { m, language } = useI18n();
  const { data } = useAppConfig();
  const [failed, setFailed] = useState(false);
  // Until the app is in the store, the website says where to get it.
  const store = (Platform.OS === 'ios' ? data?.appStoreUrl : data?.playStoreUrl) ?? `${data?.websiteUrl}/${language}`;
  const police = emergencyNumbers(data?.emergencyNumbers)[0].number;
  return (
    <WelcomeScreen title={m.update.title} body={m.update.body}>
      <StatusBar style="light" />
      {failed ? <Notice tone="danger" body={m.update.failed} /> : null}
      <Button label={m.update.now} onPress={() => void Linking.openURL(store).then(() => setFailed(false), () => setFailed(true))} />
      <Button label={interpolate(m.update.danger, { number: police })} variant="outlineOnTeal" icon="phone" onPress={() => void Linking.openURL(`tel:${police}`).catch(() => undefined)} />
    </WelcomeScreen>
  );
}
