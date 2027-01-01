/** P04a Choose a place by its English or Amharic name (Figma 77:98). Mount it to open it. */
import { type ComponentRef, useRef, useState } from 'react';
import { FlatList, KeyboardAvoidingView, Modal, Platform, Pressable, StyleSheet, TextInput, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import type { Place } from '@/api/booking-types';
import { usePlaces } from '@/api/bookings';
import { Loading } from '@/components/driver/parts';
import { LoadFailed } from '@/components/trips/parts';
import { AppText, EmptyState, Icon } from '@/components/ui';
import { interpolate, useI18n } from '@/i18n/i18n';
import type { PlaceRef } from '@/riding/search';
import { colors, fontFamily, radius, spacing, touchTarget, typography } from '@/theme/tokens';
import { useSettled } from '@/trips/hooks';
import { nameOf } from '@/trips/texts';

export function PlacePicker({ title, suggestions, initialText = '', onSelect, onClose }: {
  title: string;
  /** Shown before anything is typed. */
  suggestions: PlaceRef[];
  initialText?: string;
  onSelect: (place: PlaceRef) => void;
  onClose: () => void;
}) {
  const { m, language } = useI18n();
  const [text, setText] = useState(initialText);
  const field = useRef<ComponentRef<typeof TextInput>>(null);
  const query = useSettled(text.trim(), 250);
  const places = usePlaces(query);
  const typed = text.trim().length > 0;
  const found: (PlaceRef & { type?: Place['type'] })[] = typed ? (query ? (places.data ?? []) : []) : suggestions;
  const waiting = typed && (query !== text.trim() || places.isPending);

  const kind = (type?: Place['type']) =>
    type ? { HUB: m.riding.placeHub, LANDMARK: m.riding.placeLandmark, DESTINATION: m.riding.placeDestination, STOP: m.riding.placeStop }[type] : null;

  return (
    <Modal animationType="slide" onRequestClose={onClose} onShow={() => field.current?.focus()}>
      <SafeAreaView edges={['top', 'bottom']} style={styles.safe}>
        <KeyboardAvoidingView style={styles.flex} behavior="padding">
          <View style={styles.header}>
            <Pressable accessibilityRole="button" accessibilityLabel={m.drive.back} hitSlop={8} onPress={onClose} style={styles.back}>
              <Icon name="back" size={24} />
            </Pressable>
            <AppText variant="heading" accessibilityRole="header" style={styles.flex}>
              {title}
            </AppText>
          </View>
          <View style={styles.field}>
            <Icon name="search" size={18} color={colors.gray} />
            <TextInput
              ref={field}
              // Android shows no keyboard for a field that has the focus before its window is there.
              autoFocus={Platform.OS === 'ios'}
              value={text}
              onChangeText={setText}
              autoCorrect={false}
              returnKeyType="search"
              accessibilityLabel={title}
              placeholder={m.riding.placeExample}
              placeholderTextColor={colors.gray}
              style={[styles.input, { fontFamily: language === 'am' ? fontFamily.ethiopic : fontFamily.latin }]}
            />
            {typed ? (
              <Pressable accessibilityRole="button" accessibilityLabel={m.riding.clear} hitSlop={12} onPress={() => setText('')}>
                <Icon name="close" size={16} color={colors.gray} />
              </Pressable>
            ) : null}
          </View>
          <FlatList
            data={found}
            keyExtractor={(place) => place.id}
            keyboardShouldPersistTaps="handled"
            contentContainerStyle={styles.list}
            ItemSeparatorComponent={Separator}
            renderItem={({ item }) => {
              const other = language === 'am' ? item.nameEn : item.nameAm;
              const detail = [other === nameOf(item, language) ? null : other, kind(item.type)].filter(Boolean).join(' · ');
              return (
                <Pressable accessibilityRole="button" accessibilityLabel={`${nameOf(item, language)}. ${detail}`} onPress={() => onSelect(item)} style={styles.row}>
                  <View style={styles.tile}>
                    <Icon name="location" size={18} color={colors.teal} />
                  </View>
                  <View style={styles.flex}>
                    <AppText variant="bodyStrong">{nameOf(item, language)}</AppText>
                    <AppText variant="caption" color={colors.gray}>
                      {detail}
                    </AppText>
                  </View>
                </Pressable>
              );
            }}
            ListEmptyComponent={
              waiting ? (
                <Loading />
              ) : typed && places.isError ? (
                <LoadFailed title={m.riding.placesFailed} error={places.error} busy={places.isFetching} onRetry={() => void places.refetch()} />
              ) : typed ? (
                <EmptyState icon="location" title={interpolate(m.riding.placeNone, { text: text.trim() })} body={m.riding.placeNoneBody} />
              ) : undefined
            }
            ListFooterComponent={
              typed ? undefined : (
                <AppText variant="caption" color={colors.gray} style={styles.help}>
                  {m.riding.placeHelp}
                </AppText>
              )
            }
          />
        </KeyboardAvoidingView>
      </SafeAreaView>
    </Modal>
  );
}

function Separator() {
  return <View style={styles.separator} />;
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: colors.bg },
  flex: { flex: 1 },
  header: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm, paddingHorizontal: spacing.md, minHeight: 56 },
  back: { width: 44, height: 44, alignItems: 'center', justifyContent: 'center' },
  field: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.sm,
    marginHorizontal: spacing.xl,
    minHeight: touchTarget,
    paddingHorizontal: spacing.md,
    borderWidth: 2,
    borderColor: colors.teal,
    borderRadius: radius.md,
    backgroundColor: colors.white,
  },
  input: { flex: 1, minHeight: touchTarget, fontSize: typography.body.fontSize, color: colors.dark },
  list: { padding: spacing.xl, paddingTop: spacing.md },
  row: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, minHeight: touchTarget + spacing.md },
  tile: { width: 40, height: 40, borderRadius: radius.md, backgroundColor: colors.tealBg, alignItems: 'center', justifyContent: 'center' },
  separator: { height: 1, backgroundColor: colors.line },
  help: { paddingTop: spacing.md },
});
