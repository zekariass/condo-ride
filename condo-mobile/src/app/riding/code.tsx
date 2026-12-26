import { useEffect, useEffectEvent, useState } from 'react';
import { useRouter } from 'expo-router';

import { ApiError } from '@/api/client';
import { enterCode, useRideCredit } from '@/api/rewards';
import { TextField } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { AppText, Button } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { cleanCode } from '@/rewards/texts';
import { colors } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';

const MAX_CODE = 20;

/** P19b The code of the person who invited somebody new (Figma 105:77). */
export default function CodeScreen() {
  return <Code key={useDevParams().link} />;
}

function Code() {
  const { m } = useI18n();
  const router = useRouter();
  const dev = useDevParams();
  const rides = useRideCredit().data?.invitation?.rides;
  const [code, setCode] = useState(__DEV__ && dev.press === 'use' ? (dev.open ?? 'condo 7kq2m') : '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | undefined>();

  const use = async () => {
    if (busy) return;
    const typed = cleanCode(code);
    setError(typed ? undefined : m.credit.codeMissing);
    if (!typed) return;
    setBusy(true);
    try {
      await enterCode(typed);
      router.dismissTo('/riding/credit');
    } catch (cause) {
      const unknown = cause instanceof ApiError && (cause.code === 'NOT_FOUND' || cause.code === 'VALIDATION_FAILED');
      setError(unknown ? m.credit.unknown : driverErrorMessage(cause, m));
      setBusy(false);
    }
  };

  const press = useEffectEvent(() => void use());
  const pressNow = __DEV__ && dev.press === 'use';
  useEffect(() => {
    if (!pressNow) return;
    const timer = setTimeout(press, 1500);
    return () => clearTimeout(timer);
  }, [pressNow]);

  return (
    <StepScreen title={m.credit.haveCode}>
      <TextField
        label={m.credit.who}
        value={code}
        onChangeText={setCode}
        maxLength={MAX_CODE}
        error={error}
        placeholder={m.credit.placeholder}
        autoCapitalize="characters"
        autoCorrect={false}
        autoComplete="off"
        returnKeyType="done"
        onSubmitEditing={() => void use()}
      />
      <AppText variant="caption" color={colors.gray}>
        {rides === undefined ? m.credit.codeHelpAny : rides === 1 ? m.credit.codeHelpOne : interpolate(m.credit.codeHelp, { count: rides })}
      </AppText>
      <Button variant="secondary" label={m.credit.use} loading={busy} onPress={() => void use()} />
    </StepScreen>
  );
}
