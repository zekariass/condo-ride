import { useCallback, useEffect, useState } from 'react';
import { useLocalSearchParams, useRouter } from 'expo-router';

import { PhoneField, SignInScreen } from '@/components/sign-in';
import { AppText, Button } from '@/components/ui';
import { useI18n } from '@/i18n/i18n';
import { cleanPhoneInput, formatNational, normalisePhone } from '@/lib/phone';
import { driveIntent } from '@/session/drive-intent';
import { signInErrorMessage, signInFlow } from '@/session/sign-in-flow';
import { colors } from '@/theme/tokens';

/** P02a Sign in — phone number (Figma 40:2). Sends the code, then opens the verify step. */
export default function PhoneScreen() {
  const { m } = useI18n();
  const router = useRouter();
  // Development builds only: `…/--/phone?phone=0911234567` fills and sends (simulator checks without typing);
  // `&drive=1` acts as if "I want to drive" had been chosen on the welcome screen.
  const { phone: devPhone, drive: devDrive } = useLocalSearchParams<{ phone?: string; drive?: string }>();
  const [digits, setDigits] = useState(() => {
    if (__DEV__ && devPhone) return cleanPhoneInput(devPhone).replace(/^0/, '');
    const previous = signInFlow.current()?.phone;
    return previous ? previous.slice(4) : '';
  });
  const [focused, setFocused] = useState(true);
  const [showInvalid, setShowInvalid] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const e164 = normalisePhone(digits);

  const send = useCallback(
    async (value: string, devAutofill = false) => {
      const phone = normalisePhone(value);
      if (!phone) {
        setShowInvalid(true);
        return;
      }
      setBusy(true);
      setError(null);
      try {
        await signInFlow.requestCode(phone);
        router.push(devAutofill ? { pathname: '/verify', params: { autofill: '1' } } : '/verify');
      } catch (e) {
        setError(signInErrorMessage(e, m));
      } finally {
        setBusy(false);
      }
    },
    [m, router],
  );

  useEffect(() => {
    if (!__DEV__ || !devPhone) return;
    if (devDrive) driveIntent.set(true);
    const value = cleanPhoneInput(devPhone).replace(/^0/, '');
    const timer = setTimeout(() => void send(value, true), 300);
    return () => clearTimeout(timer);
    // Only when the link is opened.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [devPhone]);

  const invalid = showInvalid && !e164;

  return (
    <SignInScreen title={m.signIn.phoneTitle} subtitle={m.signIn.phoneSubtitle}>
      <PhoneField
        value={formatNational(digits)}
        onChangeText={(text) => {
          // The field holds national digits after the fixed +251; a habitual leading 0 is dropped.
          setDigits(cleanPhoneInput(text).replace(/^0/, ''));
          setShowInvalid(false);
          setError(null);
        }}
        onSubmitEditing={() => void send(digits)}
        focused={focused}
        onFocus={() => setFocused(true)}
        onBlur={() => {
          setFocused(false);
          if (digits.length > 0) setShowInvalid(true);
        }}
        invalid={invalid}
        autoFocus
      />
      <AppText variant="caption" color={invalid || error ? colors.danger : colors.gray} accessibilityLiveRegion="polite">
        {error ?? (invalid ? m.signIn.phoneInvalid : m.signIn.phoneExample)}
      </AppText>
      <Button label={m.signIn.sendCode} onPress={() => void send(digits)} disabled={!e164} loading={busy} />
      <AppText variant="micro" color={colors.gray}>
        {m.signIn.terms}
      </AppText>
    </SignInScreen>
  );
}
