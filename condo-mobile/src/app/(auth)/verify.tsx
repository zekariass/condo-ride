import Constants from 'expo-constants';
import { Redirect, useLocalSearchParams, useNavigation, useRouter } from 'expo-router';
import { useCallback, useEffect, useEffectEvent, useRef, useState } from 'react';
import { Platform, Pressable, StyleSheet, TextInput, View, type TextInputInstance } from 'react-native';

import { api, clockOffset, resolveBaseUrl, unwrap } from '@/api/client';
import { useAppConfig } from '@/api/queries';
import { AgreeToTerms } from '@/components/legal-links';
import { PhoneField, SignInScreen } from '@/components/sign-in';
import { AppText } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatE164, formatNational } from '@/lib/phone';
import { useSession } from '@/session/session';
import { formatCountdown, secondsUntil, signInErrorMessage, signInFlow, type Challenge } from '@/session/sign-in-flow';
import { tokenStore } from '@/session/token-store';
import { colors, fontFamily, spacing, typography } from '@/theme/tokens';

/** P02 Sign in — verify (Figma 21:88): one box per digit, SMS autofill, resend countdown. */
export default function VerifyScreen() {
  const challenge = signInFlow.current();
  // Opened without a code request (for example after a reload): start from the phone step.
  if (!challenge) return <Redirect href="/phone" />;
  return <Verify initial={challenge} />;
}

