import { createServer } from "node:http";
import { readFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import { join, resolve, sep } from "node:path";
import { sample } from "./wire-samples.mjs";

const repository = fileURLToPath(new URL("../../..", import.meta.url));
const resources = join(repository, "modules/server/src/main/resources/web");

export const config = sample("settings/config");
const basemap = sample("basemap/status");
const session = sample("settings/session");

const varint = (value) => {
  const bytes = [];
  do {
    const byte = value % 128;
    value = Math.floor(value / 128);
    bytes.push(byte | (value > 0 ? 128 : 0));
  } while (value > 0);
  return Buffer.from(bytes);
};
const whole = (field, value) => Buffer.concat([varint(field * 8), varint(value)]);
const block = (field, bytes) => Buffer.concat([varint(field * 8 + 2), varint(bytes.length), bytes]);
const text = (field, value) => block(field, Buffer.from(value));
const number = (value) => {
  const bytes = Buffer.alloc(8);
  bytes.writeDoubleLE(value);
  return Buffer.concat([varint(3 * 8 + 1), bytes]);
};
const zigzag = (value) => value < 0 ? -value * 2 - 1 : value * 2;

const tile = (kind, z, column, row) => {
  const x = Math.round(((20 / 360 + 0.5) * 2 ** z - column) * 4096);
  const latitude = 40 * Math.PI / 180;
  const y = Math.round(((1 - Math.log(Math.tan(latitude) + 1 / Math.cos(latitude)) / Math.PI) / 2 * 2 ** z - row) * 4096);
  const rows = kind === "sites" ? [
    { id: "dated-site", label: "A dated site", kind: "site", siteType: "settlement", periodStart: -20, periodEnd: 20 },
    { id: "undated-site", label: "An undated site", kind: "site", siteType: "settlement" },
  ] : kind === "events" ? [
    { id: "dated-event", label: "A dated event", kind: "battle", tier: "attested", notBefore: -10, notAfter: 10, precision: "precise" },
  ] : [
    { uid: "00000000-0000-0000-0000-000000000001", assetName: "A picture", kind: "photo", periodStart: -5, periodEnd: 5, license: "CC BY", credit: "Museum", provider: "fixture" },
  ];
  const keys = [...new Set(rows.flatMap((row) => Object.keys(row)))];
  const values = rows.flatMap((row) => Object.values(row));
  let offset = 0;
  const features = rows.map((properties, index) => {
    const tags = Object.keys(properties).flatMap((key) => [keys.indexOf(key), offset++]);
    const geometry = [9, zigzag(x + index * 6), zigzag(y + index * 6)];
    return block(2, Buffer.concat([whole(1, index + 1), block(2, Buffer.concat(tags.map(varint))), whole(3, 1), block(4, Buffer.concat(geometry.map(varint)))]));
  });
  return block(3, Buffer.concat([text(1, kind), ...features, ...keys.map((key) => text(3, key)),
    ...values.map((value) => block(4, typeof value === "number" ? number(value) : text(1, value))), whole(5, 4096), whole(15, 2)]));
};

export const settingsPage = (stored, page = sample("settings/page")) => ({
  ...page,
  sections: page.sections.map((section) => ({
    ...section,
    fields: section.fields.map((field) => field.key in stored
      ? { ...field, effective: `"${stored[field.key]}"`, source: "file", value: `"${stored[field.key]}"` }
      : field),
  })),
});

const body = (request) => new Promise((resolve) => {
  let text = "";
  request.on("data", (chunk) => { text += chunk; });
  request.on("end", () => resolve(text));
});

export const servePoints = async (linked, { permissions = [], answers: extra = {} } = {}) => {
  const requests = [];
  const stored = {};
  const writes = [];
  const posts = [];
  const notes = [];
  const bookmarks = [];
  let answering = true;
  const server = createServer(async (request, response) => {
    try {
      const url = new URL(request.url, "http://localhost");
      if (!answering && url.pathname.startsWith("/api/")) {
        request.socket.destroy();
        return;
      }
      requests.push(url.pathname + url.search);
      const json = (value) => {
        response.writeHead(200, { "content-type": "application/json" });
        response.end(JSON.stringify(value));
      };
      const answers = {
        "/api/session": { ...session, permissions: [...session.permissions, ...permissions] },
        "/api/version": sample("settings/version"),
        "/api/config": config, "/api/basemap": basemap,
        "/api/findings/page": sample("library/findings-page"),
        "/api/places/geo": { type: "FeatureCollection", features: [] },
        "/api/events/geo": sample("catalogue/events-geo"),
        "/api/media/facets": sample("media/facets"),
        "/api/media-geo": [], "/api/graph/fixture-source": sample("library/graph"),
        ...extra,
      };
      if (url.pathname === "/api/settings" && request.method === "POST") {
        const write = JSON.parse(await body(request));
        writes.push(write);
        for (const change of write.changes) {
          if (change.value === undefined || change.value === null) delete stored[change.key];
          else stored[change.key] = change.value;
        }
        return json({ ...sample("settings/written"), changed: write.changes.map((change) => change.key) });
      }
      if (url.pathname === "/api/settings") return json(settingsPage(stored));
      if ((url.pathname === "/api/notes" || url.pathname === "/api/bookmarks") && request.method === "POST") {
        const sent = JSON.parse(await body(request));
        posts.push({ path: url.pathname, body: sent });
        const at = "2026-12-24T12:00:00Z";
        const saved = { id: `00000000-0000-0000-0000-${String(posts.length).padStart(12, "0")}`, target: sent.target,
          title: sent.title ?? "Untitled", createdAt: at, updatedAt: at, ...(sent.text ? { text: sent.text } : {}) };
        if (url.pathname === "/api/notes") notes.push(saved);
        else bookmarks.push({ ...saved, ...(sent.label ? { label: sent.label } : {}) });
        return json(saved);
      }
      if (url.pathname === "/api/notes") return json(notes);
      if (url.pathname === "/api/bookmarks") {
        const kind = url.searchParams.get("kind");
        return json(bookmarks.filter((mark) => !kind || mark.target.kind === kind));
      }
      const gone = url.pathname.match(/^\/api\/bookmarks\/([^/]+)$/);
      if (gone && request.method === "DELETE") {
        const at = bookmarks.findIndex((mark) => mark.id === gone[1]);
        const [removed] = at >= 0 ? bookmarks.splice(at, 1) : [];
        posts.push({ path: url.pathname, method: "DELETE" });
        return json(removed ?? {});
      }
      if (url.pathname in answers) return json(typeof answers[url.pathname] === "function" ? answers[url.pathname](url) : answers[url.pathname]);
      const requestedTile = url.pathname.match(/^\/api\/tiles\/(sites|events|media)\/(\d+)\/(\d+)\/(\d+)$/);
      if (requestedTile) {
        response.writeHead(200, { "content-type": "application/vnd.mapbox-vector-tile" });
        response.end(tile(requestedTile[1], ...requestedTile.slice(2).map(Number)));
        return;
      }
      if (url.pathname === "/web/styles/readable.json") return json({ version: 8, sources: {}, layers: [],
        "font-faces": { "Noto Sans Regular": [{ url: "/web/vendor/noto-sans/noto-sans-latin-400-normal.woff2" }] } });
      if (url.pathname.startsWith("/media/")) {
        response.writeHead(200, { "content-type": "image/png" });
        response.end(Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVQIHWP4z8DwHwAFgAI/ScLbtAAAAABJRU5ErkJggg==", "base64"));
        return;
      }
      if (url.pathname === "/" || /^\/(explore|library|research|settings|place|event|run|manager)(\/|$)/.test(url.pathname)) {
        response.writeHead(200, { "content-type": "text/html" });
        response.end((await readFile(join(resources, "index.html"), "utf8")).replaceAll("{{session}}", "").replaceAll("{{build}}", "s4-fixture").replaceAll("{{theme}}", "system"));
        return;
      }
      const target = url.pathname === "/web/main.js" ? join(linked, "main.js") :
        url.pathname === "/web/style.css" ? join(repository, "modules/web-kernel/src/main/css/style.css") :
          url.pathname.startsWith("/web/") ? resolve(resources, url.pathname.slice(5)) : null;
      if (target && (target.startsWith(resources + sep) || target === join(linked, "main.js") || target.endsWith("/style.css"))) {
        const bytes = await readFile(target);
        response.writeHead(200, { "content-type": target.endsWith(".css") ? "text/css" : target.endsWith(".woff2") ? "font/woff2" : "text/javascript" });
        response.end(bytes);
      } else {
        response.writeHead(404);
        response.end();
      }
    } catch (error) {
      response.writeHead(500);
      response.end(error.message);
    }
  });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  return {
    origin: `http://127.0.0.1:${server.address().port}`, requests, writes, stored, posts, notes,
    answering: (now) => { answering = now; },
    close: () => new Promise((resolve) => { server.closeAllConnections(); server.close(resolve); }),
  };
};
