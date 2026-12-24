/** English catalogue. The shape of this object is the contract the Amharic catalogue must match. */
export const en = {
  common: {
    appName: 'Condo Ride',
    retry: 'Try again',
    comingSoon: 'Coming soon',
    offline: 'You are offline. Showing saved information.',
  },
  language: {
    label: 'Language',
    am: 'አማርኛ',
    en: 'English',
  },
  welcome: {
    title: 'Share the ride.\nSkip the peak-hour queue.',
    subtitle: 'Scheduled shared rides between your condo and the city. Book a seat on a fixed route — from a nearby stop or your block.',
    getStarted: 'Get started',
    drive: 'I want to drive & share my car',
    devPreviewPassenger: 'Developer preview: passenger',
    devPreviewDriver: 'Developer preview: driver',
    signInSoon: 'Phone sign-in arrives in the next release.',
  },
  tabs: {
    home: 'Home',
    rides: 'My Rides',
    alerts: 'Alerts',
    account: 'Account',
    today: 'Today',
    trips: 'Trips',
    earnings: 'Earnings',
    profile: 'Profile',
  },
  home: {
    greetingMorning: 'Good morning',
    greetingAfternoon: 'Good afternoon',
    greetingEvening: 'Good evening',
    subtitle: 'Scheduled shared rides from your condo',
    whereTo: 'Where to?',
    today: 'Today',
    departingSoon: 'Departing soon near you',
    noRidesYet: 'Published rides will appear here.',
    mapPlaceholder: 'Live map',
    serverOnline: 'Connected to Condo Ride',
    serverOffline: 'Cannot reach Condo Ride',
    enRouteOn: 'En-route booking is on',
  },
  rides: {
    title: 'My Rides',
    empty: 'Your booked seats will appear here.',
  },
  alerts: {
    title: 'Route alerts',
    empty: 'Save a route to be told when a driver publishes a ride on it.',
  },
  account: {
    title: 'Account',
    display: 'Display',
    clock: 'Time',
    clockEthiopian: 'Ethiopian',
    clockInternational: 'International',
    calendar: 'Calendar',
    calendarEthiopian: 'Ethiopian',
    calendarGregorian: 'Gregorian',
    preview: 'Now',
    switchToDriver: 'Switch to driving',
    switchToPassenger: 'Switch to riding',
    signOut: 'Sign out',
    version: 'Version',
  },
  driver: {
    todayTitle: 'Today',
    todayEmpty: 'Publish a trip on one of your routes to start taking bookings.',
    tripsTitle: 'Trips',
    tripsEmpty: 'Your published and past trips will appear here.',
    earningsTitle: 'Earnings',
    earningsEmpty: 'Your earnings and commission will appear here after your first trip.',
    profileTitle: 'Driver profile',
  },
} as const;

type Widen<T> = { readonly [K in keyof T]: T[K] extends string ? string : Widen<T[K]> };

/** Every catalogue has exactly the keys of the English one. */
export type Messages = Widen<typeof en>;
