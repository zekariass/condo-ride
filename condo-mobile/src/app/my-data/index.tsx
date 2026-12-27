import { useEffect, useEffectEvent, useState } from 'react';
import { StyleSheet, View } from 'react-native';
import { useRouter } from 'expo-router';

import { ApiError } from '@/api/client';
import { myDataApi } from '@/api/my-data';
import { Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { PrivacyRow } from '@/components/legal-links';
import { AppText, Button, Card, ListRow } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { useI18n } from '@/i18n/i18n';
import { clearCopies, shareCopy } from '@/my-data/copy';
import { colors, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';

/** P20a Your data (Figma 117:2): a copy to keep or send, the privacy policy, and the way out. */
export default function MyDataScreen() {
  const { m } = useI18n();
  const router = useRouter();
  const dev = useDevParams();
  const [making, setMaking] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // A copy that another app was still reading when it was shared.
  useEffect(clearCopies, []);

  const getCopy = async () => {
    if (making) return;
    setMaking(true);
    setError(null);
    try {
      await shareCopy(await myDataApi.copy(), m.myData.copyTitle);
    } catch (e) {
      setError(e instanceof ApiError ? driverErrorMessage(e, m) : m.myData.copyUnsaved);
    }
    setMaking(false);
  };

  const press = useEffectEvent(() => void getCopy());
  const pressNow = __DEV__ && dev.press === 'copy';
  useEffect(() => {
    if (!pressNow) return;
    const timer = setTimeout(press, 1500);
    return () => clearTimeout(timer);
  }, [pressNow]);

  return (
    <StepScreen title={m.myData.title}>
      <AppText variant="body" color={colors.gray}>
        {m.myData.intro}
      </AppText>
      <Card style={styles.card}>
        <View style={styles.text}>
          <AppText variant="bodyStrong">{m.myData.copyTitle}</AppText>
          <AppText variant="caption" color={colors.gray}>
            {m.myData.copyBody}
          </AppText>
        </View>
        {error ? <Notice tone="danger" body={error} /> : null}
        <Button variant="secondary" label={m.myData.getCopy} loading={making} onPress={() => void getCopy()} />
      </Card>
      <Card style={styles.list}>
        <PrivacyRow />
        <ListRow icon="close" tone="danger" label={m.myData.delete} onPress={() => router.push('/my-data/delete')} />
      </Card>
      <AppText variant="caption" color={colors.gray}>
        {m.myData.wrong}
      </AppText>
    </StepScreen>
  );
}

const styles = StyleSheet.create({
  card: { gap: spacing.md },
  text: { gap: spacing.xs },
  list: { padding: 0, overflow: 'hidden' },
});
