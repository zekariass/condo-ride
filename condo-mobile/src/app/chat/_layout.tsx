import { Stack } from 'expo-router';

// Development builds only: `…/--/chat/some?chat=<name>` answers calls and chat from src/dev (see there).
// Metro drops the require from production bundles because __DEV__ is false there.
// eslint-disable-next-line @typescript-eslint/no-require-imports
const ContactFixture: React.ComponentType | null = __DEV__ ? require('@/dev/contact-fixture').ContactFixture : null;

/** The chat of a booking, for its passenger and its driver alike. */
export default function ChatLayout() {
  return (
    <>
      {ContactFixture ? <ContactFixture /> : null}
      <Stack screenOptions={{ headerShown: false }} />
    </>
  );
}
