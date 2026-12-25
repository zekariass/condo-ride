import { useState } from 'react';
import { Alert, StyleSheet, View } from 'react-native';
import { useLocalSearchParams } from 'expo-router';

import { driverApi, reloadDriverProfile, useOperatorTypes, useVehicleCategories } from '@/api/driver';
import type { DriverProfile, NewVehicle, Vehicle, VehicleRelation } from '@/api/driver-types';
import { Labelled, Notice, TextField } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { WithProfile } from '@/components/driver/with-profile';
import { AppText, Card, Chip } from '@/components/ui';
import { applicationSteps } from '@/driver/application';
import { COLOURS, colourFields, colourNamed, type ColourName } from '@/driver/colours';
import { driverErrorMessage, fieldErrors } from '@/driver/texts';
import { todayInAddis, useAdvance, useStepPosition } from '@/driver/use-application';
import { interpolate, useI18n } from '@/i18n/i18n';
import { spacing } from '@/theme/tokens';

const OLDEST_YEAR = 1980;

/** D10 Your vehicle (Figma 54:121). */
export default function VehicleScreen() {
  const { m } = useI18n();
  const { id } = useLocalSearchParams<{ id?: string }>();
  return <WithProfile title={m.drive.vehicleTitle}>{(profile) => <VehicleForm key={id ?? 'new'} profile={profile} id={id} />}</WithProfile>;
}

