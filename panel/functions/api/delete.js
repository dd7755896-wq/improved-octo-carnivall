import { checkDevice, json } from "../../lib/auth.js";

export async function onRequestPost({ request, env }) {
  let b;
  try { b = await request.json(); } catch { return json({ error: "bad_json" }, 400); }
  const r = await checkDevice(env.DB, b.mac, b.key);
  if (r.error) return json({ error: r.error }, r.status);
  await env.DB.prepare("DELETE FROM playlists WHERE id = ? AND mac = ?")
    .bind(Number(b.id) || 0, r.mac)
    .run();
  return json({ ok: true });
}
