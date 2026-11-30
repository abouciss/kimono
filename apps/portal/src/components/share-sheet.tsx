"use client";

import { Choice, cx, InkBlot, Seal } from "@kimono/ui";
import { useState, type ReactNode } from "react";
import { useAppTint } from "./app-tint";
import { InkSheet } from "./ink-sheet";
import { LineIcon } from "./line-icon";
import { usePeopleBook, type Person } from "./people-search";
import { Portrait } from "./portrait";
import { AccessChoice, ShareFind, type Access } from "./share-access";
import "./share-sheet.css";

/*
 * 共 Sharing something, the one sheet every app opens (Drive, Notes, Kimono AI):
 * an ink-and-wash sheet in the app's own colour. At the top, finding someone
 * and what they'll be able to do; then who has it, each able to view or edit;
 * and at the foot, general access: only you, some people, or anyone with the
 * link (to view or to edit), the link itself beside it. It follows what's so:
 * adding someone makes it Some people, turning the link on Anyone. Changes apply as they're made, so its only seal is Done.
 */

export type LinkAccess = "off" | Access;
/** Who it's open to: just its owner, the people added, or anyone with its link. */
type Stage = "only" | "some" | "link";

export type SharedWith = { username: string; access: Access; /** Shown under their name instead of @username ("through Trips"). */ note?: string };

export type ShareLinkSetting = {
  access: LinkAccess;
  /** The address to copy: the link once it's on, else where it opens for the people it's shared with. */
  url: string | null;
  onChange: (next: LinkAccess) => void | Promise<unknown>;
  /** Which it may be: editing by link isn't offered everywhere. */
  offers?: LinkAccess[];
  /** The app's own words where its link works differently (only for people signed in). */
  words?: Partial<Record<LinkAccess, { label: string; detail: string }>>;
  busy?: boolean;
};

const linkWords: Record<LinkAccess, { label: string; detail: string }> = {
  off: { label: "Only people added", detail: "No one else can open it" },
  view: { label: "Anyone with the link can view", detail: "No sign-in needed" },
  edit: { label: "Anyone with the link can edit", detail: "Once they sign in to Kimono" },
};

