/** P22 (Figma 144:2, 144:311) over Home and the driver's Today: what is new in the terms or the privacy policy. */
import { useEffect, useEffectEvent, useState } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';
import { useIsFocused } from 'expo-router';

import { api, ApiError, unwrap } from '@/api/client';
import { Notice } from '@/components/driver/parts';
import { useLegalPages } from '@/components/legal-links';
import { Sheet } from '@/components/trips/parts';
import { AppText, Button } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { useI18n } from '@/i18n/i18n';
import { fromText, policiesTitle, policiesToTell, putAway } from '@/session/new-policies';
import { useSession } from '@/session/session';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';

/** `hold`: not now, because they are on a trip or it is not known yet. */
export function NewPolicies({ hold }: { hold: boolean }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const { session, refreshUser } = useSession();
  const focused = useIsFocused();
  const pages = useLegalPages();
  // Counts what has been put away, to look at the list again.
  const [, setPutAway] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);

  const { press } = useDevParams();

  const user = session.status === 'signedIn' ? session.user : null;
  const policies = user && !hold && focused ? policiesToTell(user) : [];
  const shown = policies.length > 0;

  const close = () => {
    if (user) putAway(user.id, policies);
    setPutAway((count) => count + 1);
  };

  const agree = async () => {
    setBusy(true);
    setError(null);
    try {
      const grants = policies.map(({ document, version }) => ({ type: document, documentVersion: version }));
      await unwrap(api.POST('/v1/me/consents', { body: { grants, withdrawals: [] } }));
      close();
      void refreshUser();
    } catch (failure) {
      setError(failure);
      // There is a newer version by now: show that one.
      if (failure instanceof ApiError && failure.code === 'VALIDATION_FAILED') await refreshUser();
    } finally {
      setBusy(false);
    }
  };

  const pressOk = useEffectEvent(() => void agree());
  useEffect(() => {
    if (press !== 'ok' || !shown) return;
    const timer = setTimeout(pressOk, 1500);
    return () => clearTimeout(timer);
  }, [press, shown]);

  if (!shown) return null;
  return (
    <Sheet
      title={policiesTitle(policies, m)}
      onClose={close}
      footer={
        <>
          <Button variant="secondary" label={m.newPolicies.ok} loading={busy} onPress={() => void agree()} />
          <Button variant="soft" label={m.newPolicies.later} disabled={busy} onPress={close} />
        </>
      }>
      {policies.map((policy) => {
        const page = pages.find((one) => one.page === (policy.document === 'TERMS' ? 'terms' : 'privacy'));
        const label = policy.document === 'TERMS' ? m.account.terms : m.account.privacy;
        const from = fromText(policy, m, i18n);
        const change = language === 'am' ? policy.changeAm : policy.changeEn;
        return (
          <View key={policy.document} style={styles.card}>
            <AppText variant="labelStrong">{label}</AppText>
            {from ? (
              <AppText variant="caption" color={colors.gray}>
                {from}
              </AppText>
            ) : null}
            {change ? <AppText variant="body">{change}</AppText> : null}
            {page ? (
              <Pressable accessibilityRole="link" onPress={page.open} style={styles.link}>
                <AppText variant="captionStrong" color={colors.teal}>
                  {policy.document === 'TERMS' ? m.newPolicies.readTerms : m.newPolicies.readPrivacy}
                </AppText>
              </Pressable>
            ) : null}
          </View>
        );
      })}
      <AppText variant="caption" color={colors.gray}>
        {m.newPolicies.disagree}
      </AppText>
      {error ? <Notice tone="danger" body={driverErrorMessage(error, m)} /> : null}
    </Sheet>
  );
}

const styles = StyleSheet.create({
  card: { backgroundColor: colors.bg, borderRadius: radius.button, paddingHorizontal: spacing.lg, paddingTop: spacing.lg, paddingBottom: spacing.xs, gap: spacing.xs },
  link: { minHeight: touchTarget, justifyContent: 'center', alignSelf: 'flex-start' },
});
