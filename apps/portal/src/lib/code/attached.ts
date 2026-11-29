import type { Attachment } from "./events";

/* What a file is, in the words a person would use; null for a picture, video or anything that isn't a document. */
const documentKinds: [RegExp, string][] = [
  [/\.pdf$/i, "PDF"],
  [/\.(docx?|odt|rtf|pages)$/i, "Word document"],
  [/\.(pptx?|odp|key)$/i, "slides"],
  [/\.(xlsx?|ods|numbers)$/i, "spreadsheet"],
  [/\.(csv|tsv)$/i, "table"],
  [/\.(txt|md|markdown|html?|epub|tex|json|xml|ya?ml)$/i, "text"],
];
const kindOf = (a: Attachment) => documentKinds.find(([ending]) => ending.test(a.name))?.[1] ?? null;

const sized = (bytes: number) =>
  bytes >= 1024 * 1024 ? `${(bytes / 1024 / 1024).toFixed(1)} MB` : bytes >= 1024 ? `${Math.round(bytes / 1024)} KB` : `${bytes} bytes`;

/**
 * The files that came with a message, one a line under the names the person gave them, and with two
 * documents or more, how to take them all in rather than answering from the first one read.
 */
export function attachedNote(attachments: Attachment[]) {
  if (!attachments.length) return "";
  const lines = attachments.map((a, i) => {
    const kind = kindOf(a);
    return `${i + 1}. “${a.name}”${kind ? ` (${kind}, ${sized(a.size)})` : a.size ? ` (${sized(a.size)})` : ""}: ${a.path}`;
  });
  const documents = attachments.filter((a) => kindOf(a) !== null).length;
  const several = documents < 2 ? "" : `\n\nThat's ${documents} documents. Read every one before you answer, never only the first few: size each up first (pdfinfo for a PDF's pages, wc for text), read short ones whole, long ones with pdftotext and rg, and Word, slides and spreadsheets with markitdown. Keep them apart: call each by the name above when you say what it says, and when they disagree, say which says what. If one won't open or is mostly empty, say which instead of leaving it out quietly.`;
  return `Attached to this message (${attachments.length === 1 ? "one file" : `${attachments.length} files`}):\n${lines.join("\n")}${several}`;
}
