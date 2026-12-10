export const json = (obj, status = 200) =>
  new Response(JSON.stringify(obj), {
    status,
    headers: { "content-type": "application/json", "cache-control": "no-store" },
  });

/**
 * يتحقق من الجهاز (MAC + المفتاح). مع create=true يسجّل الجهاز عند أول طلب من التطبيق.
 * يحمي من التخمين: بعد 10 محاولات خاطئة يُقفل الجهاز 15 دقيقة.
 */
export async function checkDevice(db, macIn, keyIn, { create = false } = {}) {
  const mac = String(macIn || "").toLowerCase();
  const key = String(keyIn || "").toUpperCase();
  if (!/^[0-9a-f]{2}(:[0-9a-f]{2}){5}$/.test(mac) || !/^[A-Z0-9]{6,12}$/.test(key)) {
    return { error: "bad_credentials", status: 400 };
  }
  const now = Math.floor(Date.now() / 1000);
  const row = await db
    .prepare("SELECT key, fails, last_fail FROM devices WHERE mac = ?")
    .bind(mac)
    .first();

  if (!row) {
    if (!create) return { error: "unknown_device", status: 404 };
    await db
      .prepare("INSERT INTO devices (mac, key, created) VALUES (?, ?, ?)")
      .bind(mac, key, now)
      .run();
    return { mac };
  }
  if (row.fails >= 10 && now - row.last_fail < 900) {
    return { error: "too_many_attempts", status: 429 };
  }
  if (row.key !== key) {
    await db
      .prepare("UPDATE devices SET fails = fails + 1, last_fail = ? WHERE mac = ?")
      .bind(now, mac)
      .run();
    return { error: "wrong_key", status: 403 };
  }
  if (row.fails) await db.prepare("UPDATE devices SET fails = 0 WHERE mac = ?").bind(mac).run();
  return { mac };
}
