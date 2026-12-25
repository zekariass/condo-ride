import { useEffect, useEffectEvent, useRef, useState } from 'react';
import { Image } from 'expo-image';
import { ActivityIndicator, Linking, StyleSheet, View } from 'react-native';
import { Redirect, useLocalSearchParams } from 'expo-router';

import { driverApi, reloadDriverProfile, useOperatorTypes } from '@/api/driver';
import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { DocumentType, DriverProfile, RequiredDocument } from '@/api/driver-types';
import { DateSheet } from '@/components/driver/date-sheet';
import { Loading, Notice, PickerField, TextField, Tips } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { WithProfile } from '@/components/driver/with-profile';
import { AppText, Button, Card, EmptyState, Icon } from '@/components/ui';
import { applicationSteps, canEdit, canUpload, type Step } from '@/driver/application';
import { discard, pick, putFile, recoverPick, type PickResult, type PickSource } from '@/driver/files';
import { documentDetail, documentName, driverErrorMessage, fieldErrors } from '@/driver/texts';
import { DocumentUpload, StorageError, type PreparedFile } from '@/driver/upload';
import { todayInAddis, useAdvance, useStepPosition } from '@/driver/use-application';
import { interpolate, useI18n } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { formatDay } from '@/lib/format';
import { colors, radius, spacing } from '@/theme/tokens';

const ports = { createDocument: driverApi.createDocument, submitDocument: driverApi.submitDocument, put: putFile };

type DocumentStep = Extract<Step, { kind: 'document' }>;

/** D11 One document (Figma 54:194 empty, 54:269 uploading, 54:317 uploaded, 54:360 rejected, 54:429 failed). */
export default function DocumentScreen() {
  const { m } = useI18n();
  const { type, vehicleId } = useLocalSearchParams<{ type: DocumentType; vehicleId?: string }>();
  const operators = useOperatorTypes();
  const title = documentName(type, m);

  return (
    <WithProfile title={title}>
      {(profile) => {
        const steps = applicationSteps(profile, todayInAddis());
        const index = steps.findIndex((s) => s.kind === 'document' && s.type === type && (!vehicleId || s.vehicleId === vehicleId));
        const step = steps[index];
        if (!step || step.kind !== 'document' || !canUpload(profile)) return <Redirect href="/drive" />;
        const required = operators.data
          ?.find((o) => o.code === profile.operatorType)
          ?.requiredDocuments.find((d) => d.type === type);
        if (operators.isPending) {
          return (
            <StepScreen title={title}>
              <Loading />
            </StepScreen>
          );
        }
        if (!operators.data) {
          return (
            <StepScreen title={title}>
              <EmptyState icon="wifiOff" title={m.drive.loadFailed} body={m.drive.loadFailedBody} />
              <Button variant="secondary" label={m.common.retry} loading={operators.isFetching} onPress={() => void operators.refetch()} />
            </StepScreen>
          );
        }
        return (
          <DocumentForm key={`${type}-${vehicleId ?? ''}`} profile={profile} step={step} required={required} steps={steps} index={index} />
        );
      }}
    </WithProfile>
  );
}

type Phase = 'choose' | 'uploading' | 'failed' | 'done';

