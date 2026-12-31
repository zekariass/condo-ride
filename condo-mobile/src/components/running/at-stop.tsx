/** D06 At a stop (Figma 24:302): waiting time, checking riders in, cash, no-shows and riders getting off. */
import { useEffect, useEffectEvent, useRef, useState, type ComponentRef } from 'react';
import { Pressable, StyleSheet, TextInput, View } from 'react-native';

import type { ManifestPassenger, RunEventDetail } from '@/api/run-types';
import { CallRider } from '@/components/contact/parts';
import { Notice } from '@/components/driver/parts';
import { Overline, Sheet } from '@/components/trips/parts';
import { AppText, Button, Icon, StatusPill } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatTime } from '@/lib/format';
import { checkPin, checkQr, PIN_LENGTH, type CodeCheck } from '@/running/boarding';
import { serverNow } from '@/running/clock';
import { record } from '@/running/runs';
import { checkMessage, riderName } from '@/running/texts';
import { clockText, graceShare, secondsLeft } from '@/running/timing';
import { gettingOffAt, gettingOnAt, noShowFrom, owesCash, type RunStop, type RunView } from '@/running/view';
import { colors, fontFamily, radius, spacing, touchTarget, typography } from '@/theme/tokens';
import { nameOf } from '@/trips/texts';
import { useDevParams } from '@/trips/dev-params';

import { ByHandSheet, CashButtons, DoneMark, RiderRow, SmallButton } from './parts';
import { useKeep } from './keep';
import { WaitRing } from './ring';
import { Scanner } from './scanner';

/** Not checked in: by hand, or a no-show once the waiting time is over. */
export function MissingRider({ view, rider, now }: { view: RunView; rider: ManifestPassenger; now: number }) {
  const { m } = useI18n();
  const dev = useDevParams();
  const keep = useKeep();
  const [asking, setAsking] = useState<'byHand' | 'noShow' | null>(dev.open === 'byHand' || dev.open === 'noShow' ? dev.open : null);
  const name = riderName(rider, m);
  const from = noShowFrom(view, rider);
  const left = from === null ? null : secondsLeft(from, now);
  const send = (detail: RunEventDetail) =>
    keep(() => {
      setAsking(null);
      record(view.ride.id, detail);
    });
  return (
    <>
      <RiderRow
        rider={rider}
        tone="amber"
        detail={[rider.blockPickup ? m.run.doorstepNotHere : m.run.notHere, left ? interpolate(m.run.noShowFrom, { time: clockText(left) }) : null].filter(Boolean).join(' · ')}
        right={
          <>
            <CallRider rideId={view.ride.id} bookingId={rider.bookingId} name={name} />
            <View>
              <SmallButton tone="outline" label={m.run.noShow} disabled={left !== 0} onPress={() => setAsking('noShow')} />
            </View>
          </>
        }>
        {/* Under the name: beside it, a narrow phone would have no room for who it is. */}
        <Pressable accessibilityRole="button" accessibilityHint={m.run.byHandTitle} hitSlop={{ top: 8, bottom: 8, left: 8, right: 24 }} onPress={() => setAsking('byHand')} style={({ pressed }) => [styles.byHand, pressed && styles.pressed]}>
          <AppText variant="captionStrong" color={colors.teal}>
            {m.run.byHand}
          </AppText>
        </Pressable>
      </RiderRow>
      {asking === 'byHand' ? (
        <ByHandSheet rider={rider} onClose={() => setAsking(null)} onConfirm={() => send({ type: 'BOARDED', bookingId: rider.bookingId, method: 'MANUAL' })} />
      ) : null}
      {asking === 'noShow' ? (
        <Sheet
          title={interpolate(m.run.noShowTitle, { name })}
          onClose={() => setAsking(null)}
          footer={
            <>
              <Button variant="danger" label={m.run.noShowConfirm} onPress={() => send({ type: 'NO_SHOW', bookingId: rider.bookingId })} />
              <Button variant="soft" label={m.run.keepWaiting} onPress={() => setAsking(null)} />
            </>
          }>
          <AppText variant="body">{m.run.noShowBody}</AppText>
        </Sheet>
      ) : null}
    </>
  );
}

