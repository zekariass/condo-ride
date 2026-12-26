"use client";

import { ArrowLeft, MapPin, Phone } from "lucide-react";
import Link from "next/link";
import { useState, useTransition, type ReactNode } from "react";

import { Modal } from "@/components/modal";
import { ErrorBanner, wideSecondary } from "@/components/payments/parts";
import { RideStatusBadge } from "@/components/rides/badges";
import { Card, cls } from "@/components/ui";
import { problemText } from "@/components/verification/action-dialog";
import { addIncidentNoteAction, closeIncidentAction, incidentContactsAction, takeIncidentAction } from "@/lib/actions/safety";
import type { ActionError } from "@/lib/api";
import { OUTCOMES, type Incident, type IncidentContacts, type IncidentEntry, type IncidentOutcome } from "@/lib/api-types-m7";
import { formatAddisDateTime, formatAddisTime } from "@/lib/format";
import { ago, coordinates, mapLink } from "@/lib/safety";
import { t } from "@/lib/strings";

import { IncidentPill, nameOf, vehicleOf } from "./parts";

const s = t.safety;
const NOTE_MAX = 1000;

/** One change at a time; what went wrong stays on the screen until the next try. */
function useChange() {
  const [error, setError] = useState<ActionError | null>(null);
  const [pending, start] = useTransition();
  const run = (work: () => Promise<{ ok: true } | ActionError>, done?: () => void) => {
    setError(null);
    start(async () => {
      const res = await work().catch((): ActionError => ({ ok: false, code: "NETWORK_ERROR", message: s.noAnswer }));
      if (res.ok) done?.();
      else setError(res);
    });
  };
  return { run, pending, error };
}

/** A10a One call for help (Figma 100:343). */
export function IncidentView({ incident: view, myName }: { incident: Incident; myName: string }) {
  const { incident: item, trip } = view;
  const { ride } = item;
  const name = nameOf(item);
  const [closing, setClosing] = useState(false);
  const take = useChange();
  const mine = item.status === "IN_PROGRESS" && item.handledBy === myName;
  return (
    <div className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <Link href="/safety" className="inline-flex items-center gap-1.5 self-start text-xs font-semibold text-teal hover:text-teal-dark">
          <ArrowLeft size={14} aria-hidden />
          {s.back}
        </Link>
        <h1 className="text-2xl font-bold tracking-tight">{s.heading(name)}</h1>
        <p className="text-[13px] text-muted">{s.sub(formatAddisDateTime(item.raisedAt), item.reporterRole, `${ride.route.code} ${ride.route.nameEn}`)}</p>
      </header>

      <div className="flex flex-wrap items-center gap-3">
        <IncidentPill status={item.status} />
        <span className="flex-1 text-[13px] text-muted">
          {item.status === "OPEN"
            ? s.nobody
            : item.closedAt
              ? `${s.closedAt(formatAddisDateTime(item.closedAt))}${item.outcome ? ` · ${s.outcome[item.outcome]}` : ""}`
              : s.tookIt(item.handledBy ?? "", item.takenAt ? formatAddisTime(item.takenAt) : "")}
          {item.safeAt ? <span className="font-semibold text-success"> · {s.safeAt(formatAddisTime(item.safeAt))}</span> : null}
        </span>
        {item.status === "CLOSED" || mine ? null : (
          <button type="button" disabled={take.pending} onClick={() => take.run(() => takeIncidentAction(item.id))} className={item.status === "OPEN" ? cls.btnUrgent : wideSecondary}>
            {take.pending ? t.common.saving : item.status === "OPEN" ? s.take : s.takeOver}
          </button>
        )}
        {item.status === "IN_PROGRESS" ? (
          <button type="button" onClick={() => setClosing(true)} className={cls.btnPrimary}>
            {s.close.button}
          </button>
        ) : null}
      </div>
      {take.error ? <ErrorBanner>{problemText(take.error)}</ErrorBanner> : null}

      <div className="flex flex-col gap-5 xl:flex-row xl:items-start">
        <div className="flex min-w-0 flex-1 flex-col gap-5">
          <Panel title={s.where.title}>
            <Rows
              rows={[
                [
                  s.where.phone,
                  view.phoneLocation ? <Two top={coordinates(view.phoneLocation.point)} sub={s.where.age(ago(view.phoneLocation.at, view.serverTime), view.phoneLocation.accuracyM)} /> : <Two top={s.where.unknown} sub={s.where.unknownBody} />,
                ],
                [s.where.vehicle, view.vehicle ? <Two top={coordinates(view.vehicle)} sub={ago(view.vehicle.recordedAt, view.serverTime)} /> : <Two top={s.where.unknown} />],
              ]}
            />
            <div className="flex flex-wrap gap-2">
              {view.phoneLocation ? <MapButton at={view.phoneLocation.point} label={s.where.phoneMap} /> : null}
              {view.vehicle ? <MapButton at={view.vehicle} label={s.where.vehicleMap} /> : null}
            </div>
          </Panel>

          <Panel title={s.ride.title}>
            <Rows
              rows={[
                [s.ride.vehicle, <Two key="v" top={vehicleOf(ride)} sub={ride.vehicle.plate} />],
                [s.ride.driver, ride.driver.firstName],
                [
                  s.ride.status,
                  <span key="s" className="flex flex-col items-start gap-1">
                    <RideStatusBadge status={ride.status} />
                    <span className="text-xs font-normal text-muted">
                      {ride.completedAt ? s.ride.ended(formatAddisDateTime(ride.completedAt)) : ride.startedAt ? s.ride.left(formatAddisTime(ride.startedAt)) : s.ride.leaves(formatAddisTime(ride.departureAt))}
                    </span>
                  </span>,
                ],
                ...(trip ? [[s.ride.trip, <Two key="t" top={`${trip.fromEn} → ${trip.toEn}`} sub={`${s.ride.booking[trip.status]} · ${s.ride.seats(trip.seats)} · ${trip.code}`} />] as [string, ReactNode]] : []),
              ]}
            />
          </Panel>
        </div>

        <div className="flex w-full flex-col gap-5 xl:w-110">
          <PhoneNumbers view={view} name={name} />
          <History view={view} />
        </div>
      </div>
      <CloseDialog id={item.id} open={closing} onClose={() => setClosing(false)} />
    </div>
  );
}

