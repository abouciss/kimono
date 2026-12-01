import { KimonoMark } from "@kimono/ui";
import { CrossingSeal } from "@/components/crossing";

export const metadata = { title: "Not found" };

/** Any address Kimono has nothing at: the sign-in page's sheet and art, with the sun gone down behind the folds. */
export default function NotFound() {
  return (
    <main className="login-page">
      <section className="login-panel">
        <span className="kimono-brand login-brand"><KimonoMark /></span>
        <div className="login-copy">
          <p className="eyebrow">Not found</p>
          <h1>Nothing<br /><em>here.</em></h1>
          <p>This page moved, or was never here.</p>
        </div>
        <CrossingSeal className="login-button" href="/">Back home <span aria-hidden="true">→</span></CrossingSeal>
      </section>
      <aside className="login-art lost-art" aria-hidden="true">
        <span className="sun-disc" />
        <div className="color-folds"><i /><i /><i /><i /></div>
      </aside>
    </main>
  );
}