function DocumentForm({ profile, step, required, steps, index }: {
  profile: DriverProfile;
  step: DocumentStep;
  required?: RequiredDocument;
  steps: Step[];
  index: number;
}) {
  const i18n = useI18n();
  const { m } = i18n;
  const advance = useAdvance();
  const position = useStepPosition(profile, steps, index);
  const { sample } = useLocalSearchParams<{ sample?: string }>();

  const [replacing, setReplacing] = useState(step.state !== 'submitted');
  const [file, setFile] = useState<PreparedFile | null>(null);
  const [preparing, setPreparing] = useState(false);
  const [documentNumber, setDocumentNumber] = useState('');
  const [expiresOn, setExpiresOn] = useState<string | undefined>();
  const [pickingDate, setPickingDate] = useState(false);
  const [phase, setPhase] = useState<Phase>('choose');
  const [progress, setProgress] = useState(0);
  const [failure, setFailure] = useState<string | null>(null);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [notice, setNotice] = useState<{ body: string; settings?: boolean } | null>(null);
  const [continuing, setContinuing] = useState(false);

  /** Kept across retries so it continues where it stopped; replaced when anything about the document changes. */
  const upload = useRef<DocumentUpload | null>(null);
  const currentFile = useRef<PreparedFile | null>(null);
  const mounted = useRef(true);

  // Leaving the screen stops the upload and deletes the photo from the phone's cache.
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      upload.current?.cancel();
      if (currentFile.current) discard(currentFile.current.uri);
    };
  }, []);

  const replaceFile = (next: PreparedFile | null) => {
    if (currentFile.current) discard(currentFile.current.uri);
    currentFile.current = next;
    setFile(next);
  };

  const changed = () => {
    upload.current = null;
    setPhase('choose');
    setFailure(null);
  };

  const accept = (result: PickResult) => {
    if (result.kind === 'picked') {
      if (!mounted.current) {
        discard(result.file.uri);
        return;
      }
      changed();
      replaceFile(result.file);
      setNotice(null);
    } else if (result.kind === 'denied') setNotice({ body: m.drive.cameraDenied, settings: true });
    else if (result.kind === 'tooLarge') setNotice({ body: m.drive.tooLarge });
    else if (result.kind === 'unreadable') setNotice({ body: m.drive.unreadable });
  };

  const choose = async (source: PickSource) => {
    setPreparing(true);
    accept(await pick(source));
    if (mounted.current) setPreparing(false);
  };

  // Android may have closed the app while the camera was open. The person sees the photo before anything is sent.
  const recover = useEffectEvent((result: PickResult | null) => {
    if (result?.kind === 'picked') accept(result);
  });
  useEffect(() => {
    void recoverPick().then(recover);
  }, []);

  const today = todayInAddis();

  const send = async (picked = file, number = documentNumber, expiry = expiresOn) => {
    const found: Record<string, string> = {};
    if (required?.numberRequired && !number.trim()) found.documentNumber = m.drive.required;
    if (required?.expiryRequired && !expiry) found.expiresOn = m.drive.required;
    setErrors(found);
    if (!picked || Object.keys(found).length > 0) return;

    upload.current ??= new DocumentUpload(
      picked,
      {
        type: step.type,
        ...(step.vehicleId ? { vehicleId: step.vehicleId } : {}),
        ...(number.trim() ? { documentNumber: number.trim() } : {}),
        ...(expiry ? { expiresOn: expiry } : {}),
      },
      ports,
    );
    setPhase('uploading');
    setFailure(null);
    setProgress(0);
    try {
      await upload.current.run((fraction) => {
        if (mounted.current) setProgress(fraction);
      });
    } catch (e) {
      if (!mounted.current) return;
      setErrors(fieldErrors(e));
      setFailure(failureText(e, m));
      setPhase('failed');
      return;
    }
    // Sent: the photo and the number leave this phone.
    if (currentFile.current) discard(currentFile.current.uri);
    currentFile.current = null;
    // Refreshed even when the screen was left meanwhile, so the list shows the new document.
    await reloadDriverProfile().catch(() => null);
    if (!mounted.current) return;
    upload.current = null;
    setFile(null);
    setDocumentNumber('');
    setPhase('done');
  };

  const goOn = async () => {
    setContinuing(true);
    setFailure(null);
    try {
      advance(await reloadDriverProfile());
    } catch (e) {
      setFailure(driverErrorMessage(e, m));
      setContinuing(false);
    }
  };

  // Development builds only: `…/--/drive/document?type=…&sample=pick|upload|date` uses a generated picture.
  const fillSample = useEffectEvent((picture: PreparedFile, mode: string) => {
    // This block and the one below are what lets Metro leave the sample out of production bundles.
    if (__DEV__) {
      if (!mounted.current) {
        discard(picture.uri);
        return;
      }
      replaceFile(picture);
      const expiry = '2030-01-22';
      setDocumentNumber('SAMPLE-1');
      setExpiresOn(expiry);
      if (mode === 'upload') void send(picture, 'SAMPLE-1', expiry);
      if (mode === 'date') setPickingDate(true);
    }
  });
  useEffect(() => {
    if (__DEV__ && sample) {
      // eslint-disable-next-line @typescript-eslint/no-require-imports
      const { samplePicture } = require('@/dev/driver-fixture') as typeof import('@/dev/driver-fixture');
      void samplePicture().then((picture) => fillSample(picture, sample));
    }
  }, [sample]);

  const title = documentName(step.type, m);
  const frame = { title, ...(canEdit(profile) ? position : {}) };

  if (phase === 'done' || !replacing) {
    const renewal = profile.status === 'APPROVED';
    return (
      <StepScreen {...frame} error={failure} action={{ label: m.drive.continue, onPress: () => void goOn(), loading: continuing }}>
        <Card style={styles.card}>
          <View style={[styles.area, styles.areaEmpty]} accessible accessibilityLiveRegion="polite">
            <Icon name="check" size={36} color={colors.success} />
            <AppText variant="captionStrong" color={colors.tealDark}>
              {step.state === 'submitted' ? documentDetail(step, m, i18n) : m.drive.uploaded}
            </AppText>
          </View>
          <Button
            variant="soft"
            icon="retry"
            label={m.drive.replace}
            onPress={() => {
              changed();
              setReplacing(true);
            }}
          />
        </Card>
        <Notice body={canEdit(profile) ? m.drive.willCheck : m.drive.beingChecked} />
        {renewal ? <Notice body={m.drive.oldStaysValid} /> : null}
      </StepScreen>
    );
  }

  const uploading = phase === 'uploading';
  const percent = Math.round(progress * 100);
  const photoOnly = step.type === 'PHOTO' || step.type === 'VEHICLE_PHOTO';
  const canSend = !!file && !preparing;

  return (
    <StepScreen
      {...frame}
      action={{
        label: uploading ? interpolate(m.drive.uploading, { percent }) : phase === 'failed' ? m.common.retry : m.drive.upload,
        onPress: () => void send(),
        disabled: !canSend || uploading,
      }}>
      {phase === 'failed' && failure ? <Notice tone="danger" title={m.drive.uploadFailedTitle} body={failure} /> : null}
      {phase !== 'failed' && step.state === 'rejected' ? (
        <Notice tone="danger" title={m.drive.uploadAgainTitle} body={step.rejectionReason ?? m.drive.stateRejected} />
      ) : null}
      {step.state === 'expiring' ? <Notice body={m.drive.oldStaysValid} /> : null}

      <Card style={styles.card}>
        <Preview file={file} type={step.type} preparing={preparing} />
        {uploading ? (
          <View style={styles.progress}>
            <View style={styles.track} accessibilityRole="progressbar" accessibilityValue={{ min: 0, max: 100, now: percent }}>
              <View style={[styles.fill, { width: `${percent}%` }]} />
            </View>
            <AppText variant="caption" color={colors.gray}>
              {interpolate(m.drive.keepOpen, { percent })}
            </AppText>
          </View>
        ) : (
          <View style={styles.actions}>
            <View style={styles.flex}>
              <Button variant="soft" icon="camera" label={file ? m.drive.retake : m.drive.takePhoto} disabled={preparing} onPress={() => void choose('camera')} />
            </View>
            <View style={styles.flex}>
              <Button variant="soft" icon="image" label={file ? m.drive.chooseAnother : m.drive.gallery} disabled={preparing} onPress={() => void choose('library')} />
            </View>
            {photoOnly || file ? null : (
              <Button variant="soft" icon="file" label={m.drive.pdf} disabled={preparing} onPress={() => void choose('pdf')} />
            )}
          </View>
        )}
        {notice ? (
          <View style={styles.notice}>
            <Notice tone="danger" body={notice.body} />
            {notice.settings ? <Button variant="ghost" label={m.drive.openSettings} onPress={() => void Linking.openSettings()} /> : null}
          </View>
        ) : null}
        {file && file.contentType !== 'application/pdf' && !uploading ? (
          <AppText variant="caption" color={colors.gray}>
            {m.drive.checkPreview}
          </AppText>
        ) : null}
      </Card>

      {required?.numberRequired || required?.expiryRequired ? (
        <Card style={styles.card}>
          {required.numberRequired ? (
            <TextField
              label={m.drive.documentNumber}
              value={documentNumber}
              onChangeText={(text) => {
                setDocumentNumber(text);
                changed();
              }}
              editable={!uploading}
              error={errors.documentNumber}
              placeholder={m.drive.numberExample}
              autoCapitalize="characters"
              // The number must not end up in the keyboard's dictionary or a password manager.
              autoCorrect={false}
              spellCheck={false}
              autoComplete="off"
              importantForAutofill="no"
              maxLength={64}
            />
          ) : null}
          {required.expiryRequired ? (
            <PickerField
              label={m.drive.expiryDate}
              value={expiresOn ? formatDay(expiresOn, i18n) : undefined}
              placeholder={m.drive.chooseDate}
              icon="calendar"
              error={errors.expiresOn}
              disabled={uploading}
              onPress={() => setPickingDate(true)}
            />
          ) : null}
        </Card>
      ) : null}

      {file || uploading ? null : (
        <Card>
          <Tips items={tipsFor(step.type, m)} />
        </Card>
      )}

      {pickingDate ? (
        <DateSheet
          title={m.drive.expiryDate}
          value={expiresOn}
          min={today}
          onClose={() => setPickingDate(false)}
          onSelect={(date) => {
            setExpiresOn(date);
            changed();
            setPickingDate(false);
          }}
        />
      ) : null}
    </StepScreen>
  );
}