export function ShareSheet({ name, me, owner, people, through = [], lead, canChange, start, words, onAdd, onAccess, onRemove, busy, fixedAccess, link, problem, loading, onClose }: {
  /** What's shared, for the title. */
  name: string;
  me: string;
  /** Whose it is, first on the list. */
  owner?: string;
  people: SharedWith[];
  /** People who have it some other way (through a folder above), not changed here. */
  through?: SharedWith[];
  /** A line above the list ("Everyone in Trips can see this."). */
  lead?: ReactNode;
  canChange: boolean;
  /** What someone added can do, until another is picked. */
  start?: Access;
  /** The app's own words for view and edit ("Can write" in a chat). */
  words?: Partial<Record<Access, string>>;
  onAdd: (person: Person, access: Access) => void | Promise<unknown>;
  onAccess: (username: string, access: Access) => void | Promise<unknown>;
  onRemove: (username: string) => void | Promise<unknown>;
  /** Usernames whose change is saving. */
  busy?: ReadonlySet<string>;
  /** Where everyone it's shared with can do the same one thing (an artifact: view). */
  fixedAccess?: Access;
  link?: ShareLinkSetting | null;
  problem?: string | null;
  loading?: boolean;
  onClose: () => void;
}) {
  const tint = useAppTint();
  const book = usePeopleBook();
  const [copied, setCopied] = useState(false);
  const isMe = (u: string) => u.toLowerCase() === me.toLowerCase();
  const nameOf = (u: string) => book[u.toLowerCase()]?.name || u;
  const said = (access: Access) => words?.[access] ?? (access === "edit" ? "Can edit" : "Can view");
  const skip = [me, ...(owner ? [owner] : []), ...people.map((p) => p.username), ...through.map((p) => p.username)];
  /* Where the clipboard is refused, the link is there in its field to copy by hand. */
  const copy = (url: string) => navigator.clipboard.writeText(url).then(() => { setCopied(true); setTimeout(() => setCopied(false), 1600); }, () => {});
  const row = (username: string, small: ReactNode, end?: ReactNode, key = username) => {
    const person = book[username.toLowerCase()];
    return <li key={key} className="share-person">
      <Portrait name={person?.name ?? username} username={username} picture={person?.picture ?? null} size={40} />
      <span className="share-who"><b>{nameOf(username)}{isMe(username) ? " (you)" : ""}</b><small>{small}</small></span>
      {end}
    </li>;
  };
  const offers = link?.offers ?? ["off", "view", "edit"];
  /* Where it stands, read from what's so rather than set: its link on, else whether anyone's been added. */
  const others = people.length + through.length;
  const stage: Stage = link && link.access !== "off" ? "link" : others ? "some" : "only";
  const stages: Stage[] = offers.some((v) => v !== "off") || stage === "link" ? ["only", "some", "link"] : ["only", "some"];
  const stageWords: Record<Stage, string> = { only: owner && !isMe(owner) ? `Only ${nameOf(owner).split(/\s+/)[0]}` : "Only you", some: "Some people", link: "Anyone with the link" };
  const pickStage = (next: Stage) => {
    if (!link || next === stage) return;
    if (next === "link") { void link.onChange(offers.includes("view") ? "view" : "edit"); return; }
    if (stage === "link") void link.onChange("off");
    /* Only you: everyone added comes off too. Some people, with no one yet: find them. */
    if (next === "only") for (const p of people) void onRemove(p.username);
    if (next === "some" && !people.length) document.querySelector<HTMLInputElement>(".share-sheet-find input")?.focus();
  };
  return <InkSheet title={`Share “${name}”`} icon="people" tint={tint} onClose={onClose} className="share-sheet" actions={<>
    {problem ? <span className="share-problem" role="alert">{problem}</span> : null}
    <span className="share-grow" />
    <Seal type="button" compact onClick={onClose}>Done</Seal>
  </>}>
    {loading ? <div className="share-loading" aria-label="Loading"><span /><span /></div> : <div className="share-body">
      {canChange ? <ShareFind autoFocus skip={skip} start={fixedAccess ?? start} label={words} onAdd={onAdd} className={cx("share-sheet-find", fixedAccess && "share-find-fixed")} /> : null}
      {lead ? <p className="share-lead">{lead}</p> : null}
      <ul className="share-people">
        {owner ? row(owner, "Owner") : null}
        {people.map((p) => row(p.username, canChange && !fixedAccess ? (p.note ?? `@${p.username}`) : (p.note ?? said(fixedAccess ?? p.access)), canChange ? <>
          {fixedAccess ? null : <AccessChoice who={nameOf(p.username)} value={p.access} label={words} disabled={busy?.has(p.username)} onChange={(next) => void onAccess(p.username, next)} />}
          <button type="button" className="share-x" aria-label={`Remove ${nameOf(p.username)}`} title="Remove" disabled={busy?.has(p.username)} onClick={() => void onRemove(p.username)}><LineIcon name="close" /></button>
        </> : null))}
        {through.map((p) => row(p.username, `${said(p.access)}${p.note ? ` · ${p.note}` : ""}`, undefined, `through:${p.username}:${p.note ?? ""}`))}
      </ul>
      {link && canChange ? <section className={cx("share-general", `is-${stage}`)} aria-label="General access">
        <h4>General access</h4>
        <div className="share-general-row">
          <InkBlot tint={stage === "only" ? "#8a8079" : tint} seed={`link:${stage}`} className="share-general-mark">
            <LineIcon name={stage === "only" ? "lock" : stage === "some" ? "people" : "link"} />
          </InkBlot>
          <div className="share-general-say">
            <Choice aria-label="General access" className="share-general-choice" value={stage} disabled={link.busy}
              options={stages.map((v) => ({ value: v, label: stageWords[v] }))}
              onChange={(next) => pickStage(next as Stage)} />
            <small>{stage === "link" ? (link.words?.[link.access] ?? linkWords[link.access]).detail : stage === "some" ? `${others} ${others === 1 ? "person" : "people"} added can open it` : "No one else can open it"}</small>
          </div>
          {stage === "link" && offers.includes("edit") ? <AccessChoice value={link.access === "edit" ? "edit" : "view"} label={words} disabled={link.busy} className="share-general-can"
            onChange={(next) => void link.onChange(next)} /> : null}
        </div>
        {stage === "link" && link.url ? <div className="share-general-link">
          <input className="share-url" readOnly value={link.url} aria-label="Link" onFocus={(event) => event.target.select()} />
          <Seal type="button" compact tone="quiet" onClick={() => void copy(link.url!)}><LineIcon name={copied ? "check" : "link"} />{copied ? "Copied" : "Copy"}</Seal>
        </div> : null}
      </section> : null}
    </div>}
  </InkSheet>;
}
