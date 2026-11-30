import { Suspense } from "react";
import { notFound, redirect } from "next/navigation";
import { auth } from "@/auth";
import { AppShell } from "@/components/app-shell";
import { driveConfig } from "@/lib/drive/config";
import { notesConfig, notesIdentity } from "@/lib/notes/config";
import { getPlatformSettings } from "@/lib/settings";
import { NotesApp, NotesOff } from "../notes-app";
import "../notes.css";

export const metadata = { title: { absolute: "Kimono Notes" } };

/**
 * Kimono Notes on the web: notebooks of notes, kept in Drive. The path is
 * where you are (/notes/<notebook or section>/<note>); the page reads it on
 * the client and moves with history, so only an address with more than that is wrong.
 */
export default async function NotesPage({ params }: { params: Promise<{ path?: string[] }> }) {
  if (((await params).path?.length ?? 0) > 2) notFound();
  const session = await auth();
  if (!session?.user) redirect("/login");
  const settings = await getPlatformSettings();
  const admin = session.user.role === "owner" || session.user.role === "admin";
  if (!notesConfig(settings).enabled && admin) redirect("/admin/apps/kimono-notes");
  const app = await notesIdentity(settings);
  return <AppShell user={session.user} brandColors={settings.brand.colors} app={app}>
    {notesConfig(settings).enabled
      ? <Suspense><NotesApp me={session.user.username} publicLinks={driveConfig(settings).publicLinks} /></Suspense>
      : <NotesOff />}
  </AppShell>;
}
