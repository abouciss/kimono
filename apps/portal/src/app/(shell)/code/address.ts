/*
 * Where each of Kimono AI's screens lives, as a path under /code:
 *
 *   /code                              the list, and a new chat beside it on a wide screen
 *   /code/new                          a new chat (?in=<project> or ?repo=<owner/name> to start it there)
 *   /code/<chat>                       a chat
 *   /code/<chat>/<files|changes|app>   one of its tabs; /code/<chat>/files/<path…> opens a file
 *   /code/connections[/<app>]          Connections, or one app
 *   /code/memory[/<page>]              For you, or a page of it (instructions, new, a memory's id)
 *   /code/memory/skills/<id|new>       a skill
 *   /code/archived                     Archived chats
 *
 * The page reads a screen as the same keys it always has (w, tab, path,
 * connections, app, memory, page, archived, new, in, repo); these two turn
 * them into a path and back. No directive: the home page (a server
 * component) builds links with it too.
 */
export const codeHome = "/code";
const tabs = new Set(["files", "changes", "app"]);
const named = new Set(["new", "connections", "memory", "archived"]);

/** The address of a screen, from its keys. */
export function codeHref(to: Record<string, string | null | undefined>): string {
  const get = (key: string) => to[key] || null;
  const parts: string[] = [];
  const query = new URLSearchParams();
  const w = get("w");
  if (w) {
    parts.push(w);
    const tab = get("tab");
    if (tab && tabs.has(tab)) {
      parts.push(tab);
      const path = get("path");
      if (path) parts.push(...path.split("/").filter(Boolean));
    }
  } else if (get("connections")) {
    parts.push("connections");
    const app = get("app");
    if (app) parts.push(app);
  } else if (get("memory")) {
    parts.push("memory");
    const page = get("page");
    if (page?.startsWith("skill:")) parts.push("skills", page.slice(6));
    else if (page) parts.push(page);
  } else if (get("archived")) {
    parts.push("archived");
  } else if (get("new") || get("in") || get("repo")) {
    parts.push("new");
    const folder = get("in"), repo = get("repo");
    if (folder) query.set("in", folder);
    if (repo) query.set("repo", repo);
  }
  const path = parts.length ? `${codeHome}/${parts.map(encodeURIComponent).join("/")}` : codeHome;
  return query.size ? `${path}?${query}` : path;
}

const decode = (part: string) => { try { return decodeURIComponent(part); } catch { return part; } };

/** A screen's keys, from its path and query. */
export function codePlace(pathname: string, search = ""): URLSearchParams {
  const out = new URLSearchParams();
  const query = new URLSearchParams(search);
  const rest = pathname.startsWith(codeHome) ? pathname.slice(codeHome.length) : "";
  const [first, ...more] = rest.split("/").filter(Boolean).map(decode);
  if (!first) return out;
  if (first === "new") {
    out.set("new", "1");
    for (const key of ["in", "repo"]) { const value = query.get(key); if (value) out.set(key, value); }
  } else if (first === "connections") {
    out.set("connections", "1");
    if (more[0]) out.set("app", more[0]);
  } else if (first === "memory") {
    out.set("memory", "1");
    if (more[0] === "skills" && more[1]) out.set("page", `skill:${more[1]}`);
    else if (more[0] && more[0] !== "skills") out.set("page", more[0]);
  } else if (first === "archived") {
    out.set("archived", "1");
  } else if (!named.has(first)) {
    out.set("w", first);
    if (more[0] && tabs.has(more[0])) {
      out.set("tab", more[0]);
      if (more.length > 1) out.set("path", more.slice(1).join("/"));
    }
  }
  return out;
}

/* Keys an old address carried after the # or in the query (/code#w=<chat>, /code?connections=1). */
const legacyKeys = new Set(["w", "tab", "path", "connections", "app", "memory", "page", "archived", "new", "in", "repo"]);

/** A screen's keys from a whole address, an old one's # or query included; [old] says whether it should be replaced with its path. */
export function codePlaceOf(pathname: string, search: string, hash: string): { place: Record<string, string>; old: boolean } {
  const carried = [...new URLSearchParams(search), ...new URLSearchParams(hash.replace(/^#/, ""))].filter(([key]) => legacyKeys.has(key));
  const place = { ...Object.fromEntries(codePlace(pathname, search)), ...Object.fromEntries(carried) };
  return { place, old: Boolean(hash.replace(/^#/, "")) || codeHref(place) !== pathname + search };
}
