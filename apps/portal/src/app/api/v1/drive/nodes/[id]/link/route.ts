import { apiJson, apiUser, crossSite, readJson, unauthorized } from "@/lib/api-v1";
import { portalOrigin } from "@/lib/account";
import { db, drive, linkAccessOf, linkFile, publicLinksAllowed, nodeFor, unlinkFile, type NodeLinkAccess } from "@/lib/drive";

type Context = { params: Promise<{ id: string }> };

/**
 * Turns on the file's public link and returns it. Anyone with it can open the file;
 * `{ access: "edit" }` also lets anyone signed in who opens it edit it (it's shared with them).
 */
export async function POST(request: Request, { params }: Context) {
  const refused = crossSite(request);
  if (refused) return refused;
  const user = await apiUser();
  if (!user) return unauthorized();
  const { id } = await params;
  /* An empty body is the old call: a view link. */
  const read = request.headers.get("content-length") === "0" || !request.headers.get("content-type") ? null : await readJson(request);
  if (read && "response" in read) return read.response;
  const access = (read?.body as { access?: unknown } | undefined)?.access as NodeLinkAccess | undefined;
  return drive(async () => {
    await publicLinksAllowed();
    const token = linkFile(db(), id, user.username, access);
    const node = nodeFor(db(), id, user.username);
    return apiJson({ token, url: `${portalOrigin()}/d/${token}/${encodeURIComponent(node.name)}`, access: linkAccessOf(db(), id) });
  });
}

/** Turns the public link off. The address stops working at once. */
export async function DELETE(request: Request, { params }: Context) {
  const refused = crossSite(request);
  if (refused) return refused;
  const user = await apiUser();
  if (!user) return unauthorized();
  const { id } = await params;
  return drive(() => { unlinkFile(db(), id, user.username); return apiJson({ link: null }); });
}
