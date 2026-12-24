/**
 * Amharic catalogue. DRAFT: written by the engineering team; a native speaker must review every string before
 * the pilot (tracked in IMPLEMENTATION_PLAN.md). Missing keys are a TypeScript error.
 */
import type { Messages } from './en';

export const am: Messages = {
  common: {
    appName: 'Condo Ride',
    retry: 'እንደገና ይሞክሩ',
    comingSoon: 'በቅርቡ ይመጣል',
    offline: 'ከኢንተርኔት ጋር አልተገናኙም። የተቀመጠ መረጃ እያሳየን ነው።',
  },
  language: {
    label: 'ቋንቋ',
    am: 'አማርኛ',
    en: 'English',
  },
  welcome: {
    title: 'ጉዞን ይጋሩ።\nየከፍተኛ ሰዓት ሰልፍን ያስቀሩ።',
    subtitle: 'ከኮንዶሚኒየምዎ ወደ ከተማ የታቀዱ የጋራ ጉዞዎች። በተወሰነ መስመር ላይ ወንበር ይያዙ — ከአቅራቢያ ማቆሚያ ወይም ከብሎክዎ።',
    getStarted: 'ይጀምሩ',
    drive: 'መኪናዬን አጋርቼ ማሽከርከር እፈልጋለሁ',
    devPreviewPassenger: 'የገንቢ ቅድመ እይታ፦ ተሳፋሪ',
    devPreviewDriver: 'የገንቢ ቅድመ እይታ፦ አሽከርካሪ',
    signInSoon: 'በስልክ መግባት በሚቀጥለው ስሪት ይመጣል።',
  },
  tabs: {
    home: 'መነሻ',
    rides: 'ጉዞዎቼ',
    alerts: 'ማሳወቂያዎች',
    account: 'መለያ',
    today: 'ዛሬ',
    trips: 'ጉዞዎች',
    earnings: 'ገቢ',
    profile: 'መገለጫ',
  },
  home: {
    greetingMorning: 'እንደምን አደሩ',
    greetingAfternoon: 'እንደምን ዋሉ',
    greetingEvening: 'እንደምን አመሹ',
    subtitle: 'ከኮንዶሚኒየምዎ የታቀዱ የጋራ ጉዞዎች',
    whereTo: 'ወዴት ይሄዳሉ?',
    today: 'ዛሬ',
    departingSoon: 'በአቅራቢያዎ በቅርቡ የሚነሱ',
    noRidesYet: 'የታተሙ ጉዞዎች እዚህ ይታያሉ።',
    mapPlaceholder: 'የቀጥታ ካርታ',
    serverOnline: 'ከCondo Ride ጋር ተገናኝቷል',
    serverOffline: 'Condo Rideን ማግኘት አልተቻለም',
    enRouteOn: 'በጉዞ ላይ ማስያዝ ተፈቅዷል',
  },
  rides: {
    title: 'ጉዞዎቼ',
    empty: 'የያዟቸው ወንበሮች እዚህ ይታያሉ።',
  },
  alerts: {
    title: 'የመስመር ማሳወቂያዎች',
    empty: 'አሽከርካሪ በመስመሩ ላይ ጉዞ ሲያትም እንዲነገርዎ መስመር ያስቀምጡ።',
  },
  account: {
    title: 'መለያ',
    display: 'ማሳያ',
    clock: 'ሰዓት',
    clockEthiopian: 'የኢትዮጵያ',
    clockInternational: 'ዓለም አቀፍ',
    calendar: 'የቀን መቁጠሪያ',
    calendarEthiopian: 'የኢትዮጵያ',
    calendarGregorian: 'ግሪጎሪያን',
    preview: 'አሁን',
    switchToDriver: 'ወደ ማሽከርከር ይቀይሩ',
    switchToPassenger: 'ወደ መሳፈር ይቀይሩ',
    signOut: 'ይውጡ',
    version: 'ስሪት',
  },
  driver: {
    todayTitle: 'ዛሬ',
    todayEmpty: 'ማስያዣ መቀበል ለመጀመር በአንዱ መስመርዎ ላይ ጉዞ ያትሙ።',
    tripsTitle: 'ጉዞዎች',
    tripsEmpty: 'ያተሟቸው እና ያለፉ ጉዞዎች እዚህ ይታያሉ።',
    earningsTitle: 'ገቢ',
    earningsEmpty: 'ገቢዎ እና ኮሚሽንዎ ከመጀመሪያው ጉዞ በኋላ እዚህ ይታያሉ።',
    profileTitle: 'የአሽከርካሪ መገለጫ',
  },
};
