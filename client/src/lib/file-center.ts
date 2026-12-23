// A view of a single clipboard offer. Paths are only admitted through the
// advertised root manifest or a successful listing of a known directory.
import type { FileEntry } from "./api";

export interface RemoteFileOffer { clip: number; items: FileEntry[] }
export const filePathKey = (path: readonly string[]) => JSON.stringify(path);

// Portable path segments prevent traversal, Windows alternate data streams,
// reserved device names and ambiguous trailing space/dot names on receivers.
export function safeFileSegment(name: string): boolean {
  return typeof name === "string" && name.length > 0 && name.length <= 255
    && name !== "." && name !== ".." && !/[<>:"/\\|?*\x00-\x1f\x7f]/.test(name)
    && !/[ .]$/.test(name) && !/^(con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\.|$)/i.test(name);
}
const safeEntry = (entry: FileEntry, depth: number) =>
  Array.isArray(entry.path) && entry.path.length === depth && entry.path.every(safeFileSegment)
  && (entry.kind === "file" || entry.kind === "dir")
  && Number.isSafeInteger(entry.size) && entry.size >= 0
  && (entry.mtime === null || Number.isFinite(entry.mtime));
const copy = (entry: FileEntry): FileEntry => ({ ...entry, path: [...entry.path] });
const isUnder = (path: string[], parent: string[]) =>
  path.length > parent.length && parent.every((part, i) => path[i] === part);

export class FileOfferScope {
  private entries = new Map<string, FileEntry>();
  readonly offer: RemoteFileOffer;
  constructor(offer: RemoteFileOffer) {
    this.offer = offer;
    this.admit([], offer.items);
  }

  private admit(folder: string[], relative: FileEntry[]): FileEntry[] {
    if (relative.length > 100_000) throw "tooMany";
    const added: FileEntry[] = [];
    const keys = new Set<string>();
    // Invalid/ambiguous rows fail the entire listing; symlinks are never offered as downloads.
    for (const item of relative) {
      if (item.kind === "link") continue;
      if (!safeEntry(item, 1)) throw "invalid";
      const entry = { ...item, path: [...folder, ...item.path] };
      const portable = item.path[0].normalize("NFC").toUpperCase();
      if (keys.has(portable)) throw "invalid";
      keys.add(portable);
      added.push(entry);
    }
    // A changed listing revokes all cached descendants of that folder.
    for (const [key, item] of this.entries) if (isUnder(item.path, folder)) this.entries.delete(key);
    for (const entry of added) this.entries.set(filePathKey(entry.path), entry);
    return added.map(copy);
  }

  roots(): FileEntry[] {
    return [...this.entries.values()].filter((item) => item.path.length === 1).map(copy);
  }

  directory(path: string[]): FileEntry {
    const entry = this.entries.get(filePathKey(path));
    if (!entry || entry.kind !== "dir") throw "denied";
    return copy(entry);
  }

  children(path: string[], relative: FileEntry[]): FileEntry[] {
    this.directory(path);
    return this.admit(path, relative);
  }

  select(paths: string[][]): FileEntry[] {
    const unique = new Map<string, FileEntry>();
    for (const path of paths) {
      const key = filePathKey(path);
      const entry = this.entries.get(key);
      if (!entry) throw "denied";
      unique.set(key, entry);
    }
    const items = [...unique.values()];
    // A folder already includes all descendants; avoid duplicate writes.
    return items.filter((item) => {
      for (let depth = 1; depth < item.path.length; depth++) {
        if (unique.get(filePathKey(item.path.slice(0, depth)))?.kind === "dir") return false;
      }
      return true;
    }).map(copy);
  }
}
