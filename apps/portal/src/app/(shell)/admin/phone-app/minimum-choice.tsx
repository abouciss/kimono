"use client";

import { Choice, type ChoiceOption } from "@kimono/ui";
import { useRef } from "react";

/** The minimum-version dropdown: saves the moment a version is picked. */
export function MinimumChoice({ options, defaultValue, label }: { options: ChoiceOption[]; defaultValue: string; label: string }) {
  const here = useRef<HTMLSpanElement>(null);
  return <span ref={here} className="release-minimum-choice">
    <Choice compact name="minimum" aria-label={label} defaultValue={defaultValue} options={options}
      onChange={() => setTimeout(() => here.current?.closest("form")?.requestSubmit())} />
  </span>;
}