/** The PIN alone finds the rider. It is forgotten as soon as it was looked at. */
export function CheckIn({ view, stop }: { view: RunView; stop: RunStop }) {
  const i18n = useI18n();
  const { m } = i18n;
  const dev = useDevParams();
  const keep = useKeep();
  const input = useRef<ComponentRef<typeof TextInput>>(null);
  const [pin, setPin] = useState('');
  const [focused, setFocused] = useState(false);
  const [scanning, setScanning] = useState(dev.open === 'scan');
  const [message, setMessage] = useState<{ ok: boolean; text: string } | null>(null);
  const [several, setSeveral] = useState<{ pin: string; riders: ManifestPassenger[] } | null>(null);

  const board = (rider: ManifestPassenger, method: 'PIN' | 'QR', code: string) =>
    keep(() => {
      record(view.ride.id, { type: 'BOARDED', bookingId: rider.bookingId, method, code });
      setSeveral(null);
      setMessage({ ok: true, text: interpolate(m.run.checkedInName, { name: riderName(rider, m) }) });
    });
  const settle = (check: CodeCheck, method: 'PIN' | 'QR', code: string) => {
    if (check.result === 'ok') board(check.passenger, method, code);
    else if (check.result === 'several') setSeveral({ pin: code, riders: check.passengers });
    else setMessage({ ok: false, text: checkMessage(check, view.stops, m, i18n) });
  };
  const type = (text: string) => {
    const digits = text.replace(/\D/g, '').slice(0, PIN_LENGTH);
    setMessage(null);
    if (digits.length < PIN_LENGTH) {
      setPin(digits);
      return;
    }
    setPin('');
    settle(checkPin(digits, view.manifest, stop.seq), 'PIN', digits);
  };
  const scanned = (payload: string) => {
    setScanning(false);
    settle(checkQr(payload, view.manifest, stop.seq, serverNow()), 'QR', payload);
  };
  const devPin = __DEV__ && dev.press?.startsWith('pin') ? dev.press.slice(3) : null;
  const pressPin = useEffectEvent(type);
  useEffect(() => {
    if (!devPin) return;
    const timer = setTimeout(() => pressPin(devPin), 500);
    return () => clearTimeout(timer);
  }, [devPin]);

  return (
    <View style={styles.checkIn}>
      <View style={styles.spread}>
        <AppText variant="labelStrong" style={styles.flex}>
          {m.run.enterPin}
        </AppText>
        <Pressable accessibilityRole="button" hitSlop={10} onPress={() => setScanning(true)} style={styles.scan}>
          <Icon name="qrSmall" size={18} color={colors.teal} />
          <AppText variant="captionStrong" color={colors.teal}>
            {m.run.scan}
          </AppText>
        </Pressable>
      </View>
      <Pressable accessible={false} onPress={() => input.current?.focus()} style={styles.boxes}>
        {Array.from({ length: PIN_LENGTH }, (_, i) => (
          <View key={i} style={[styles.box, focused && i === pin.length && styles.boxActive]}>
            <AppText variant="title" style={styles.digit}>
              {pin[i] ?? ''}
            </AppText>
          </View>
        ))}
        <TextInput
          ref={input}
          value={pin}
          onChangeText={type}
          onFocus={() => setFocused(true)}
          onBlur={() => setFocused(false)}
          keyboardType="number-pad"
          // Somebody else's code: the phone must neither suggest nor remember it.
          autoComplete="off"
          textContentType="none"
          importantForAutofill="no"
          maxLength={PIN_LENGTH}
          caretHidden
          accessibilityLabel={m.run.pinLabel}
          style={styles.hiddenInput}
        />
      </Pressable>
      {message ? (
        <AppText variant="captionStrong" color={message.ok ? colors.success : colors.danger} accessibilityRole="alert" accessibilityLiveRegion="assertive">
          {message.text}
        </AppText>
      ) : null}
      {scanning ? <Scanner onCode={scanned} onClose={() => setScanning(false)} /> : null}
      {several ? (
        <Sheet title={m.run.severalTitle} onClose={() => setSeveral(null)}>
          <AppText variant="body">{m.run.severalBody}</AppText>
          {several.riders.map((rider) => (
            <Button key={rider.bookingId} variant="soft" label={`${riderName(rider, m)} · ${rider.code}`} onPress={() => board(rider, 'PIN', several.pin)} />
          ))}
        </Sheet>
      ) : null}
    </View>
  );
}

function OnRow({ view, rider, now }: { view: RunView; rider: ManifestPassenger; now: number }) {
  const i18n = useI18n();
  const { m } = i18n;
  if (rider.status === 'CONFIRMED') return <MissingRider view={view} rider={rider} now={now} />;
  if (rider.status === 'NO_SHOW') return <RiderRow rider={rider} detail={m.run.noShowDone} />;
  return (
    <RiderRow
      rider={rider}
      tone="success"
      detail={rider.boardedAt ? interpolate(m.run.boardedAt, { time: formatTime(rider.boardedAt, i18n) }) : m.run.isCheckedIn}
      right={<DoneMark />}>
      {rider.paymentMethod === 'CASH' ? <CashButtons rideId={view.ride.id} rider={rider} /> : null}
    </RiderRow>
  );
}

