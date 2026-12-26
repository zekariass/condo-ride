/** P17d Share my trip (Figma 99:247): a link that shows the car until the passenger has got off. */
import { useEffect, useEffectEvent, useState } from 'react';
import { Pressable, Share, StyleSheet, View } from 'react-native';

import { safetyApi, sharingChanged, useSharing } from '@/api/safety';
import { Notice } from '@/components/driver/parts';
import { Sheet } from '@/components/trips/parts';
import { AppText, Button, Icon } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { colors, radius, spacing, touchTarget } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';

export function ShareSheet({ bookingId, onClose }: { bookingId: string; onClose: () => void }) {
  const { m } = useI18n();
  const dev = useDevParams();
  const sharing = useSharing(bookingId);
  // One that was made and then not sent to anybody is used the next time; each trip has only ten.
  const [unsent, setUnsent] = useState<string | null>(null);
  const [busy, setBusy] = useState<'link' | 'stop' | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [stopped, setStopped] = useState(false);
  const active = sharing.data?.activeLinks ?? 0;

  const run = async (what: 'link' | 'stop', work: () => Promise<void>) => {
    if (busy) return;
    setBusy(what);
    setError(null);
    setStopped(false);
    try {
      await work();
    } catch (cause) {
      setError(driverErrorMessage(cause, m));
    } finally {
      setBusy(null);
      void sharingChanged(bookingId);
    }
  };
  const send = () =>
    run('link', async () => {
      const url = unsent ?? (await safetyApi.share(bookingId)).url;
      setUnsent(url);
      const { action } = await Share.share({ message: interpolate(m.safety.shareMessage, { url }) });
      if (action !== Share.dismissedAction) setUnsent(null);
    });
  const stop = () =>
    run('stop', async () => {
      await safetyApi.stopSharing(bookingId);
      setUnsent(null);
      setStopped(true);
    });

  const press = useEffectEvent(() => void (dev.press === 'stop' ? stop() : send()));
  const pressNow = __DEV__ && (dev.press === 'share' || dev.press === 'stop');
  useEffect(() => {
    if (!pressNow) return;
    const timer = setTimeout(press, 1500);
    return () => clearTimeout(timer);
  }, [pressNow]);

  return (
    <Sheet
      title={m.safety.shareTitle}
      onClose={onClose}
      footer={
        <>
          <Button variant="secondary" icon="share" label={m.safety.shareSend} loading={busy === 'link'} disabled={busy !== null} onPress={send} />
          {active > 0 ? (
            <View style={styles.active}>
              <AppText variant="caption" color={colors.gray} style={styles.flex}>
                {active === 1 ? m.safety.shareActiveOne : interpolate(m.safety.shareActive, { count: active })}
              </AppText>
              <Pressable accessibilityRole="button" accessibilityState={{ disabled: busy !== null }} disabled={busy !== null} onPress={stop} style={styles.stop}>
                <AppText variant="bodyStrong" color={colors.danger}>
                  {m.safety.shareStop}
                </AppText>
              </Pressable>
            </View>
          ) : null}
        </>
      }>
      <AppText variant="body">{m.safety.shareBody}</AppText>
      <View style={styles.shows}>
        {[m.safety.shareShowsYou, m.safety.shareShowsCar, m.safety.shareShowsPlace].map((text) => (
          <View key={text} style={styles.item}>
            <Icon name="tick" size={18} color={colors.teal} />
            <AppText variant="bodyStrong" style={styles.flex}>
              {text}
            </AppText>
          </View>
        ))}
      </View>
      {error ? <Notice tone="danger" body={error} /> : stopped ? <Notice tone="success" body={m.safety.shareStopped} /> : null}
    </Sheet>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  shows: { gap: spacing.sm, padding: spacing.lg, borderRadius: radius.md, backgroundColor: colors.bg },
  item: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  active: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  stop: { minHeight: touchTarget, justifyContent: 'center' },
});
