/** P13b What cancelling costs, then the cancelling itself (Figma 78:358). A request (P12a) is withdrawn the same way. */
import { useEffect, useEffectEvent, useRef, useState } from 'react';
import * as Crypto from 'expo-crypto';

import type { Booking, CancellationPreview } from '@/api/booking-types';
import { bookingApi, bookingChanged } from '@/api/bookings';
import { Loading, Notice } from '@/components/driver/parts';
import { KeyValue, Sheet } from '@/components/trips/parts';
import { AppText, Button } from '@/components/ui';
import { driverErrorMessage } from '@/driver/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { formatDate, formatMoney, formatTime } from '@/lib/format';
import { pickupName } from '@/riding/block';
import { cancelBooking, type CancelAttempt } from '@/riding/cancel';
import { colors } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { nameOf } from '@/trips/texts';

export function CancelSheet({ booking, userId, onClose }: { booking: Booking; userId: string; onClose: () => void }) {
  const i18n = useI18n();
  const { m, language } = i18n;
  const dev = useDevParams();
  // Decided once: when the driver answers meanwhile, the screen closes this sheet.
  const [asked] = useState(booking.status === 'PENDING_DRIVER_APPROVAL');
  const [held] = useState(booking.status === 'HELD');
  const [preview, setPreview] = useState<CancellationPreview | null>(null);
  const [changed, setChanged] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(true);
  // The same key until the server has answered.
  const attempt = useRef<CancelAttempt | null>(null);

  const load = () => {
    bookingApi
      .cancellationPreview(booking.id)
      .then(setPreview, (e: unknown) => setError(driverErrorMessage(e, m)))
      .finally(() => setBusy(false));
  };
  const reload = () => {
    setError(null);
    setBusy(true);
    load();
  };
  const start = useEffectEvent(load);
  useEffect(() => start(), []);

  const confirm = async () => {
    if (!preview || busy) return;
    setBusy(true);
    setError(null);
    setChanged(false);
    const outcome = await cancelBooking(preview, attempt.current, {
      newKey: () => Crypto.randomUUID(),
      send: ({ key, previewToken }) => bookingApi.cancel(booking.id, previewToken, key),
      preview: () => bookingApi.cancellationPreview(booking.id),
    });
    if (outcome.result === 'cancelled') {
      bookingChanged(userId, outcome.booking);
      onClose();
      return;
    }
    if (outcome.result === 'termsChanged') {
      attempt.current = null;
      setPreview(outcome.preview);
      setChanged(true);
    } else {
      attempt.current = outcome.attempt;
      setError(
        outcome.attempt ? m.trips.cancelUnknown : asked ? interpolate(m.join.withdrawFailed, { name: booking.ride.driver.firstName }) : driverErrorMessage(outcome.error, m),
      );
      // It may be cancelled, or the ride may have started: the screen closes this sheet when it is.
      bookingChanged(userId);
    }
    setBusy(false);
  };

  const press = useEffectEvent(() => void confirm());
  const pressNow = __DEV__ && dev.press === 'cancel' && !!preview && !busy && !error && !changed;
  useEffect(() => {
    if (!pressNow) return;
    const timer = setTimeout(press, 1500);
    return () => clearTimeout(timer);
  }, [pressNow]);

  const free = preview?.fee.amountMinor === 0;
  return (
    <Sheet
      title={held ? m.pay.giveUpTitle : asked ? m.join.withdrawTitle : m.riding.cancelTitle}
      onClose={onClose}
      footer={
        <>
          {error ? (
            <AppText variant="caption" color={colors.danger} accessibilityRole="alert" accessibilityLiveRegion="polite">
              {error}
            </AppText>
          ) : null}
          {preview ? (
            <Button variant="danger" label={free && held ? m.pay.giveUpConfirm : free && asked ? m.join.withdrawConfirm : free ? m.riding.cancelConfirm : interpolate(m.riding.cancelForFee, { fee: formatMoney(preview.fee, language) })} loading={busy} onPress={() => void confirm()} />
          ) : error ? (
            <Button variant="secondary" label={m.common.retry} loading={busy} onPress={reload} />
          ) : null}
          <Button variant="soft" label={asked ? m.join.keepWaiting : m.riding.keepSeat} disabled={busy && !!preview} onPress={onClose} />
        </>
      }>
      <AppText variant="caption" color={colors.gray}>
        {`${formatDate(booking.pickup.at, i18n)}, ${formatTime(booking.pickup.at, i18n)} · ${pickupName(booking, language)} → ${nameOf(booking.dropoff, language)}`}
      </AppText>
      {preview && held && free ? (
        <AppText variant="body">{[m.pay.giveUpBody, booking.participationType === 'EN_ROUTE' ? m.join.once : null].filter(Boolean).join(' ')}</AppText>
      ) : preview && asked && free ? (
        <AppText variant="body">{m.join.withdrawBody}</AppText>
      ) : preview ? (
        <>
          {changed ? <Notice tone="warning" title={m.riding.termsChangedTitle} body={m.riding.termsChangedBody} /> : null}
          <KeyValue label={m.riding.cancelFee} value={free ? m.riding.noFee : formatMoney(preview.fee, language)} />
          {preview.refund.amountMinor > 0 || booking.paymentStatus === 'PAID' ? (
            <KeyValue label={m.riding.refund} value={formatMoney(preview.refund, language)} />
          ) : (
            <KeyValue label={m.riding.refund} value={m.riding.nothingPaid} />
          )}
          {preview.countsAgainstPassenger ? (
            <Notice
              tone="warning"
              title={m.riding.lateTitle}
              body={[preview.freeUntil ? interpolate(m.riding.lateWas, { time: formatTime(preview.freeUntil, i18n) }) : null, m.riding.lateBody].filter(Boolean).join(' ')}
            />
          ) : null}
        </>
      ) : error ? null : (
        <Loading />
      )}
    </Sheet>
  );
}
