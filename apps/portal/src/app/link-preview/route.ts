import { previewHtml, previewOf } from "@/lib/link-preview";

export const dynamic = "force-dynamic";

/** The card a link bot sees for a Kimono address (the proxy hands over which address, as a header): src/proxy.ts sends them here. */
export async function GET(request: Request) {
  const asked = new URL(request.url);
  const target = new URL(request.headers.get("x-kimono-preview-path") || asked.searchParams.get("path") || "/", asked.origin);
  const host = (request.headers.get("x-forwarded-host") || request.headers.get("host") || asked.host).split(",")[0].trim();
  const proto = (request.headers.get("x-forwarded-proto") || asked.protocol.replace(":", "")).split(",")[0].trim();
  const origin = `${proto}://${host}`;
  const preview = await previewOf(target.pathname, target.searchParams, origin);
  return new Response(previewHtml(preview, `${origin}${target.pathname}${target.search}`), {
    headers: { "content-type": "text/html; charset=utf-8", "cache-control": "public, max-age=600", "x-robots-tag": "noindex" },
  });
}
