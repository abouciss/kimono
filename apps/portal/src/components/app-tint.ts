"use client";

import { useEffect, useState } from "react";

/*
 * 色 The colour of the app you're in, as a hex for the ink marks that mix their
 * own washes from one (InkBlot, InkSheet's bleed). It's read from the app's
 * frame, where the shell sets it, and read again when the app or the
 * theme changes, so a sheet opened in Drive is Drive's by day and by night.
 */

const FALLBACK = "#a84d63";

/** Any colour the browser can paint (oklch, color-mix…) as #rrggbb: painted on one pixel and read back. */
let pixel: CanvasRenderingContext2D | null = null;
function hexOf(color: string): string | null {
  pixel ??= document.createElement("canvas").getContext("2d", { willReadFrequently: true });
  if (!pixel || !color) return null;
  pixel.clearRect(0, 0, 1, 1);
  pixel.fillStyle = "#000";
  pixel.fillStyle = color;
  pixel.fillRect(0, 0, 1, 1);
  const [r, g, b, a] = pixel.getImageData(0, 0, 1, 1).data;
  if (!a) return null;
  return `#${[r, g, b].map((n) => n.toString(16).padStart(2, "0")).join("")}`;
}

function readTint(): string {
  const frame = document.querySelector(".app-frame") ?? document.body;
  const probe = document.createElement("span");
  probe.style.cssText = "position:absolute;display:none;color:var(--k-app-accent, var(--k-accent))";
  frame.appendChild(probe);
  const color = getComputedStyle(probe).color;
  probe.remove();
  return hexOf(color) ?? FALLBACK;
}

export function useAppTint(): string {
  const [tint, setTint] = useState(FALLBACK);
  useEffect(() => {
    const read = () => setTint(readTint());
    read();
    const watch = new MutationObserver(read);
    watch.observe(document.documentElement, { attributes: true, attributeFilter: ["data-theme", "class", "style"] });
    const frame = document.querySelector(".app-frame");
    if (frame) watch.observe(frame, { attributes: true, attributeFilter: ["style", "data-app"] });
    const dark = matchMedia("(prefers-color-scheme: dark)");
    dark.addEventListener("change", read);
    return () => { watch.disconnect(); dark.removeEventListener("change", read); };
  }, []);
  return tint;
}
