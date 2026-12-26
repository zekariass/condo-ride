"use client";

import { useParams } from "next/navigation";
import { useEffect, useState, useSyncExternalStore, type ReactNode } from "react";

import { Logo } from "@/components/logo";
import { fill, mapLink, moment, readTrip, TEXTS, type Answer, type Language, type SharedStop, type SharedTrip } from "@/lib/shared-trip";

const EVERY_MS = 15_000;
/** Ethiopian police (D-20). The app gets its numbers from the server; this page has to work when nothing else does. */
const POLICE = "991";

/** Asks at once, then every 15 seconds while somebody looks at the page, until the link has ended. */
function useTrip(token: string): { answer: Answer | null; last: SharedTrip | null } {
  const [answer, setAnswer] = useState<Answer | null>(null);
  const [last, setLast] = useState<SharedTrip | null>(null);
  useEffect(() => {
    const ended = new AbortController();
    let timer: ReturnType<typeof setTimeout> | undefined;
    let busy = false;
    const ask = async () => {
      clearTimeout(timer);
      if (busy || document.hidden) return;
      busy = true;
      const next = await readTrip(token, ended.signal);
      busy = false;
      if (ended.signal.aborted) return;
      setAnswer(next);
      if (next !== "failed" && next !== "gone") setLast(next.trip);
      if (next !== "gone") timer = setTimeout(ask, EVERY_MS);
    };
    void ask();
    document.addEventListener("visibilitychange", ask);
    return () => {
      ended.abort();
      clearTimeout(timer);
      document.removeEventListener("visibilitychange", ask);
    };
  }, [token]);
  return { answer, last };
}

const LANGUAGE_KEY = "condo-ride.language";
const languageChanged = new EventTarget();

function readLanguage(): Language {
  try {
    const chosen = localStorage.getItem(LANGUAGE_KEY);
    if (chosen === "am" || chosen === "en") return chosen;
  } catch {
    // Storage is blocked: the browser's language counts.
  }
  return navigator.language.startsWith("am") ? "am" : "en";
}

function useLanguage(): [Language, (next: Language) => void] {
  const [picked, setPicked] = useState<Language | null>(null);
  const stored = useSyncExternalStore(
    (changed) => {
      languageChanged.addEventListener("change", changed);
      return () => languageChanged.removeEventListener("change", changed);
    },
    readLanguage,
    () => "en" as const,
  );
  return [
    picked ?? stored,
    (next) => {
      setPicked(next);
      try {
        localStorage.setItem(LANGUAGE_KEY, next);
      } catch {
        // Kept for this visit only.
      }
      languageChanged.dispatchEvent(new Event("change"));
    },
  ];
}

export function SharedTripPage() {
  const { token } = useParams<{ token: string }>();
  const { answer, last } = useTrip(token);
  const [language, setLanguage] = useLanguage();
  const m = TEXTS[language];
  return (
    <Frame lang={language} action={<button type="button" lang={language === "en" ? "am" : "en"} className="rounded-control px-3 py-2 text-sm font-semibold text-teal" onClick={() => setLanguage(language === "en" ? "am" : "en")}>{m.other}</button>}>
      {answer === "gone" ? (
        <Card>
          <h1 className="text-xl font-bold">{m.gone}</h1>
          <p className="text-muted">{m.goneBody}</p>
        </Card>
      ) : last ? (
        <Trip trip={last} language={language} stale={answer === "failed"} />
      ) : answer === "failed" ? (
        <Notice>{m.failed}</Notice>
      ) : (
        <p className="py-10 text-center text-muted">{m.loading}</p>
      )}
    </Frame>
  );
}

/** Before the browser has taken over. */
export function Waiting() {
  return (
    <Frame lang="en">
      <p className="py-10 text-center text-muted">{TEXTS.en.loading}</p>
    </Frame>
  );
}

function Frame({ lang, action, children }: { lang: Language; action?: ReactNode; children: ReactNode }) {
  return (
    <div lang={lang} className="mx-auto flex w-full max-w-md flex-col gap-4 px-5 pt-4 pb-10">
      <header className="flex min-h-11 items-center justify-between">
        <Logo tone="dark" />
        {action}
      </header>
      {children}
    </div>
  );
}

