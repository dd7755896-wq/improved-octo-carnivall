import { onRequestGet as listPlaylists } from "../functions/api/playlists.js";
import { onRequestPost as addPlaylist } from "../functions/api/add.js";
import { onRequestPost as deletePlaylist } from "../functions/api/delete.js";

export default {
  async fetch(request, env) {
    const { pathname } = new URL(request.url);
    const ctx = { request, env };
    if (pathname === "/api/playlists" && request.method === "GET") return listPlaylists(ctx);
    if (pathname === "/api/add" && request.method === "POST") return addPlaylist(ctx);
    if (pathname === "/api/delete" && request.method === "POST") return deletePlaylist(ctx);
    return env.ASSETS.fetch(request);
  },
};