function failureText(error: unknown, m: Messages): string {
  if (error instanceof StorageError) return error.status >= 500 ? m.drive.errorGeneric : m.drive.uploadRefusedBody;
  if (error instanceof ApiError) {
    if (error.code === NETWORK_ERROR) return m.drive.uploadFailedBody;
    // The file itself was refused (wrong type, damaged) rather than an answer in the form.
    if (error.code === 'VALIDATION_FAILED' && !error.problem.errors?.some((e) => e.field === 'documentNumber' || e.field === 'expiresOn')) {
      return m.drive.uploadRefusedBody;
    }
    return driverErrorMessage(error, m);
  }
  return m.drive.uploadFailedBody;
}

function tipsFor(type: DocumentType, m: Messages): string[] {
  if (type === 'PHOTO') return [m.drive.tipFace, m.drive.tipSharp];
  if (type === 'VEHICLE_PHOTO') return [m.drive.tipPlate, m.drive.tipSharp];
  return [m.drive.tipLight, m.drive.tipSharp, m.drive.tipOriginal];
}

function Preview({ file, type, preparing }: { file: PreparedFile | null; type: DocumentType; preparing: boolean }) {
  const { m } = useI18n();
  if (file && file.contentType !== 'application/pdf') {
    return (
      <Image
        source={{ uri: file.uri }}
        // Identity documents are never kept in the image cache.
        cachePolicy="none"
        contentFit="contain"
        accessibilityLabel={m.drive.previewLabel}
        style={[styles.area, styles.areaPhoto]}
      />
    );
  }
  const hint = type === 'PHOTO' ? m.drive.frameHintPhoto : type === 'VEHICLE_PHOTO' ? m.drive.frameHintVehicle : m.drive.frameHint;
  return (
    <View style={[styles.area, styles.areaEmpty]}>
      {preparing ? <ActivityIndicator color={colors.teal} /> : <Icon name={type === 'PHOTO' ? 'person' : 'file'} size={36} color={colors.teal} />}
      <AppText variant="captionStrong" color={colors.tealDark} align="center">
        {preparing ? m.drive.preparing : file ? m.drive.pdfReady : hint}
      </AppText>
    </View>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  card: { gap: spacing.md },
  area: { height: 200, borderRadius: radius.md, overflow: 'hidden' },
  areaPhoto: { backgroundColor: colors.dark },
  areaEmpty: {
    backgroundColor: colors.tealBg,
    borderWidth: 1.5,
    borderStyle: 'dashed',
    borderColor: colors.teal,
    alignItems: 'center',
    justifyContent: 'center',
    gap: spacing.sm,
    padding: spacing.lg,
  },
  actions: { flexDirection: 'row', gap: spacing.sm },
  notice: { gap: spacing.xs },
  progress: { gap: spacing.sm },
  track: { height: 8, borderRadius: 4, backgroundColor: colors.line, overflow: 'hidden' },
  fill: { height: 8, borderRadius: 4, backgroundColor: colors.amber },
});