function Verify({ initial }: { initial: Challenge }) {
  const { m, language } = useI18n();
  const router = useRouter();
  const { signIn } = useSession();
  const config = useAppConfig();
  const navigation = useNavigation();
  const input = useRef<TextInputInstance>(null);
  const [challenge, setChallenge] = useState(initial);
  const [code, setCode] = useState('');
  const [focused, setFocused] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [resendIn, setResendIn] = useState(() => secondsUntil(initial.resendAvailableAt, initial));
  const { autofill } = useLocalSearchParams<{ autofill?: string }>();

  useEffect(() => {
    const tick = () => setResendIn(secondsUntil(challenge.resendAvailableAt, challenge));
    tick();
    const timer = setInterval(tick, 1000);
    return () => clearInterval(timer);
  }, [challenge]);

  // Android closes the keyboard of the last screen while this one comes in, and does not open it for a field that has the focus.
  useEffect(() => {
    if (Platform.OS !== 'android') return;
    // An event of the native stack, which the type of `useNavigation` does not know.
    const stop = navigation.addListener('transitionEnd' as 'focus', () => {
      stop();
      input.current?.focus();
    });
    return stop;
  }, [navigation]);

  const policies = config.data?.policies;

  const verify = useCallback(
    async (value: string) => {
      if (!policies || busy) return;
      setBusy(true);
      setError(null);
      setNotice(null);
      try {
        const deviceId = await tokenStore.deviceId();
        const request = api.POST('/v1/auth/otp/verify', {
          body: {
            challengeId: challenge.challengeId,
            code: value,
            deviceId,
            platform: Platform.OS === 'ios' ? 'IOS' : 'ANDROID',
            appVersion: Constants.expoConfig?.version ?? null,
            language,
            termsVersion: policies.termsVersion,
            privacyVersion: policies.privacyVersion,
          },
        });
        const result = await unwrap(request);
        signInFlow.finish();
        // The route guards move to the passenger screens once the session is signed in.
        await signIn(result, clockOffset((await request).response));
      } catch (e) {
        setError(signInErrorMessage(e, m));
        setCode('');
        setBusy(false);
        input.current?.focus();
      }
    },
    [busy, challenge.challengeId, language, m, policies, signIn],
  );

  const onChange = (text: string) => {
    const digits = text.replace(/\D/g, '').slice(0, challenge.codeLength);
    setCode(digits);
    if (digits.length > 0) setError(null);
    if (digits.length === challenge.codeLength) void verify(digits);
  };

  const resend = async () => {
    setError(null);
    setNotice(null);
    try {
      const next = await signInFlow.requestCode(challenge.phone);
      setChallenge(next);
      setCode('');
      setNotice(m.signIn.resent);
      input.current?.focus();
    } catch (e) {
      setError(signInErrorMessage(e, m));
    }
  };

  // Development builds only: read the code from the backend's dev SMS inbox (simulator checks without typing).
  const fillCode = useEffectEvent((value: string) => onChange(value));
  useEffect(() => {
    if (!__DEV__ || autofill !== '1' || !policies) return;
    const timer = setTimeout(async () => {
      try {
        const response = await fetch(
          `${resolveBaseUrl()}/dev/v1/sms-inbox?phone=${encodeURIComponent(challenge.phone)}`,
        );
        const messages = (await response.json()) as { code?: string; sentAt: string }[];
        // Other messages have no code.
        const latest = messages.filter(({ code }) => code).sort((a, b) => Date.parse(b.sentAt) - Date.parse(a.sentAt))[0];
        if (latest?.code) fillCode(latest.code);
      } catch {
        // Type the code instead.
      }
    }, 800);
    return () => clearTimeout(timer);
  }, [autofill, challenge.challengeId, challenge.phone, policies]);

  const canResend = resendIn <= 0;

  return (
    <SignInScreen
      title={m.signIn.verifyTitle}
      subtitle={interpolate(m.signIn.verifySubtitle, { length: challenge.codeLength, phone: formatE164(challenge.phone) })}>
      <PhoneField value={formatNational(challenge.phone.slice(4))} onEdit={() => router.back()} />

      <Pressable
        accessible={false}
        onPress={() => input.current?.focus()}
        style={styles.boxes}>
        {Array.from({ length: challenge.codeLength }, (_, i) => {
          const active = focused && !busy && i === Math.min(code.length, challenge.codeLength - 1);
          return (
            <View
              key={i}
              style={[styles.box, i < code.length && styles.boxFilled, active && styles.boxActive, error && styles.boxError]}>
              <AppText variant="title" style={styles.digit}>
                {code[i] ?? ''}
              </AppText>
            </View>
          );
        })}
        <TextInput
          ref={input}
          value={code}
          onChangeText={onChange}
          onFocus={() => setFocused(true)}
          onBlur={() => setFocused(false)}
          autoFocus={Platform.OS === 'ios'}
          // The policy versions the person agrees to come from the app config; wait for them.
          editable={!busy && !!policies}
          keyboardType="number-pad"
          textContentType="oneTimeCode"
          autoComplete="sms-otp"
          maxLength={challenge.codeLength}
          caretHidden
          accessibilityLabel={m.signIn.codeLabel}
          style={styles.hiddenInput}
        />
      </Pressable>

      {error || notice || busy || config.isError ? (
        <AppText
          variant="caption"
          color={error || config.isError ? colors.danger : colors.gray}
          accessibilityLiveRegion="polite">
          {error ?? (config.isError ? m.signIn.offline : (notice ?? m.signIn.verifying))}
        </AppText>
      ) : null}

      <View style={styles.resend}>
        <AppText variant="caption" color={colors.gray}>
          {m.signIn.didntGetIt}
        </AppText>
        {canResend ? (
          <Pressable accessibilityRole="button" onPress={resend} hitSlop={8}>
            <AppText variant="captionStrong" color={colors.teal}>
              {m.signIn.resend}
            </AppText>
          </Pressable>
        ) : (
          <AppText variant="captionStrong" color={colors.teal} accessibilityLiveRegion="none">
            {interpolate(m.signIn.resendIn, { time: formatCountdown(resendIn) })}
          </AppText>
        )}
      </View>

      <AgreeToTerms />
    </SignInScreen>
  );
}

const styles = StyleSheet.create({
  boxes: { flexDirection: 'row', justifyContent: 'space-between', gap: spacing.sm },
  box: {
    flex: 1,
    maxWidth: 52,
    height: 58,
    borderRadius: 12,
    borderWidth: 1.5,
    borderColor: colors.line,
    alignItems: 'center',
    justifyContent: 'center',
  },
  boxFilled: { borderColor: colors.dark },
  boxActive: { borderColor: colors.teal, borderWidth: 2 },
  boxError: { borderColor: colors.danger },
  digit: { fontFamily: fontFamily.latin },
  // Receives typing and SMS autofill over the boxes; the boxes show what it holds.
  hiddenInput: { ...StyleSheet.absoluteFill, ...typography.body, color: 'transparent', opacity: 0.02 },
  resend: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm, flexWrap: 'wrap' },
});
