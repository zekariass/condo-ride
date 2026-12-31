import { Stack } from 'expo-router';

// Development builds only: `…/--/riding/…?rides=<name>` answers search and bookings from src/dev (see there).
// Metro drops the require from production bundles because __DEV__ is false there.
// eslint-disable-next-line @typescript-eslint/no-require-imports
const RidingFixture: React.ComponentType | null = __DEV__ ? require('@/dev/riding-fixture').RidingFixture : null;

// Development builds only: `chat=<name>` answers calls and chat from src/dev (see there).
// eslint-disable-next-line @typescript-eslint/no-require-imports
const ContactFixture: React.ComponentType | null = __DEV__ ? require('@/dev/contact-fixture').ContactFixture : null;

/** Search, ride details, booking and bookings, above the passenger tabs. */
export default function RidingLayout() {
  return (
    <>
      {RidingFixture ? <RidingFixture /> : null}
      {ContactFixture ? <ContactFixture /> : null}
      <Stack screenOptions={{ headerShown: false }} />
    </>
  );
}
