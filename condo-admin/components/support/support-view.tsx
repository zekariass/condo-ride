"use client";

import { ArrowLeft } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";

import { ChatPanel } from "@/components/desk/chat-panel";
import { Panel, PhoneLink, Rows, Two, useChange } from "@/components/desk/parts";
import { Modal } from "@/components/modal";
import { ErrorBanner, wideSecondary } from "@/components/payments/parts";
import { RideStatusBadge } from "@/components/rides/badges";
import { cls } from "@/components/ui";
import { problemText } from "@/components/verification/action-dialog";
import { addSupportNoteAction, answerSupportCaseAction, closeSupportCaseAction, moveSupportCaseAction, supportChatAction, supportContactsAction, takeSupportCaseAction } from "@/lib/actions/support";
import { DESK_TOPICS, SUPPORT_OUTCOMES, type SupportCase, type SupportContacts, type SupportDesk, type SupportEntry, type SupportItem, type SupportOutcome, type SupportTopic } from "@/lib/api-types-m7";
import { formatAddisDateTime } from "@/lib/format";
import { t } from "@/lib/strings";

import { nameOf, StatusPill, TeamPill } from "./parts";

const s = t.support;
const TEXT_MAX = 2000;

/** A11a One request (Figma 102:571). `desks`: where I work, so that I know when a request leaves me. */
export function SupportView({ view, desks }: { view: SupportCase; desks: SupportDesk[] }) {
  const { supportCase: item } = view;
  const [dialog, setDialog] = useState<"move" | "close" | null>(null);
  const take = useChange();
  const name = nameOf(item);
  const closed = item.status === "CLOSED";
  return (
    <div className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <Link href="/support" className="inline-flex items-center gap-1.5 self-start text-xs font-semibold text-teal hover:text-teal-dark">
          <ArrowLeft size={14} aria-hidden />
          {s.back}
        </Link>
        <h1 className="text-2xl font-bold tracking-tight">{s.topic[item.topic]}</h1>
        <p className="text-[13px] text-muted">{`${item.code} · ${name}, ${t.safety.role[item.reporterRole].toLowerCase()} · ${formatAddisDateTime(item.createdAt)}`}</p>
      </header>

      <div className="flex flex-wrap items-center gap-3">
        <StatusPill status={item.status} />
        <TeamPill desk={item.desk} />
        <span className="flex-1 text-[13px] text-muted">
          {closed && item.closedAt
            ? [t.safety.closedAt(formatAddisDateTime(item.closedAt)), item.outcome ? s.outcome[item.outcome] : null].filter(Boolean).join(" · ")
            : view.mine
              ? s.mineNow
              : item.assignedTo
                ? s.takenBy(item.assignedTo)
                : s.notTaken}
        </span>
        {closed ? null : (
          <>
            {view.mine ? null : (
              <button type="button" disabled={take.pending} onClick={() => take.run(() => takeSupportCaseAction(item.id))} className={item.assignedTo ? wideSecondary : cls.btnPrimary}>
                {take.pending ? t.common.saving : s.take}
              </button>
            )}
            <button type="button" onClick={() => setDialog("move")} className={wideSecondary}>
              {s.move.button}
            </button>
            <button type="button" onClick={() => setDialog("close")} className={wideSecondary}>
              {s.close.button}
            </button>
          </>
        )}
      </div>
      {take.error ? <ErrorBanner>{problemText(take.error)}</ErrorBanner> : null}

      <div className="flex flex-col gap-5 xl:flex-row xl:items-start">
        <div className="flex min-w-0 flex-1 flex-col gap-5">
          <Panel title={s.conversation}>
            <ol className="flex flex-col gap-4">
              {view.entries.map((entry) => (
                <Entry key={entry.id} entry={entry} />
              ))}
            </ol>
          </Panel>
          <Write key={String(closed)} id={item.id} name={item.reporterName} closed={closed} />
        </div>
        <div className="flex w-full flex-col gap-5 xl:w-100">
          <Trip view={view} />
          <PhoneNumbers view={view} name={name} />
          {/* A question about a payment opens nobody's chat; after moving it to the other team it starts anew. */}
          {item.desk === "SAFETY" && view.ride ? <ChatPanel key={item.topic} read={() => supportChatAction(item.id)} /> : null}
        </div>
      </div>
      <Modal open={dialog === "move"} onClose={() => setDialog(null)} labelledBy="move-request">
        <MoveForm item={item} desks={desks} onClose={() => setDialog(null)} />
      </Modal>
      <Modal open={dialog === "close"} onClose={() => setDialog(null)} labelledBy="close-request">
        <CloseForm id={item.id} onClose={() => setDialog(null)} />
      </Modal>
    </div>
  );
}

