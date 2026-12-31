import { Stack } from 'expo-router';

// Development builds only: `…/--/driving/…?trips=<name>` answers the trip endpoints from src/dev (see there).
// Metro drops the require from production bundles because __DEV__ is false there.
// eslint-disable-next-line @typescript-eslint/no-require-imports
const TripsFixture: React.ComponentType | null = __DEV__ ? require('@/dev/trips-fixture').TripsFixture : null;

// Development builds only: `chat=<name>` answers calls and chat from src/dev (see there).
// eslint-disable-next-line @typescript-eslint/no-require-imports
const ContactFixture: React.ComponentType | null = __DEV__ ? require('@/dev/contact-fixture').ContactFixture : null;

/** Publishing, trips and repeating trips, above the driver tabs. Only while driving. */
export default function DrivingLayout() {
  return (
    <>
      {TripsFixture ? <TripsFixture /> : null}
      {ContactFixture ? <ContactFixture /> : null}
      <Stack screenOptions={{ headerShown: false }} />
    </>
  );
}
