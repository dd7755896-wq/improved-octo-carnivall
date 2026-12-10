import { checkDevice, json } from "../../lib/auth.js";

// GET /api/playlists?mac=..&key=..[&panel=1]
// التطبيق: يسجّل الجهاز تلقائيًا. الموقع (panel=1): لا يسجّل أجهزة جديدة.
export async function onRequestGet({ request, env }) {
  const u = new URL(request.url);
  const r = await checkDevice(env.DB, u.searchParams.get("mac"), u.searchParams.get("key"), {
    create: !u.searchParams.has("panel"),
  });
  if (r.error) return json({ error: r.error }, r.status);
  const { results } = await env.DB.prepare(
    "SELECT id, name, url FROM playlists WHERE mac = ? ORDER BY id"
  )
    .bind(r.mac)
    .all();
  return json({ playlists: results });
}