/** Masked until somebody asks: the API records who looked. They are gone again when the page is left. */
function PhoneNumbers({ view, name }: { view: Incident; name: string }) {
  const [contacts, setContacts] = useState<IncidentContacts | null>(null);
  const [error, setError] = useState<ActionError | null>(null);
  const [pending, start] = useTransition();
  const driverCalled = view.incident.reporterRole === "DRIVER";
  const told = view.texts.filter((text) => text.type === "CONTACT_SOS");
  const p = s.phones;
  const people: [string, string, string | null][] = contacts
    ? [
        [name, p.called, contacts.reporter.phone],
        ...(driverCalled ? [] : [[contacts.driver.name, p.driver, contacts.driver.phone] as [string, string, string]]),
        ...contacts.trustedContacts.map((one): [string, string, string] => [one.name, p.trusted, one.phone]),
      ]
    : [[name, p.called, view.reporterPhoneMasked], ...(driverCalled ? [] : [[view.incident.ride.driver.firstName, p.driver, null] as [string, string, null]])];
  const show = () => {
    setError(null);
    start(async () => {
      const res = await incidentContactsAction(view.incident.id).catch((): ActionError => ({ ok: false, code: "NETWORK_ERROR", message: s.noAnswer }));
      if (res.ok) setContacts(res.data);
      else setError(res);
    });
  };
  return (
    <Panel title={p.title}>
      <p className="text-xs text-muted">{p.recorded}</p>
      <Rows
        rows={people.map(([who, role, phone], i) => [
          <Two key={i} top={who} sub={role} />,
          contacts && phone ? (
            <a href={`tel:${phone}`} className="inline-flex items-center gap-1.5 text-teal hover:text-teal-dark">
              <Phone size={14} aria-hidden />
              {phone}
            </a>
          ) : (
            (phone ?? <span className="font-normal text-muted">{p.hidden}</span>)
          ),
        ])}
      />
      {error ? <ErrorBanner>{problemText(error)}</ErrorBanner> : null}
      {contacts ? null : (
        <button type="button" disabled={pending} onClick={show} className={`${wideSecondary} self-start text-teal`}>
          {pending ? t.common.loading : p.show}
        </button>
      )}
      <div className="flex flex-col gap-1 border-t border-line pt-3 text-xs text-muted">
        {told.length ? told.map((text, i) => <span key={i}>{p.sms(text.contactName ?? "", text.status, text.sentAt ? formatAddisTime(text.sentAt) : "")}</span>) : p.nobodyTold}
      </div>
    </Panel>
  );
}