function Trip({ trip, language, stale }: { trip: SharedTrip; language: Language; stale: boolean }) {
  const m = TEXTS[language];
  const name = trip.name || m.somebody;
  const time = (instant: string) => moment(instant, trip.serverTime, language);
  const { details, help } = trip;
  const over = trip.state === "ARRIVED" || trip.state === "ENDED";
  return (
    <>
      {stale ? <Notice>{fill(m.offline, { time: time(trip.serverTime) })}</Notice> : null}
      {help ? <Help help={help} now={trip.serverTime} language={language} name={name} /> : null}
      {trip.state === "ARRIVED" ? (
        <Hero tone={help && !help.safeAt ? "teal" : "success"} title={fill(m.arrived, { name })} body={trip.endedAt ? fill(m.arrivedAt, { time: time(trip.endedAt) }) : undefined} />
      ) : trip.state === "ENDED" ? (
        <Hero tone="ink" title={m.ended} body={fill(m.endedBody, { name })} />
      ) : details ? (
        <Hero
          tone="teal"
          title={fill(trip.state === "ON_BOARD" ? m.onBoard : trip.driverSharing ? m.waitingDriver : m.waiting, { name })}
          body={trip.state === "ON_BOARD" ? fill(m.onBoardBody, { time: time(expected(details.to)) }) : fill(trip.driverSharing ? m.waitingDriverBody : m.waitingBody, { time: time(expected(details.from)) })}
        />
      ) : null}
      {details ? (
        <>
          <Card>
            <Stop stop={details.from} label={trip.driverSharing ? m.start : trip.state === "WAITING" ? m.getOn : m.gotOn} language={language} now={trip.serverTime} />
            <Stop stop={details.to} label={m.arrival} language={language} now={trip.serverTime} last />
          </Card>
          <Card>
            <p className="font-semibold">{vehicleName(details.vehicle, language)}</p>
            <p className="text-2xl font-bold tracking-wide">{details.vehicle.plate}</p>
            {details.driverFirstName ? <p className="text-muted">{fill(m.driver, { name: details.driverFirstName })}</p> : null}
          </Card>
          {details.position ? <Action href={mapLink(details.position)}>{m.car}</Action> : null}
        </>
      ) : null}
      <p className="text-center text-sm text-muted">
        {over && !details ? m.over : `${details?.position ? fill(m.carAt, { time: time(details.position.recordedAt) }) : details && !over ? m.carNone : ""} ${m.updates}`.trim()}
      </p>
    </>
  );
}

function Help({ help, now, language, name }: { now: string; help: NonNullable<SharedTrip["help"]>; language: Language; name: string }) {
  const m = TEXTS[language];
  const time = (instant: string) => moment(instant, now, language);
  if (help.safeAt) {
    return <Hero tone="success" title={fill(m.safe, { name })} body={fill(m.safeBody, { called: time(help.calledAt), time: time(help.safeAt) })} />;
  }
  return (
    <>
      <Hero tone="danger" title={fill(m.help, { name })} body={fill(m.helpBody, { time: time(help.calledAt), police: POLICE })} alert />
      <Action href={`tel:${POLICE}`} tone="danger">
        {fill(m.callPolice, { police: POLICE })}
      </Action>
      {help.location ? (
        <>
          <Action href={mapLink(help.location)} tone="outline">
            {m.phone}
          </Action>
          {help.locationAt ? <p className="text-center text-sm text-muted">{fill(m.phoneAt, { time: time(help.locationAt) })}</p> : null}
        </>
      ) : null}
    </>
  );
}

const expected = (stop: SharedStop) => stop.expectedAt ?? stop.at;

function vehicleName(vehicle: NonNullable<SharedTrip["details"]>["vehicle"], language: Language): string {
  return [(language === "am" && vehicle.colourAm) || vehicle.colourEn, vehicle.make, vehicle.model].filter(Boolean).join(" ");
}

function Stop({ stop, label, language, now, last }: { stop: SharedStop; label: string; language: Language; now: string; last?: boolean }) {
  return (
    <div className="flex gap-3">
      <span aria-hidden className={`w-1 shrink-0 rounded-full ${last ? "bg-amber" : "bg-teal"}`} />
      <div>
        <p className="text-sm text-muted">{label}</p>
        <p className="font-semibold">{`${moment(expected(stop), now, language)} · ${language === "am" ? stop.nameAm : stop.nameEn}`}</p>
      </div>
    </div>
  );
}

const HEROES = { teal: "bg-teal", success: "bg-success", danger: "bg-danger", ink: "bg-ink" } as const;

function Hero({ tone, title, body, alert }: { tone: keyof typeof HEROES; title: string; body?: string; alert?: boolean }) {
  return (
    <section role={alert ? "alert" : undefined} className={`flex flex-col gap-1 rounded-card p-5 text-white ${HEROES[tone]}`}>
      <h1 className="text-2xl leading-tight font-bold">{title}</h1>
      {body ? <p>{body}</p> : null}
    </section>
  );
}

const ACTIONS = { teal: "bg-teal text-white", danger: "bg-danger text-white", outline: "border-2 border-danger bg-white text-danger" } as const;

function Action({ href, tone = "teal", children }: { href: string; tone?: keyof typeof ACTIONS; children: ReactNode }) {
  const outside = href.startsWith("https:");
  return (
    <a href={href} target={outside ? "_blank" : undefined} rel={outside ? "noreferrer" : undefined} className={`flex min-h-13 items-center justify-center rounded-control px-4 text-center font-semibold ${ACTIONS[tone]}`}>
      {children}
    </a>
  );
}

function Card({ children }: { children: ReactNode }) {
  return <section className="flex flex-col gap-3 rounded-card bg-white p-4">{children}</section>;
}

function Notice({ children }: { children: ReactNode }) {
  return (
    <p role="status" className="rounded-card bg-amber-light p-4 text-amber-dark">
      {children}
    </p>
  );
}