function Entry({ entry: { type, by, byStaff, text, at } }: { entry: SupportEntry }) {
  const author = by || t.safety.noName;
  const when = <time dateTime={at}>{formatAddisDateTime(at)}</time>;
  if (type === "TAKEN" || type === "MOVED") {
    return (
      <li className="text-xs text-muted">
        {type === "TAKEN" ? s.by.taken(author) : s.by.moved(author, s.topic[text as SupportTopic] ?? "")} · {when}
      </li>
    );
  }
  const inside = type === "NOTE" || type === "CLOSED";
  return (
    <li className={`flex flex-col gap-1 ${inside ? "rounded-control bg-amber-light px-3 py-2.5" : ""}`}>
      <span className="text-xs font-medium text-muted">
        {type === "NOTE" ? s.by.note(author) : type === "CLOSED" ? s.by.closed(author) : byStaff ? s.by.staff(author) : author} · {when}
      </span>
      <span className="text-sm break-words whitespace-pre-wrap">{text}</span>
    </li>
  );
}

/** What was typed stays when one changes between the two, and when sending fails. */
function Write({ id, name, closed }: { id: string; name: string; closed: boolean }) {
  const [asNote, setAsNote] = useState(closed);
  const [text, setText] = useState("");
  const { run, pending, error } = useChange();
  const w = s.write;
  const hint = asNote ? w.noteHint : w.answerHint(name);
  const words = text.trim();
  return (
    <form
      className={`${cls.card} flex flex-col gap-3 p-5`}
      onSubmit={(e) => {
        e.preventDefault();
        if (words) run(() => (asNote ? addSupportNoteAction(id, words) : answerSupportCaseAction(id, words)), () => setText(""));
      }}
    >
      {closed ? (
        <p className="text-[13px] text-muted">{w.closed}</p>
      ) : (
        <div role="group" aria-label={w.answer} className="flex gap-1.5">
          {[false, true].map((note) => (
            <button
              key={String(note)}
              type="button"
              aria-pressed={asNote === note}
              disabled={pending}
              onClick={() => setAsNote(note)}
              className={`inline-flex h-8 items-center rounded-full border px-3 text-xs font-semibold transition-colors ${asNote === note ? "border-teal bg-teal text-white" : "border-line bg-white text-ink hover:bg-canvas"}`}
            >
              {note ? w.note : w.answer}
            </button>
          ))}
        </div>
      )}
      <textarea aria-label={hint} placeholder={hint} value={text} maxLength={TEXT_MAX} rows={4} readOnly={pending} onChange={(e) => setText(e.target.value)} className={`${cls.input} h-auto resize-y py-2.5 ${asNote ? "bg-amber-light/40" : ""}`} />
      {error ? <ErrorBanner>{problemText(error)}</ErrorBanner> : null}
      <button type="submit" disabled={pending || !words} className={`${asNote ? wideSecondary : cls.btnPrimary} self-end`}>
        {pending ? t.common.saving : asNote ? w.addNote : w.sendAnswer}
      </button>
    </form>
  );
}

function Trip({ view: { ride, trip } }: { view: SupportCase }) {
  const r = s.trip;
  if (!ride) {
    return (
      <Panel title={r.title}>
        <p className="text-[13px] text-muted">{r.none}</p>
      </Panel>
    );
  }
  return (
    <Panel title={r.title}>
      <Rows
        rows={[
          ...(trip
            ? ([
                [r.places, `${trip.fromEn} → ${trip.toEn}`],
                [r.booking, <Two key="b" top={`${trip.code} · ${t.safety.ride.seats(trip.seats)}`} sub={t.safety.ride.booking[trip.status]} />],
              ] as [string, React.ReactNode][])
            : []),
          [r.route, <Two key="r" top={`${ride.route.code} · ${ride.route.nameEn}`} sub={formatAddisDateTime(trip?.pickupAt ?? ride.departureAt)} />],
          [r.driver, ride.driver.firstName],
          [r.vehicle, <Two key="v" top={`${ride.vehicle.make} ${ride.vehicle.model}`} sub={ride.vehicle.plate} />],
          [r.status, <RideStatusBadge key="s" status={ride.status} />],
        ]}
      />
    </Panel>
  );
}

