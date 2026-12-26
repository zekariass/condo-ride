import { useEffect, useEffectEvent, useRef, useState } from 'react';
import { Linking, Pressable, StyleSheet } from 'react-native';
import * as Crypto from 'expo-crypto';
import { Redirect, useLocalSearchParams, useRouter } from 'expo-router';

import { useAppConfig } from '@/api/queries';
import { conversationChanged, MAX_TEXT, supportApi, type NewSupportCase, type SupportTopic } from '@/api/support';
import { Notice, TextField } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { AboutTrip, useRole, type About } from '@/components/support/parts';
import { AppText, Button, Icon } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { emergencyNumbers } from '@/safety/numbers';
import { isSafety, sendOnce, topicOf, type Attempt } from '@/support/help';
import { colors, spacing, touchTarget } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';

/** P18b Saying what happened (Figma 102:129). It becomes a conversation, which opens in its place. */
export default function NewRequestScreen() {
  const { topic: asked, booking, ride } = useLocalSearchParams<{ topic?: string; booking?: string; ride?: string }>();
  const { link } = useDevParams();
  const topic = topicOf(asked);
  if (!topic) return <Redirect href="/help" />;
  return <NewRequest key={link} topic={topic} about={{ ...(booking ? { booking } : {}), ...(ride ? { ride } : {}) }} />;
}

function NewRequest({ topic, about }: { topic: SupportTopic; about: About }) {
  const { m } = useI18n();
  const router = useRouter();
  const role = useRole(about);
  const dev = useDevParams();
  const [text, setText] = useState(__DEV__ && dev.press === 'send' ? m.support.example[topic] : '');
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const attempt = useRef<Attempt<unknown> | null>(null);

  const send = async () => {
    const message = text.trim();
    if (sending || !message) return;
    setSending(true);
    setError(null);
    const body: NewSupportCase = { topic, role, message, ...(about.booking ? { bookingId: about.booking } : {}), ...(about.ride ? { rideId: about.ride } : {}) };
    const outcome = await sendOnce(body, attempt.current, { newKey: () => Crypto.randomUUID(), send: ({ key }) => supportApi.open(body, key) });
    if (outcome.result === 'sent') {
      conversationChanged(outcome.conversation);
      return router.replace({ pathname: '/help/[id]', params: { id: outcome.conversation.supportCase.id } });
    }
    attempt.current = outcome.attempt;
    setSending(false);
    setError(outcome.attempt ? m.support.unknown : driverErrorMessage(outcome.error, m));
  };

  const press = useEffectEvent(() => void send());
  const pressNow = __DEV__ && dev.press === 'send';
  useEffect(() => {
    if (!pressNow) return;
    const timer = setTimeout(press, 1500);
    return () => clearTimeout(timer);
  }, [pressNow]);

  const safety = isSafety(topic);
  return (
    <StepScreen title={m.support.topic[topic]}>
      <AboutTrip {...about} />
      <TextField
        label={safety ? m.support.whatHappened : m.support.howHelp}
        value={text}
        onChangeText={setText}
        maxLength={MAX_TEXT}
        multiline
        placeholder={m.support.example[topic]}
        scrollEnabled={false}
        style={styles.text}
      />
      {safety ? <Notice icon="shield" body={m.support.safetyOnly} /> : null}
      {error ? <Notice tone="danger" body={error} /> : null}
      <Button variant="secondary" label={m.support.send} disabled={!text.trim()} loading={sending} onPress={() => void send()} />
      {safety ? <CallPolice /> : null}
    </StepScreen>
  );
}

function CallPolice() {
  const { m } = useI18n();
  const config = useAppConfig();
  const [failed, setFailed] = useState(false);
  const police = emergencyNumbers(config.data?.emergencyNumbers).find(({ key }) => key === 'police');
  if (!police) return null;
  return (
    <>
      <Pressable
        accessibilityRole="button"
        onPress={() => void Linking.openURL(`tel:${police.number}`).then(() => setFailed(false), () => setFailed(true))}
        style={({ pressed }) => [styles.police, pressed && styles.pressed]}>
        <Icon name="phone" size={18} color={colors.danger} />
        <AppText variant="bodyStrong" color={colors.danger}>
          {interpolate(m.support.dangerCall, { number: police.number })}
        </AppText>
      </Pressable>
      {failed ? <Notice tone="warning" body={m.safety.callFailed} /> : null}
    </>
  );
}

const styles = StyleSheet.create({
  text: { minHeight: 150, height: undefined, textAlignVertical: 'top', paddingVertical: spacing.md },
  police: { flexDirection: 'row', alignItems: 'center', justifyContent: 'center', gap: spacing.sm, minHeight: touchTarget },
  pressed: { opacity: 0.6 },
});
