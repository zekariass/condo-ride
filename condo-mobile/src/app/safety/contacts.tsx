import { useState } from 'react';
import { Pressable, RefreshControl, StyleSheet, View } from 'react-native';

import { contactsChanged, MAX_CONTACTS, safetyApi, useTrustedContacts, type TrustedContact } from '@/api/safety';
import { Loading, Notice, TextField } from '@/components/driver/parts';
import { StepScreen } from '@/components/driver/step-screen';
import { Divider, LoadFailed, Sheet } from '@/components/trips/parts';
import { AppText, Button, Card } from '@/components/ui';
import { driverErrorMessage, fieldErrors } from '@/driver/texts';
import { interpolate, useI18n } from '@/i18n/i18n';
import { normalisePhone } from '@/lib/phone';
import { maskedPhone } from '@/safety/numbers';
import { colors, spacing, touchTarget } from '@/theme/tokens';
import { useDevParams } from '@/trips/dev-params';
import { useFresh, usePull } from '@/trips/hooks';

const MAX_NAME = 60;

/** P15b Trusted contacts (Figma 99:326), and P15c adding one (99:391). */
export default function TrustedContactsScreen() {
  return <Contacts key={useDevParams().link} />;
}

function Contacts() {
  const { m } = useI18n();
  const dev = useDevParams();
  const query = useTrustedContacts();
  useFresh(query.refetch);
  const pull = usePull(query.refetch);
  const contacts = query.data;
  const [adding, setAdding] = useState(dev.open === 'add');
  const [removing, setRemoving] = useState<TrustedContact | null>(null);
  const asked = removing ?? (__DEV__ && dev.open === 'remove' ? contacts?.[0] : undefined);
  return (
    <StepScreen title={m.safety.contacts} refreshControl={<RefreshControl {...pull} />}>
      <AppText variant="body" color={colors.gray}>
        {m.safety.contactsIntro}
      </AppText>
      {!contacts ? (
        query.isError ? (
          <LoadFailed title={m.safety.contactsFailed} error={query.error} busy={query.isFetching} onRetry={() => void query.refetch()} />
        ) : (
          <Loading />
        )
      ) : (
        <>
          {query.isError ? <Notice tone="warning" icon="wifiOff" body={m.common.offline} /> : null}
          {contacts.length > 0 ? (
            <Card style={styles.list}>
              {contacts.map((contact, i) => (
                <View key={contact.id}>
                  {i > 0 ? <Divider /> : null}
                  <Contact contact={contact} onRemove={() => setRemoving(contact)} />
                </View>
              ))}
            </Card>
          ) : null}
          {contacts.length < MAX_CONTACTS ? <Button variant="soft" icon="plus" label={m.safety.add} onPress={() => setAdding(true)} /> : null}
          <AppText variant="caption" color={colors.gray}>
            {interpolate(m.safety.contactsHelp, { max: MAX_CONTACTS })}
          </AppText>
        </>
      )}
      {adding ? <AddContact onClose={() => setAdding(false)} /> : null}
      {asked ? <RemoveContact key={asked.id} contact={asked} onClose={() => setRemoving(null)} /> : null}
    </StepScreen>
  );
}

function Contact({ contact, onRemove }: { contact: TrustedContact; onRemove: () => void }) {
  const { m } = useI18n();
  return (
    <View style={styles.contact}>
      <View style={styles.letter}>
        <AppText variant="bodyStrong" color={colors.teal}>
          {[...contact.name][0]}
        </AppText>
      </View>
      <View style={styles.flex}>
        <AppText variant="bodyStrong">{contact.name}</AppText>
        <AppText variant="caption" color={colors.gray}>
          {maskedPhone(contact.phone)}
        </AppText>
      </View>
      <Pressable accessibilityRole="button" accessibilityLabel={interpolate(m.safety.removeLabel, { name: contact.name })} onPress={onRemove} style={styles.remove}>
        <AppText variant="bodyStrong" color={colors.danger}>
          {m.safety.remove}
        </AppText>
      </Pressable>
    </View>
  );
}

function AddContact({ onClose }: { onClose: () => void }) {
  const { m } = useI18n();
  const [name, setName] = useState('');
  const [phone, setPhone] = useState('');
  const [busy, setBusy] = useState(false);
  const [errors, setErrors] = useState<{ name?: string; phone?: string; all?: string }>({});
  const add = async () => {
    const number = normalisePhone(phone);
    const missing = { ...(name.trim() ? {} : { name: m.safety.nameMissing }), ...(number ? {} : { phone: m.signIn.phoneInvalid }) };
    setErrors(missing);
    if (!number || !name.trim() || busy) return;
    setBusy(true);
    try {
      await safetyApi.addContact(name.trim(), number);
      await contactsChanged();
      onClose();
    } catch (error) {
      const { name: aboutName, phone: aboutPhone } = fieldErrors(error);
      setErrors({ name: aboutName, phone: aboutPhone, ...(aboutName || aboutPhone ? {} : { all: driverErrorMessage(error, m) }) });
      setBusy(false);
    }
  };
  return (
    <Sheet title={m.safety.add} onClose={onClose} footer={<Button variant="secondary" label={m.safety.agree} loading={busy} onPress={() => void add()} />}>
      <TextField label={m.safety.name} value={name} onChangeText={setName} maxLength={MAX_NAME} error={errors.name} autoComplete="off" autoCapitalize="words" />
      <TextField label={m.safety.phone} value={phone} onChangeText={setPhone} maxLength={20} error={errors.phone} keyboardType="phone-pad" autoComplete="off" placeholder="0911 234 567" />
      {errors.all ? <Notice tone="danger" body={errors.all} /> : null}
      <AppText variant="caption" color={colors.gray}>
        {m.safety.consent}
      </AppText>
    </Sheet>
  );
}

function RemoveContact({ contact, onClose }: { contact: TrustedContact; onClose: () => void }) {
  const { m } = useI18n();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const remove = async () => {
    setBusy(true);
    setError(null);
    try {
      await safetyApi.removeContact(contact.id);
      await contactsChanged();
      onClose();
    } catch (cause) {
      setError(driverErrorMessage(cause, m));
      setBusy(false);
    }
  };
  return (
    <Sheet
      title={interpolate(m.safety.removeTitle, { name: contact.name })}
      onClose={onClose}
      footer={
        <>
          <Button variant="danger" label={m.safety.remove} loading={busy} onPress={() => void remove()} />
          <Button variant="soft" label={m.safety.keep} onPress={onClose} />
        </>
      }>
      <AppText variant="body">{m.safety.removeBody}</AppText>
      {error ? <Notice tone="danger" body={error} /> : null}
    </Sheet>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  list: { paddingVertical: spacing.xs },
  contact: { flexDirection: 'row', alignItems: 'center', gap: spacing.md, paddingVertical: spacing.md },
  letter: { width: 40, height: 40, borderRadius: 20, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.tealBg },
  remove: { minHeight: touchTarget, justifyContent: 'center', paddingLeft: spacing.sm },
});