function History({ view }: { view: Incident }) {
  const [note, setNote] = useState("");
  const { run, pending, error } = useChange();
  const h = s.history;
  return (
    <Panel title={h.title}>
      <ol className="flex flex-col gap-3">
        {view.entries.map((entry) => (
          <li key={entry.id} className="flex gap-4 text-[13px]">
            <time dateTime={entry.at} className="w-11 shrink-0 text-muted tabular-nums">
              {formatAddisTime(entry.at)}
            </time>
            <span className="flex min-w-0 flex-col gap-0.5">
              <span className="font-semibold">{said(entry)}</span>
              {entry.note ? <span className="break-words whitespace-pre-wrap text-muted">{entry.note}</span> : null}
            </span>
          </li>
        ))}
      </ol>
      <form
        className="flex flex-col gap-2.5"
        onSubmit={(e) => {
          e.preventDefault();
          if (note.trim()) run(() => addIncidentNoteAction(view.incident.id, note.trim()), () => setNote(""));
        }}
      >
        <textarea aria-label={h.placeholder} placeholder={h.placeholder} value={note} maxLength={NOTE_MAX} rows={2} onChange={(e) => setNote(e.target.value)} className={`${cls.input} h-auto resize-y py-2.5`} />
        {error ? <ErrorBanner>{problemText(error)}</ErrorBanner> : null}
        <button type="submit" disabled={pending || !note.trim()} className={`${wideSecondary} self-start text-teal`}>
          {pending ? t.common.saving : h.add}
        </button>
      </form>
    </Panel>
  );
}

function said({ type, by }: IncidentEntry): string {
  return type === "NOTE" ? by : s.history.said[type](by || s.noName);
}

/** State: close the call (Figma 100:636). */
function CloseDialog({ id, open, onClose }: { id: string; open: boolean; onClose: () => void }) {
  return (
    <Modal open={open} onClose={onClose} labelledBy="close-call">
      <CloseForm id={id} onClose={onClose} />
    </Modal>
  );
}

function CloseForm({ id, onClose }: { id: string; onClose: () => void }) {
  const [outcome, setOutcome] = useState<IncidentOutcome | null>(null);
  const [note, setNote] = useState("");
  const { run, pending, error } = useChange();
  const c = s.close;
  return (
    <form
      className="flex flex-col gap-4"
      onSubmit={(e) => {
        e.preventDefault();
        if (outcome && note.trim()) run(() => closeIncidentAction(id, { outcome, note: note.trim() }), onClose);
      }}
    >
      <h2 id="close-call" className="text-base font-bold">
        {c.title}
      </h2>
      <p className="text-[13px] text-muted">{c.body}</p>
      <fieldset className="flex flex-col gap-3">
        <legend className="sr-only">{c.how}</legend>
        {OUTCOMES.map((value) => (
          <label key={value} className="flex items-center gap-2.5 text-[13px] font-medium">
            <input type="radio" name="outcome" value={value} checked={outcome === value} onChange={() => setOutcome(value)} className="size-4 accent-teal" />
            {c.outcome[value]}
          </label>
        ))}
      </fieldset>
      <textarea aria-label={c.note} placeholder={c.note} value={note} maxLength={NOTE_MAX} rows={2} onChange={(e) => setNote(e.target.value)} className={`${cls.input} h-auto resize-y py-2.5`} />
      {error ? <ErrorBanner>{problemText(error)}</ErrorBanner> : null}
      <div className="flex justify-end gap-2">
        <button type="button" onClick={onClose} className={wideSecondary}>
          {t.common.cancel}
        </button>
        <button type="submit" disabled={pending || !outcome || !note.trim()} className={cls.btnPrimary}>
          {pending ? t.common.saving : c.button}
        </button>
      </div>
    </form>
  );
}

function Panel({ title, children }: { title: string; children: ReactNode }) {
  return (
    <Card className="flex flex-col gap-3.5 p-5">
      <h2 className="text-sm font-bold">{title}</h2>
      {children}
    </Card>
  );
}

function Rows({ rows }: { rows: [ReactNode, ReactNode][] }) {
  return (
    <dl className="flex flex-col gap-3 text-[13px]">
      {rows.map(([label, value], i) => (
        <div key={i} className="flex gap-4">
          <dt className="w-38 shrink-0 text-muted">{label}</dt>
          <dd className="min-w-0 font-semibold break-words">{value}</dd>
        </div>
      ))}
    </dl>
  );
}

const Two = ({ top, sub }: { top: string; sub?: string }) => (
  <span className="flex flex-col gap-0.5">
    <span className="font-semibold text-ink">{top}</span>
    {sub ? <span className="text-xs font-normal text-muted">{sub}</span> : null}
  </span>
);

const MapButton = ({ at, label }: { at: { lat: number; lng: number }; label: string }) => (
  <a href={mapLink(at)} target="_blank" rel="noreferrer" className={`${wideSecondary} text-teal`}>
    <MapPin size={16} aria-hidden />
    {label}
  </a>
);
