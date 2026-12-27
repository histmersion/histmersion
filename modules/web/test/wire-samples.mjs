import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const directory = fileURLToPath(new URL("./fixtures/wire/", import.meta.url));

export const sample = (name) => JSON.parse(readFileSync(`${directory}${name}.json`, "utf8"));
