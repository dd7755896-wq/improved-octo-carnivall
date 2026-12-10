import { checkDevice, json } from "../../lib/auth.js";

export async function onRequestPost({ request, env }) {
  let b;
  try { b = await request.json(); } catch { return json({ error: "bad_json" }, 400); }
  const r = await checkDevice(env.DB, b.mac, b.key);
  if (r.error) return json({ error: r.error }, r.status);

  const name = String(b.name || "").trim().slice(0, 60) || "Playlist";
  const url = String(b.url || "").trim();
  if (!/^https?:\/\/\S{4,2000}$/i.test(url)) return json({ error: "bad_url" }, 400);

  const c = await env.DB.prepare("SELECT COUNT(*) AS n FROM playlists WHERE mac = ?").bind(r.mac).first();
  if (c.n >= 10) return json({ error: "limit_reached" }, 400);

  await env.DB.prepare("INSERT INTO playlists (mac, name, url) VALUES (?, ?, ?)")
    .bind(r.mac, name, url)
    .run();
  return json({ ok: true });
}
