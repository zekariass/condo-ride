import { useEffect, useEffectEvent, useState } from 'react';
import { Linking, Pressable, StyleSheet, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import { useAppConfig } from '@/api/queries';
import { useTrustedContacts, type Sos } from '@/api/safety';
import { Notice } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { AppText, Button, Card, Icon, type IconName } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatTime } from '@/lib/format';
import { sosKeeper, useSos } from '@/safety/keeper';
import { emergencyNumbers, serviceName } from '@/safety/numbers';
import { useSession } from '@/session/session';
import { colors, radius, spacing } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';

/**
 * P17 Emergency (Figma 99:2, 99:85, 99:175), for passengers and drivers. Calling comes first: it works without internet,
 * without Condo Ride and without anybody at our desk.
 */
export default function EmergencyScreen() {
  const i18n = useI18n();
  const { m } = i18n;
  const { ride: rideId } = useLocalSearchParams<{ ride: string }>();
  const { phase, sos, located } = useSos(rideId);
  const called = phase === 'sent' && sos && !sos.safeAt;

  const dev = useDevParams();
  const press = useEffectEvent(() => {
    if (dev.press === 'sos') sosKeeper.call(rideId);
    if (dev.press === 'safe') void sosKeeper.safe().catch(() => {});
  });
  useEffect(() => {
    if (!__DEV__ || !dev.press) return;
    const timer = setTimeout(press, 1500);
    return () => clearTimeout(timer);
  }, [dev.press, dev.link]);

  return (
    <StepScreen title={m.safety.emergency}>
      {called ? (
        <View style={styles.sent} accessible accessibilityRole="alert">
          <AppText variant="title" color={colors.white}>
            {interpolate(m.safety.sentAt, { time: formatTime(sos.raisedAt, i18n) })}
          </AppText>
          <AppText variant="body" color={colors.white}>
            {located ? m.safety.located : located === false ? m.safety.notLocated : m.safety.locating}
          </AppText>
          {located === false ? <Button variant="outlineOnTeal" label={m.drive.openSettings} onPress={() => void Linking.openSettings()} /> : null}
        </View>
      ) : phase === 'trying' ? (
        <Notice tone="warning" icon="wifiOff" title={m.safety.notSentTitle} body={m.safety.notSentBody} />
      ) : phase === 'refused' ? (
        <Notice tone="danger" title={m.safety.refusedTitle} body={m.safety.refusedBody} />
      ) : sos?.safeAt ? (
        <Notice tone="success" title={interpolate(m.safety.safeAt, { time: formatTime(sos.safeAt, i18n) })} body={m.safety.safeDone} />
      ) : null}
      <CallNow quiet={!!called} />
      {called ? <WhoKnows sos={sos} /> : <SendSos rideId={rideId} phase={phase} again={!!sos?.safeAt} />}
    </StepScreen>
  );
}

function CallNow({ quiet }: { quiet: boolean }) {
  const { m } = useI18n();
  const config = useAppConfig();
  const [failed, setFailed] = useState(false);
  const fg = quiet ? colors.danger : colors.white;
  return (
    <Card style={styles.card}>
      <AppText variant="heading" accessibilityRole="header">
        {m.safety.callNow}
      </AppText>
      <View style={styles.numbers}>
        {emergencyNumbers(config.data?.emergencyNumbers).map(({ key, number }) => (
          <Pressable
            key={key}
            accessibilityRole="button"
            accessibilityLabel={interpolate(m.safety.call, { service: serviceName(key, m), number: [...number].join(' ') })}
            onPress={() => void Linking.openURL(`tel:${number}`).then(() => setFailed(false), () => setFailed(true))}
            style={({ pressed }) => [styles.number, quiet && styles.numberQuiet, pressed && styles.pressed]}>
            <Icon name="phone" size={20} color={fg} />
            <AppText variant="title" color={fg}>
              {number}
            </AppText>
            <AppText variant="captionStrong" color={fg} align="center">
              {serviceName(key, m)}
            </AppText>
          </Pressable>
        ))}
      </View>
      {failed ? <Notice tone="warning" body={m.safety.callFailed} /> : null}
    </Card>
  );
}

