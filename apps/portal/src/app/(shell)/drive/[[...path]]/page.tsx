import { Suspense } from "react";
import { redirect } from "next/navigation";
import { auth } from "@/auth";
import { AppShell } from "@/components/app-shell";
import { driveConfig, driveIdentity } from "@/lib/drive/config";
import { getPlatformSettings } from "@/lib/settings";
import { DriveApp } from "../drive-app";
import { driveHref, legacyPlace, placeOfSegments } from "../place";
import "../drive.css";

export const metadata = { title: { absolute: "Kimono Drive" } };

type Props = {
  params: Promise<{ path?: string[] }>;
  searchParams: Promise<Record<string, string | string[] | undefined>>;
};

/** Kimono Drive on the web: the spaces you share files in. Where you are is the path (../place.ts). */
export default async function DrivePage({ params, searchParams }: Props) {
  const session = await auth();
  if (!session?.user) redirect("/login");
  const settings = await getPlatformSettings();
  if (!driveConfig(settings).enabled) redirect(session.user.role === "owner" || session.user.role === "admin" ? "/admin/apps/kimono-drive" : "/");
  const query = await searchParams;
  const one = (key: string) => { const value = query[key]; return Array.isArray(value) ? value[0] : value; };
  /* An older address (/drive?view=…&space=…&folder=…) moves to its path. */
  const legacy = legacyPlace(one);
  if (legacy) redirect(driveHref(legacy, one("file")));
  const { view } = placeOfSegments((await params).path ?? []);
  /* Drive's rooms sit under its pin in the rail, as in the mockup. */
  const rooms = [
    { href: "/drive", label: "Spaces", here: !view },
    { href: "/drive/shared", label: "Shared with you", here: view === "shared" },
    { href: "/drive/recent", label: "Recent", here: view === "recent" },
    { href: "/drive/trash", label: "Trash", here: view === "trash" },
  ];
  return <AppShell user={session.user} brandColors={settings.brand.colors} app={await driveIdentity(settings)} rooms={rooms}>
    <Suspense>
      <DriveApp me={{ username: session.user.username, name: session.user.name || session.user.username }} />
    </Suspense>
  </AppShell>;
}
