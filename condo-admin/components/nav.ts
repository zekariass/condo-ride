import {
  Bus,
  CalendarDays,
  Car,
  ChartColumn,
  CircleHelp,
  Gift,
  LayoutGrid,
  Map as MapIcon,
  MapPin,
  Route,
  Settings,
  Siren,
  Tag,
  Ticket,
  Users,
  Wallet,
  Zap,
  type LucideIcon,
} from "lucide-react";

export type NavItem = {
  href: string;
  label: string;
  icon: LucideIcon;
  /** Figma frame, when one exists. */
  frame?: string;
  /** IMPLEMENTATION_PLAN.md milestone that delivers the screen. */
  milestone: string;
  summary: string;
};

export type NavSection = { title: string; items: NavItem[] };

/** Sidebar of A01 (Figma node 26:6). Order and labels follow the design, except "Trips" ("Schedules & trips" there). */
export const NAV: NavSection[] = [
  {
    title: "Operations",
    items: [
      { href: "/", label: "Dashboard", icon: LayoutGrid, frame: "A01", milestone: "M7", summary: "How today goes: trips on the way, seats by departure hour, routes and delays." },
      { href: "/live-map", label: "Live map", icon: MapIcon, milestone: "M3", summary: "Trips in progress on their routes, with delay warnings." },
      { href: "/routes", label: "Routes & stops", icon: Route, frame: "A03", milestone: "M1", summary: "Directional routes, ordered stops, pickup zones and service hours." },
      { href: "/places", label: "Places", icon: MapPin, frame: "A04", milestone: "M1", summary: "Hubs, landmarks, destinations and stops, with aliases and the pickup compliance check." },
      { href: "/trips", label: "Trips", icon: CalendarDays, milestone: "M3", summary: "Published, running and past rides by status, route and day." },
      { href: "/bookings", label: "Bookings", icon: Ticket, milestone: "M3", summary: "Seat bookings, cancellations and no-shows." },
    ],
  },
  {
    title: "People",
    items: [
      { href: "/drivers", label: "Drivers", icon: Car, frame: "A02", milestone: "M2", summary: "Driver applications, document verification and approvals." },
      { href: "/vehicles", label: "Vehicles", icon: Bus, frame: "A05", milestone: "M2", summary: "Registered vehicles, their documents and drivers; suspend and reinstate." },
      { href: "/passengers", label: "Passengers", icon: Users, milestone: "M1", summary: "Passenger accounts and their bookings." },
      { href: "/safety", label: "Safety", icon: Siren, frame: "A10", milestone: "M7", summary: "Calls for help from passengers and drivers: who takes them and how they ended." },
      { href: "/support", label: "Support", icon: CircleHelp, frame: "A11", milestone: "M7", summary: "Questions and reports from passengers and drivers, and the answers to them." },
    ],
  },
  {
    title: "Money",
    items: [
      { href: "/payments", label: "Payments", icon: Wallet, frame: "A08", milestone: "M4", summary: "Commission that drivers owe on cash rides, approvals, limits and account checks." },
      { href: "/pricing", label: "Pricing", icon: Tag, frame: "A07", milestone: "M3", summary: "Platform-set fares: fixed per section or by distance, commission rules and approvals." },
      { href: "/rewards", label: "Rewards", icon: Gift, frame: "A12", milestone: "M7", summary: "What drivers and passengers can earn, and what it costs." },
    ],
  },
  {
    title: "System",
    items: [
      { href: "/reports", label: "Reports", icon: ChartColumn, frame: "A13", milestone: "M7", summary: "Trips, seats, demand and money by route and direction, and files for the authorities." },
      { href: "/peak-hours", label: "Peak hours & alerts", icon: Zap, frame: "A09", milestone: "M5", summary: "People waiting and free seats in peak hours, unmet alerts, and when peak hours are." },
      { href: "/settings", label: "Settings", icon: Settings, frame: "A06", milestone: "M2", summary: "Staff accounts, the app's rules, the audit log and data protection." },
    ],
  },
];

export const NAV_ITEMS = NAV.flatMap((section) => section.items);

export function navItem(href: string): NavItem {
  const item = NAV_ITEMS.find((i) => i.href === href);
  if (!item) throw new Error(`No nav item for ${href}`);
  return item;
}
