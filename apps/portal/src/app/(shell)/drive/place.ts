/*
 * Where you are in Drive, as a path:
 *
 *   /drive                          your first space
 *   /drive/shared[/<folder>]        Shared with you
 *   /drive/recent, /drive/trash
 *   /drive/<space>[/<folder>]       a space, at its root or in a folder
 *   /drive/<space>/settings         a space's settings
 *
 * A file open over the sheet stays in the query (?file=<id>). Space and folder
 * ids are 22 base64url characters (lib/drive newId), so none can be one of the
 * words above. Older addresses kept all of it in the query
 * (?view=…&space=…&folder=…); legacyPlace reads those so they can be replaced.
 */

export type DriveView = "shared" | "recent" | "trash" | "settings";
export type DrivePlace = { view: DriveView | null; space: string | null; folder: string | null };

const rooms = new Set(["shared", "recent", "trash"]);
const views = new Set<string>([...rooms, "settings"]);
/** One path segment, decoded; left as it is when it isn't valid percent-encoding. */
export const segment = (value: string) => { try { return decodeURIComponent(value); } catch { return value; } };

/** The place a path names: the segments after /drive. */
export function placeOfSegments(parts: string[]): DrivePlace {
  const [first = null, second = null] = parts.filter(Boolean).map(segment);
  if (!first) return { view: null, space: null, folder: null };
  if (first === "shared") return { view: "shared", space: null, folder: second };
  if (rooms.has(first)) return { view: first as DriveView, space: null, folder: null };
  if (second === "settings") return { view: "settings", space: first, folder: null };
  return { view: null, space: first, folder: second };
}

/** The place an address's path names (/drive/…). */
export function placeOf(pathname: string): DrivePlace {
  return placeOfSegments(pathname.split("/").slice(2));
}

/** The place an old query-style address named, or null when it names none. */
export function legacyPlace(get: (key: string) => string | null | undefined): DrivePlace | null {
  const view = get("view") || null, space = get("space") || null, folder = get("folder") || null;
  if (!view && !space && !folder) return null;
  return { view: view && views.has(view) ? view as DriveView : null, space, folder };
}

/** The address of a place, with a file open over it if one is. */
export function driveHref(place: Partial<DrivePlace>, file?: string | null): string {
  const { view = null, space = null, folder = null } = place;
  const parts = view === "shared" ? ["shared", folder]
    : view === "recent" || view === "trash" ? [view]
    : view === "settings" && space ? [space, "settings"]
    : space ? [space, folder]
    : [];
  const path = ["/drive", ...parts.filter((part): part is string => Boolean(part)).map(encodeURIComponent)].join("/");
  return file ? `${path}?file=${encodeURIComponent(file)}` : path;
}
