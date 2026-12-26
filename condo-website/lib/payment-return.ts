import type { Language } from "./shared-trip";

/** Opens the app where it was (`scheme` in condo-mobile/app.config). */
export const APP_LINK = "condoride://";

/** W06. Coming back proves nothing: only the server knows whether money arrived, and the app asks it (payments §5). */
export const PAYMENT_RETURN: Record<Language, { other: string; title: string; body: string; button: string; closed: string; twice: string }> = {
  en: {
    other: "አማርኛ",
    title: "Go back to the app",
    body: "The Condo Ride app shows whether your payment has arrived. This can take a minute.",
    button: "Open Condo Ride",
    closed: "If nothing happens, close this page and open the app yourself.",
    twice: "Do not pay twice. If the app shows no payment, wait a few minutes and look again.",
  },
  am: {
    other: "English",
    title: "ወደ መተግበሪያው ይመለሱ",
    body: "ክፍያዎ መድረሱን የCondo Ride መተግበሪያ ያሳያል። እስከ አንድ ደቂቃ ሊወስድ ይችላል።",
    button: "Condo Rideን ይክፈቱ",
    closed: "ምንም ካልተከሰተ ይህን ገጽ ዘግተው መተግበሪያውን ራስዎ ይክፈቱ።",
    twice: "ሁለት ጊዜ አይክፈሉ። መተግበሪያው ክፍያውን ካላሳየ ጥቂት ደቂቃዎች ጠብቀው እንደገና ይመልከቱ።",
  },
};