function SendSos({ rideId, phase, again }: { rideId: string; phase: string; again: boolean }) {
  const { m } = useI18n();
  const router = useRouter();
  const { session } = useSession();
  const contacts = useTrustedContacts();
  const names = contacts.data?.map((contact) => contact.name).join(', ');
  const driving = session.status === 'signedIn' && session.mode === 'driver';
  if (phase === 'trying') {
    return (
      <Card style={styles.card}>
        <AppText variant="heading">{m.safety.trying}</AppText>
        <AppText variant="body" color={colors.gray}>
          {names ? interpolate(m.safety.tryingBody, { names }) : m.safety.tryingBodyDesk}
        </AppText>
        <Button variant="dangerOutline" label={m.safety.stopTrying} onPress={() => sosKeeper.stopTrying()} />
      </Card>
    );
  }
  return (
    <>
      <Card style={styles.card}>
        <AppText variant="heading" accessibilityRole="header">
          {m.safety.send}
        </AppText>
        <AppText variant="body" color={colors.gray}>
          {driving ? m.safety.sendBodyDriver : m.safety.sendBody}
        </AppText>
        <Person icon="tick" name={m.safety.desk} detail={m.safety.deskAlerted} />
        {contacts.data?.length === 0 ? (
          <Pressable accessibilityRole="button" onPress={() => router.push('/safety/contacts')}>
            <Person icon="plus" name={m.safety.noContacts} detail={m.safety.noContactsBody} />
          </Pressable>
        ) : (
          <Person icon="tick" name={names || m.safety.contacts} detail={m.safety.contactsGet} />
        )}
        <Button variant="danger" icon="alert" label={again ? m.safety.sendAgain : m.safety.send} loading={phase === 'sending'} onPress={() => sosKeeper.call(rideId)} />
      </Card>
      <AppText variant="caption" color={colors.gray} align="center">
        {m.safety.callFirst}
      </AppText>
    </>
  );
}

function WhoKnows({ sos }: { sos: Sos }) {
  const i18n = useI18n();
  const { m } = i18n;
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const safe = async () => {
    setBusy(true);
    setError(null);
    try {
      await sosKeeper.safe();
    } catch (cause) {
      setError(driverErrorMessage(cause, m));
    } finally {
      setBusy(false);
    }
  };
  return (
    <>
      <Card style={styles.card}>
        <AppText variant="heading" accessibilityRole="header">
          {m.safety.whoKnows}
        </AppText>
        <Person
          icon={sos.seenAt ? 'tick' : 'clock'}
          name={m.safety.desk}
          detail={sos.seenAt ? interpolate(m.safety.deskSeen, { time: formatTime(sos.seenAt, i18n) }) : m.safety.deskNotSeen}
          good={!!sos.seenAt}
        />
        {sos.contacts.map(({ name, status }, i) =>
          status === 'SENT' ? (
            <Person key={i} icon="tick" name={name} detail={m.safety.smsSent} />
          ) : status === 'FAILED' ? (
            <Person key={i} icon="alert" name={name} detail={m.safety.smsFailed} bad />
          ) : (
            <Person key={i} icon="clock" name={name} detail={m.safety.smsPending} />
          ),
        )}
      </Card>
      {error ? <Notice tone="danger" body={error} /> : null}
      <Button variant="secondary" icon="tick" label={m.safety.safe} loading={busy} onPress={() => void safe()} />
      <AppText variant="caption" color={colors.gray} align="center">
        {sos.contacts.length > 0 ? m.safety.safeHelp : m.safety.safeHelpDesk}
      </AppText>
    </>
  );
}

function Person({ icon, name, detail, good, bad }: { icon: IconName; name: string; detail: string; good?: boolean; bad?: boolean }) {
  return (
    <View style={styles.person} accessible>
      <Icon name={icon} size={18} color={bad ? colors.danger : icon === 'clock' ? colors.gray : colors.teal} />
      <View style={styles.flex}>
        <AppText variant="bodyStrong">{name}</AppText>
        <AppText variant="caption" color={bad ? colors.danger : good ? colors.success : colors.gray}>
          {detail}
        </AppText>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.md },
  sent: { gap: spacing.sm, padding: spacing.lg, borderRadius: radius.lg, backgroundColor: colors.danger },
  numbers: { flexDirection: 'row', gap: spacing.sm },
  number: { flex: 1, alignItems: 'center', gap: spacing.xs, paddingVertical: spacing.md, paddingHorizontal: spacing.xs, borderRadius: radius.md, backgroundColor: colors.danger },
  numberQuiet: { backgroundColor: colors.dangerLight },
  pressed: { opacity: 0.8 },
  person: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
});