function OffRow({ view, rider }: { view: RunView; rider: ManifestPassenger }) {
  const i18n = useI18n();
  const { m } = i18n;
  const keep = useKeep();
  const off = rider.status === 'COMPLETED';
  return (
    <RiderRow
      rider={rider}
      tone={off ? 'success' : 'gray'}
      detail={off && rider.droppedOffAt ? interpolate(m.run.gotOffAt, { time: formatTime(rider.droppedOffAt, i18n) }) : undefined}
      right={off ? <DoneMark /> : undefined}>
      {rider.paymentMethod === 'CASH' ? <CashButtons rideId={view.ride.id} rider={rider} /> : null}
      {off || owesCash(rider) ? null : (
        <SmallButton
          tone="solid"
          icon="tick"
          label={m.run.droppedOff}
          onPress={() => keep(() => record(view.ride.id, { type: 'DROPPED_OFF', bookingId: rider.bookingId }))}
        />
      )}
    </RiderRow>
  );
}

export function AtStop({ view, stop, now }: { view: RunView; stop: RunStop; now: number }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const on = gettingOnAt(view, stop.seq);
  const off = gettingOffAt(view, stop.seq);
  const waiting = on.some((p) => p.status === 'CONFIRMED');
  const until = stop.waitsUntil;
  const left = until ? secondsLeft(until, now) : 0;
  const place = nameOf(stop, language);
  return (
    <>
      <View style={styles.top}>
        {until && on.length > 0 ? (
          <WaitRing
            share={graceShare(until, now, view.waitMinutes)}
            value={clockText(left)}
            label={left > 0 ? m.run.grace : m.run.graceDone}
            spoken={left > 0 ? `${m.run.grace} ${clockText(left)}` : m.run.waitOver}
          />
        ) : null}
        <View style={styles.flex}>
          <AppText variant="title" accessibilityRole="header">
            {interpolate(m.run.at, { stop: place })}
          </AppText>
          {until && on.length > 0 ? (
            <AppText variant="caption" color={colors.gray}>
              {left > 0
                ? interpolate(Date.parse(stop.plannedAt) > now ? m.run.departsAt : m.run.waitEnds, { time: formatTime(stop.plannedAt, i18n), until: formatTime(new Date(until), i18n) })
                : m.run.waitOver}
            </AppText>
          ) : null}
          {on.length > 0 ? (
            <StatusPill
              dot
              tone={waiting ? 'teal' : 'success'}
              label={interpolate(m.run.checkedIn, { count: on.filter((p) => p.status === 'BOARDED' || p.status === 'COMPLETED').length, total: on.length })}
            />
          ) : null}
        </View>
      </View>
      {waiting ? <CheckIn view={view} stop={stop} /> : null}
      {on.length > 0 ? (
        <View style={styles.riders}>
          {off.length > 0 ? <Overline>{m.run.gettingOn}</Overline> : null}
          {on.map((rider) => (
            <OnRow key={rider.bookingId} view={view} rider={rider} now={now} />
          ))}
        </View>
      ) : null}
      {off.length > 0 ? (
        <View style={styles.riders}>
          <Overline>{m.run.gettingOff}</Overline>
          {off.map((rider) => (
            <OffRow key={rider.bookingId} view={view} rider={rider} />
          ))}
        </View>
      ) : null}
      {on.length + off.length === 0 ? <Notice body={m.run.nobodyHere} /> : null}
    </>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1, gap: spacing.xs },
  top: { flexDirection: 'row', alignItems: 'center', gap: spacing.lg },
  spread: { flexDirection: 'row', alignItems: 'center', gap: spacing.md },
  riders: { gap: 14 },
  byHand: { minHeight: 28, justifyContent: 'center', marginLeft: 34 + spacing.md },
  pressed: { opacity: 0.6 },
  checkIn: { backgroundColor: colors.bg, borderRadius: radius.lg, padding: 14, gap: 10 },
  scan: { flexDirection: 'row', alignItems: 'center', gap: spacing.xs, minHeight: 28, paddingHorizontal: spacing.xs },
  boxes: { flexDirection: 'row', gap: spacing.sm },
  box: {
    flex: 1,
    height: touchTarget + 4,
    borderRadius: radius.md,
    borderWidth: 1.5,
    borderColor: colors.line,
    backgroundColor: colors.white,
    alignItems: 'center',
    justifyContent: 'center',
  },
  boxActive: { borderColor: colors.teal, borderWidth: 2 },
  digit: { fontFamily: fontFamily.latin },
  hiddenInput: { ...StyleSheet.absoluteFill, ...typography.body, color: 'transparent', opacity: 0.02 },
});
