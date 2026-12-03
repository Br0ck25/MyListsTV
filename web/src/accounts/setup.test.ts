import { beforeEach, expect, it, vi } from "vitest";
import { installedUrls } from "../addons/client";
import { put } from "./state";
import { pullSetup, pushSetup } from "./mylists";

beforeEach(() => { localStorage.clear(); vi.restoreAllMocks(); put("mylistsLink", "https://mylistsaddon.com/james/tv/manifest.json"); });

it("brings the account's addons in, and sends the joined list the first time", async () => {
  const sent: any[] = [];
  vi.stubGlobal("fetch", vi.fn(async (_u: string, init: RequestInit) => {
    const b = JSON.parse(String(init.body));
    if (b.action === "set") { sent.push(b); return new Response(JSON.stringify({ updatedAt: 5 })); }
    return new Response(JSON.stringify({ updatedAt: 3, addons: [{ url: "https://a.example/manifest.json", on: true }, { url: "https://b.example/manifest.json", on: false }] }));
  }));
  expect(await pullSetup()).toBe("2 addons");
  const have = installedUrls();
  expect(have.find((s) => s.url === "https://a.example/manifest.json")?.enabled).toBe(true);
  expect(have.find((s) => s.url === "https://b.example/manifest.json")?.enabled).toBe(false);
  await pushSetup();
  expect(sent.at(-1).addons.map((a: any) => a.url)).toEqual(["https://a.example/manifest.json", "https://b.example/manifest.json"]);   // not the account's own link
});
