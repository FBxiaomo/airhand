import assert from "node:assert/strict";
import { test } from "node:test";
import { FileOfferScope, safeFileSegment } from "../src/lib/file-center.ts";
import type { FileEntry } from "../src/lib/api.ts";
const file = (name: string, kind: FileEntry["kind"] = "file"): FileEntry => ({path:[name],kind,size:kind==="file"?3:0,mtime:null});

test("directory navigation is scoped to the actual current manifest, not arbitrary paths", () => {
  const scope = new FileOfferScope({clip:7,items:[file("team","dir"),file("logo.png"),file("symlink","link")]});
  assert.deepEqual(scope.roots().map(e=>e.path), [["team"],["logo.png"]]);
  assert.throws(()=>scope.directory(["C:"]),e=>e==="denied");
  assert.throws(()=>scope.directory(["team","not-listed"]),e=>e==="denied");
  assert.throws(()=>scope.select([["logo.png","fake"]]),e=>e==="denied");
  assert.deepEqual(scope.children(["team"],[file("notes.txt"),file("images","dir")]).map(e=>e.path), [["team","notes.txt"],["team","images"]]);
  scope.children(["team","images"],[file("cat.png")]);
  assert.deepEqual(scope.select([["team","images","cat.png"],["team","notes.txt"]]).map(e=>e.path), [["team","images","cat.png"],["team","notes.txt"]]);
  assert.deepEqual(scope.select([["team"],["team","images","cat.png"]]).map(e=>e.path), [["team"]]);
  scope.children(["team"],[file("new.txt")]);
  assert.throws(()=>scope.select([["team","images","cat.png"]]),e=>e==="denied");
});
test("traversal, ADS, portable aliases and non-direct child lists fail closed", () => {
  for (const bad of ["..","a/b","a\\b","C:","file:ads","NUL","com1.dat","ending.","ending ","a\u0000"]) assert.equal(safeFileSegment(bad),false,bad);
  const scope = new FileOfferScope({clip:7,items:[file("team","dir")]});
  assert.throws(()=>scope.children(["team"],[file("old"),file("OLD")]),e=>e==="invalid");
  assert.throws(()=>scope.select([["team","old"]]),e=>e==="denied");
  assert.throws(()=>scope.children(["team"],[{...file("x"),path:["nested","x"]}]),e=>e==="invalid");
  assert.throws(()=>scope.children(["team"],[{...file("x"),size:Number.MAX_SAFE_INTEGER+1}]),e=>e==="invalid");
  const rows=scope.children(["team"],[file("安全.txt")]); rows[0].path[1]="spoof";
  assert.throws(()=>scope.select([["team","spoof"]]),e=>e==="denied");
  assert.deepEqual(scope.select([["team","安全.txt"]])[0].path,["team","安全.txt"]);
});
