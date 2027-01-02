import { apiJson, apiUser, unauthorized } from "@/lib/api-v1";
import { music, search } from "@/lib/music";

export const dynamic = "force-dynamic";

/**
 * `?q=` a song, an album, an artist or a genre. Answers `{ tracks, albums, artists, genre, complete }`
 * (`genre` null unless it names one). With `&quick=1` it answers as soon as Deezer does, leaving out
 * YouTube's songs and the genre unless they're already known; `complete` false says to ask again without it.
 */
export async function GET(request: Request) {
  if (!(await apiUser())) return unauthorized();
  const params = new URL(request.url).searchParams;
  const q = params.get("q") ?? "";
  return music(async (config) => apiJson(await search(q, config, params.get("quick") === "1")));
}