/** Masked until somebody asks: the API records who looked. They are gone again when the page is left. */
function PhoneNumbers({ view, name }: { view: SupportCase; name: string }) {
  const [contacts, setContacts] = useState<SupportContacts | null>(null);
  const { run, pending, error } = useChange();
  const p = t.safety.phones;
  // No number when the account was deleted; what is shown instead of the masked one then says so.
  const people = [
    { who: name, role: s.phones.asked, phone: contacts?.reporter.phone, instead: view.reporterPhoneMasked },
    ...(contacts?.driver ? [{ who: contacts.driver.name || t.safety.noName, role: p.driver, phone: contacts.driver.phone, instead: p.gone }] : []),
  ];
  const show = () =>
    run(async () => {
      const res = await supportContactsAction(view.supportCase.id);
      if (res.ok) setContacts(res.data);
      return res;
    });
  return (
    <Panel title={p.title}>
      <p className="text-xs text-muted">{p.recorded}</p>
      <Rows rows={people.map(({ who, role, phone, instead }, i) => [<Two key={i} top={who} sub={role} />, phone ? <PhoneLink key="p" phone={phone} /> : instead])} />
      {error ? <ErrorBanner>{problemText(error)}</ErrorBanner> : null}
      {contacts ? null : (
        <button type="button" disabled={pending} onClick={show} className={`${wideSecondary} self-start text-teal`}>
          {pending ? t.common.loading : p.show}
        </button>
      )}
    </Panel>
  );
}

function MoveForm({ item, desks, onClose }: { item: SupportItem; desks: SupportDesk[]; onClose: () => void }) {
  const [topic, setTopic] = useState<SupportTopic>(item.topic);
  const { run, pending, error } = useChange();
  const router = useRouter();
  const m = s.move;
  const leaves = !desks.some((desk) => DESK_TOPICS[desk].includes(topic));
  return (
    <form
      className="flex flex-col gap-4"
      onSubmit={(e) => {
        e.preventDefault();
        run(
          () => moveSupportCaseAction(item.id, topic),
          () => (leaves ? router.push("/support") : onClose()),
        );
      }}
    >
      <h2 id="move-request" className="text-base font-bold">
        {m.title}
      </h2>
      <p className="text-[13px] text-muted">{m.body}</p>
      <div className="grid grid-cols-2 gap-4">
        {(["SUPPORT", "SAFETY"] as const).map((desk) => (
          <fieldset key={desk} className="flex flex-col gap-3">
            <legend className="pb-2.5 text-xs font-semibold text-muted">{s.team[desk]}</legend>
            {DESK_TOPICS[desk].map((value) => (
              <Radio key={value} name="topic" label={s.topic[value]} checked={topic === value} value={value} onChange={() => setTopic(value)} />
            ))}
          </fieldset>
        ))}
      </div>
      {leaves ? <p className="rounded-control bg-amber-light px-3 py-2.5 text-[13px] font-medium text-amber-dark">{m.leaves}</p> : null}
      {error ? <ErrorBanner>{problemText(error)}</ErrorBanner> : null}
      <Buttons label={m.submit} disabled={topic === item.topic} pending={pending} onClose={onClose} />
    </form>
  );
}

function CloseForm({ id, onClose }: { id: string; onClose: () => void }) {
  const [outcome, setOutcome] = useState<SupportOutcome | null>(null);
  const [note, setNote] = useState("");
  const { run, pending, error } = useChange();
  const c = s.close;
  return (
    <form
      className="flex flex-col gap-4"
      onSubmit={(e) => {
        e.preventDefault();
        if (outcome && note.trim()) run(() => closeSupportCaseAction(id, { outcome, note: note.trim() }), onClose);
      }}
    >
      <h2 id="close-request" className="text-base font-bold">
        {c.title}
      </h2>
      <p className="text-[13px] text-muted">{c.body}</p>
      <fieldset className="flex flex-col gap-3">
        <legend className="sr-only">{c.how}</legend>
        {SUPPORT_OUTCOMES.map((value) => (
          <Radio key={value} name="outcome" label={c.outcome[value]} checked={outcome === value} value={value} onChange={() => setOutcome(value)} />
        ))}
      </fieldset>
      <textarea aria-label={c.note} placeholder={c.note} value={note} maxLength={TEXT_MAX} rows={2} onChange={(e) => setNote(e.target.value)} className={`${cls.input} h-auto resize-y py-2.5`} />
      {error ? <ErrorBanner>{problemText(error)}</ErrorBanner> : null}
      <Buttons label={c.button} disabled={!outcome || !note.trim()} pending={pending} onClose={onClose} />
    </form>
  );
}

const Radio = ({ label, ...input }: { label: string; name: string; value: string; checked: boolean; onChange: () => void }) => (
  <label className="flex items-center gap-2.5 text-[13px] font-medium">
    <input type="radio" {...input} className="size-4 accent-teal" />
    {label}
  </label>
);

const Buttons = ({ label, disabled, pending, onClose }: { label: string; disabled: boolean; pending: boolean; onClose: () => void }) => (
  <div className="flex justify-end gap-2">
    <button type="button" onClick={onClose} className={wideSecondary}>
      {t.common.cancel}
    </button>
    <button type="submit" disabled={pending || disabled} className={cls.btnPrimary}>
      {pending ? t.common.saving : label}
    </button>
  </div>
);
