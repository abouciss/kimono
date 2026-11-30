"use client";

import { Choice, cx } from "@kimono/ui";
import { useState } from "react";
import { knowPeople, PeopleSearch, type Person } from "./people-search";
import "./share-access.css";

/*
 * 共 What someone something is shared with may do, the one way every app asks
 * it (Drive, Notes, Kimono AI, Music): view it, or edit it. Adding someone
 * asks it first, beside the search, so they come in as you meant; each person
 * on the list changes it the same way after.
 */

export type Access = "view" | "edit";

const words: Record<Access, string> = { view: "Can view", edit: "Can edit" };

/** "Can view" or "Can edit", for one person (`who`), or for whoever is added next. */
export function AccessChoice({ value, onChange, who, disabled, label, className }: {
  value: Access;
  onChange: (next: Access) => void;
  who?: string;
  disabled?: boolean;
  /** The app's own words where "edit" means more ("Can write" in a chat, "Can add songs" on a playlist). */
  label?: Partial<Record<Access, string>>;
  className?: string;
}) {
  return <Choice compact aria-label={who ? `What ${who} can do` : "What they can do"} className={cx("share-access", className)} value={value} disabled={disabled}
    options={(["view", "edit"] as const).map((v) => ({ value: v, label: label?.[v] ?? words[v] }))}
    onChange={(next) => onChange(next === "edit" ? "edit" : "view")} />;
}

/** Finding someone to share with, and what they'll be able to do once added. */
export function ShareFind({ onAdd, skip, start = "edit", label, autoFocus, placeholder = "Add people", className }: {
  onAdd: (person: Person, access: Access) => void | Promise<unknown>;
  skip?: Iterable<string>;
  start?: Access;
  label?: Partial<Record<Access, string>>;
  autoFocus?: boolean;
  placeholder?: string;
  className?: string;
}) {
  const [access, setAccess] = useState<Access>(start);
  return <div className={cx("share-find", className)}>
    <PeopleSearch autoFocus={autoFocus} skip={skip} placeholder={placeholder} onPick={(p) => { knowPeople([p]); return onAdd(p, access); }} />
    <AccessChoice value={access} onChange={setAccess} label={label} className="share-find-can" />
  </div>;
}