function VehicleForm({ profile, id }: { profile: DriverProfile; id?: string }) {
  const { m, language } = useI18n();
  const advance = useAdvance();
  const operators = useOperatorTypes();
  const categories = useVehicleCategories();
  const existing = profile.vehicles.find((vehicle) => vehicle.id === id);

  const [relation, setRelation] = useState<VehicleRelation | null>(existing?.relation ?? null);
  const [chosenCategory, setCategory] = useState<string | null>(existing?.categoryCode ?? null);
  const [plateCode, setPlateCode] = useState(existing?.plateCode ?? '');
  const [plateRegion, setPlateRegion] = useState(existing?.plateRegion ?? 'AA');
  const [plateNumber, setPlateNumber] = useState(existing?.plateNumber ?? '');
  const [make, setMake] = useState(existing?.make ?? '');
  const [model, setModel] = useState(existing?.model ?? '');
  const [year, setYear] = useState(existing ? String(existing.modelYear) : '');
  const [colour, setColour] = useState<ColourName | null>(colourNamed(existing?.colourEn));
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const allowed = operators.data?.find((o) => o.code === profile.operatorType)?.vehicleCategories;
  const options = (categories.data ?? []).filter((c) => !allowed || allowed.includes(c.code));
  const categoryCode = chosenCategory ?? (options.length === 1 ? options[0].code : null);

  const save = async () => {
    const maxYear = new Date().getUTCFullYear() + 1;
    const modelYear = Number(year);
    const found: Record<string, string> = {};
    const text = { plateCode, plateRegion, plateNumber, make, model };
    for (const [key, value] of Object.entries(text)) if (!value.trim()) found[key] = m.drive.required;
    if (!relation) found.relation = m.drive.required;
    if (!categoryCode) found.categoryCode = m.drive.required;
    if (!colour) found.colourEn = m.drive.required;
    if (!/^\d{4}$/.test(year) || modelYear < OLDEST_YEAR || modelYear > maxYear) {
      found.modelYear = interpolate(m.drive.yearInvalid, { min: OLDEST_YEAR, max: maxYear });
    }
    setErrors(found);
    setError(Object.keys(found).length > 0 ? m.drive.errorCheckFields : null);
    if (Object.keys(found).length > 0 || !relation || !categoryCode || !colour) return;

    const body: NewVehicle = {
      relation,
      categoryCode,
      plateCode: plateCode.trim().toUpperCase(),
      plateRegion: plateRegion.trim().toUpperCase(),
      plateNumber: plateNumber.trim().toUpperCase().replace(/\s+/g, ''),
      make: make.trim(),
      model: model.trim(),
      modelYear,
      ...colourFields(colour),
    };
    if (existing && !differs(body, existing) && existing.status !== 'REJECTED') {
      advance(profile);
      return;
    }
    // An officer compared the papers with the details as they are now; new details mean checking them again.
    const checked = profile.documents.some((d) => d.vehicleId === existing?.id && d.document?.status === 'APPROVED');
    if (existing && checked && differs(body, existing) && !(await confirmRecheck())) return;

    setBusy(true);
    try {
      await (existing ? driverApi.updateVehicle(existing.id, body) : driverApi.addVehicle(body));
      // The vehicle decides which vehicle documents are asked for.
      advance(await reloadDriverProfile());
    } catch (e) {
      setErrors(fieldErrors(e));
      setError(driverErrorMessage(e, m));
      setBusy(false);
    }
  };

  const confirmRecheck = () =>
    new Promise<boolean>((resolve) => {
      Alert.alert(
        m.drive.recheckTitle,
        m.drive.recheckBody,
        [
          { text: m.drive.cancel, style: 'cancel', onPress: () => resolve(false) },
          { text: m.drive.changeAnyway, onPress: () => resolve(true) },
        ],
        { cancelable: true, onDismiss: () => resolve(false) },
      );
    });

  const steps = applicationSteps(profile, todayInAddis());
  const position = useStepPosition(
    profile,
    steps,
    Math.max(1, steps.findIndex((s) => s.kind === 'vehicle' && s.vehicle?.id === id)),
    relation,
  );

  return (
    <StepScreen
      title={m.drive.vehicleTitle}
      {...position}
      error={error}
      action={{ label: m.drive.save, onPress: () => void save(), loading: busy }}>
      {existing?.status === 'REJECTED' && existing.reviewNote ? (
        <Notice tone="danger" title={m.drive.vehicleRejected} body={existing.reviewNote} />
      ) : null}
      <Card style={styles.card}>
        <Labelled label={m.drive.relationLabel} error={errors.relation} help={relation === 'AUTHORISED_DRIVER' ? m.drive.relationHelp : undefined}>
          <View style={styles.chips} accessibilityRole="radiogroup" accessibilityLabel={m.drive.relationLabel}>
            <Chip label={m.drive.relationOwner} selected={relation === 'OWNER'} onPress={() => setRelation('OWNER')} />
            <Chip label={m.drive.relationAuthorised} selected={relation === 'AUTHORISED_DRIVER'} onPress={() => setRelation('AUTHORISED_DRIVER')} />
          </View>
        </Labelled>
        <Labelled label={m.drive.category} error={errors.categoryCode ?? (categories.isError ? m.drive.errorOffline : undefined)}>
          <View style={styles.chips} accessibilityRole="radiogroup" accessibilityLabel={m.drive.category}>
            {options.map((c) => (
              <Chip key={c.code} label={language === 'am' ? c.nameAm : c.nameEn} selected={categoryCode === c.code} onPress={() => setCategory(c.code)} />
            ))}
            {categories.isError ? <Chip label={m.common.retry} selected={false} onPress={() => void categories.refetch()} /> : null}
          </View>
        </Labelled>
      </Card>
      <Card style={styles.card}>
        <AppText variant="bodyStrong">{m.drive.plate}</AppText>
        <View style={styles.row}>
          <View style={styles.flex}>
            <TextField label={m.drive.plateCode} value={plateCode} onChangeText={setPlateCode} error={errors.plateCode} placeholder="3" autoCapitalize="characters" autoCorrect={false} maxLength={8} />
          </View>
          <View style={styles.flex}>
            <TextField label={m.drive.plateRegion} value={plateRegion} onChangeText={setPlateRegion} error={errors.plateRegion} placeholder="AA" autoCapitalize="characters" autoCorrect={false} maxLength={8} />
          </View>
          <View style={styles.wide}>
            <TextField label={m.drive.plateNumber} value={plateNumber} onChangeText={setPlateNumber} error={errors.plateNumber} placeholder="B45123" autoCapitalize="characters" autoCorrect={false} maxLength={12} />
          </View>
        </View>
        <View style={styles.row}>
          <View style={styles.flex}>
            <TextField label={m.drive.make} value={make} onChangeText={setMake} error={errors.make} placeholder={m.drive.makeExample} autoCapitalize="words" maxLength={40} />
          </View>
          <View style={styles.flex}>
            <TextField label={m.drive.model} value={model} onChangeText={setModel} error={errors.model} placeholder={m.drive.modelExample} autoCapitalize="words" maxLength={40} />
          </View>
        </View>
        <TextField label={m.drive.year} value={year} onChangeText={(t) => setYear(t.replace(/\D/g, ''))} error={errors.modelYear} placeholder="2016" keyboardType="number-pad" maxLength={4} />
        <Labelled label={m.drive.colour} error={errors.colourEn}>
          <View style={styles.chips} accessibilityRole="radiogroup" accessibilityLabel={m.drive.colour}>
            {COLOURS.map((name) => (
              <Chip key={name} label={m.colours[name]} selected={colour === name} onPress={() => setColour(name)} />
            ))}
          </View>
        </Labelled>
      </Card>
    </StepScreen>
  );
}

function differs(body: NewVehicle, existing: Vehicle): boolean {
  return (Object.keys(body) as (keyof NewVehicle)[]).some((key) => body[key] !== existing[key]);
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  wide: { flex: 2 },
  card: { gap: spacing.lg },
  row: { flexDirection: 'row', gap: spacing.sm },
  chips: { flexDirection: 'row', flexWrap: 'wrap', gap: spacing.sm },
});
