import { useState } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';

import { driverApi, keepDriverProfile, reloadDriverProfile, useOperatorTypes, useVehicleCategories } from '@/api/driver';
import { ApiError } from '@/api/client';
import { AppText, Button, Card, EmptyState, Icon } from '@/components/ui';
import { driverErrorMessage, listOf } from '@/driver/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { colors, radius, spacing } from '@/theme/tokens';

import { Loading, Notice, Tips } from './parts';
import { StepScreen } from './step-screen';

/** D08 How you drive (Figma 54:2): the operator type decides which documents are asked for. */
export function OperatorChoice() {
  const { m, language } = useI18n();
  const types = useOperatorTypes();
  const categories = useVehicleCategories();
  const [choice, setChoice] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const options = types.data ?? [];
  const chosen = choice ?? (options.length === 1 ? options[0].code : null);
  const name = (item: { nameEn: string; nameAm: string }) => (language === 'am' ? item.nameAm : item.nameEn);
  const categoryName = (code: string) => {
    const category = categories.data?.find((c) => c.code === code);
    return category ? name(category) : code;
  };

  const start = async () => {
    if (!chosen) return;
    setBusy(true);
    setError(null);
    try {
      // The screen underneath shows the application and moves on to its first step.
      keepDriverProfile(await driverApi.apply(chosen));
    } catch (e) {
      // Already applied (for example on another phone): continue that application.
      if (e instanceof ApiError && e.problem.status === 409 && (await reloadDriverProfile().catch(() => null))) return;
      setError(driverErrorMessage(e, m));
      setBusy(false);
    }
  };

  // Asked for only when the driver is not the owner, so it is not part of the count.
  const count = (option: (typeof options)[number]) => option.requiredDocuments.filter((d) => d.type !== 'OWNER_AUTHORISATION').length;

  return (
    <StepScreen
      title={m.drive.applyTitle}
      subtitle={interpolate(m.drive.step, { n: 1 })}
      progress={0.05}
      error={error}
      action={options.length > 0 ? { label: m.drive.start, onPress: () => void start(), disabled: !chosen, loading: busy } : undefined}>
      <AppText variant="title">{m.drive.operatorHeading}</AppText>
      <AppText variant="body" color={colors.gray}>
        {m.drive.operatorIntro}
      </AppText>

      {types.isPending ? <Loading /> : null}
      {types.isError && !types.data ? (
        <>
          <EmptyState icon="wifiOff" title={m.drive.loadFailed} body={m.drive.loadFailedBody} />
          <Button variant="secondary" label={m.common.retry} loading={types.isFetching} onPress={() => void types.refetch()} />
        </>
      ) : null}
      {types.data?.length === 0 ? <Notice tone="warning" body={m.drive.noOperators} /> : null}

      {options.length > 0 ? (
        <View accessibilityRole="radiogroup" accessibilityLabel={m.drive.operatorHeading} style={styles.options}>
          {options.map((option) => {
            const selected = option.code === chosen;
            const summary = interpolate(m.drive.operatorSummary, {
              vehicles: listOf(option.vehicleCategories.map(categoryName), language),
              count: count(option),
            });
            return (
              <Pressable
                key={option.code}
                accessibilityRole="radio"
                accessibilityState={{ selected }}
                accessibilityLabel={`${name(option)}. ${summary}`}
                onPress={() => setChoice(option.code)}
                style={[styles.option, selected && styles.optionSelected]}>
                <View style={styles.icon}>
                  <Icon name={option.vehicleCategories.includes('CAR') ? 'car' : 'bus'} color={colors.teal} />
                </View>
                <View style={styles.flex}>
                  <AppText variant="bodyStrong">{name(option)}</AppText>
                  <AppText variant="caption" color={colors.gray}>
                    {summary}
                  </AppText>
                </View>
                <View style={[styles.radio, selected && styles.radioSelected]} />
              </Pressable>
            );
          })}
        </View>
      ) : null}

      {options.length > 0 ? (
        <Card style={styles.ready}>
          <AppText variant="bodyStrong">{m.drive.readyTitle}</AppText>
          <Tips
            items={(options.find((o) => o.code === chosen) ?? options[0]).requiredDocuments
              .filter((d) => d.type !== 'OWNER_AUTHORISATION')
              .map((d) => m.documents[d.type] ?? d.type)}
          />
        </Card>
      ) : null}
      <Notice body={m.drive.savedNote} />
    </StepScreen>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  options: { gap: spacing.md },
  option: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.md,
    padding: spacing.lg,
    borderRadius: radius.lg,
    borderWidth: 2,
    borderColor: colors.line,
    backgroundColor: colors.white,
  },
  optionSelected: { borderColor: colors.teal },
  icon: { width: 44, height: 44, borderRadius: radius.md, backgroundColor: colors.tealBg, alignItems: 'center', justifyContent: 'center' },
  radio: { width: 22, height: 22, borderRadius: 11, borderWidth: 2, borderColor: colors.line },
  radioSelected: { borderWidth: 7, borderColor: colors.teal },
  ready: { gap: spacing.md },
});
