import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};
const reply = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { ...cors, "Content-Type": "application/json" } });
const url = Deno.env.get("SUPABASE_URL") ?? "";
const key = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
const client = () => createClient(url, key, { auth: { persistSession: false, autoRefreshToken: false } });

async function rpc(name: string, body: Record<string, unknown>) {
  const response = await fetch(url + "/rest/v1/rpc/" + name, {
    method: "POST",
    headers: { apikey: key, Authorization: "Bearer " + key, "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(typeof data.message === "string" ? data.message : "Erreur du service de statuts.");
  return data;
}
function decodeBase64(value: string) {
  const clean = value.replace(/^data:[^,]+,/, "");
  const binary = atob(clean);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes;
}
Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return reply({ success: false, message: "Méthode non autorisée." }, 405);
  if (!url || !key) return reply({ success: false, message: "Configuration serveur incomplète." }, 500);
  try {
    const body = await req.json();
    const token = typeof body.session_token === "string" ? body.session_token : "";
    if (token.length < 20) return reply({ success: false, message: "Session privée invalide." }, 401);

    if (body.action === "list") {
      const result = await rpc("private_status_list", { p_session_token: token });
      if (!result.success) return reply(result, 401);
      const identity = await rpc("private_status_current_user", { p_session_token: token });
      if (!identity.success || !identity.user_id) return reply({ success: false, message: "Session privée invalide." }, 401);
      const statuses = [];
      const avatarCache = new Map<string, string>();
      for (const row of Array.isArray(result.statuses) ? result.statuses : []) {
        let media_url = "";
        let author_photo_url = "";
        if (row.status_kind === "photo" && typeof row.media_path === "string") {
          const signed = await client().storage.from("private-status-media").createSignedUrl(row.media_path, 1800);
          if (!signed.error) media_url = signed.data.signedUrl;
        }
        const authorId = String(row.user_id ?? "");
        const photoPath = String(row.photo_path ?? "");
        if (authorId && photoPath) {
          if (!avatarCache.has(authorId)) {
            const avatar = await client().storage.from("profile-photos").createSignedUrl(photoPath, 1800);
            avatarCache.set(authorId, avatar.error ? "" : avatar.data.signedUrl);
          }
          author_photo_url = avatarCache.get(authorId) ?? "";
        }
        statuses.push({ ...row, media_url, author_photo_url });
      }
      return reply({ success: true, statuses, current_user_id: identity.user_id });
    }

    if (body.action === "view") {
      const result = await rpc("private_status_mark_viewed", {
        p_session_token: token,
        p_status_id: body.status_id,
      });
      return reply(result, result.success ? 200 : 403);
    }

    if (body.action === "publish_text") {
      const result = await rpc("private_status_publish", {
        p_session_token: token,
        p_status_kind: "text",
        p_text_content: String(body.text_content ?? ""),
        p_background_color: String(body.background_color ?? "#128C4A"),
        p_font_style: String(body.font_style ?? "classic"),
        p_media_path: null,
        p_media_type: null,
      });
      return reply(result, result.success ? 200 : 400);
    }

    if (body.action === "publish_photo") {
      const mime = String(body.media_type ?? "");
      const ext = ({ "image/jpeg": "jpg", "image/png": "png", "image/webp": "webp" } as Record<string, string>)[mime];
      if (!ext || typeof body.image_base64 !== "string") return reply({ success: false, message: "Photo ou format invalide." }, 400);
      const bytes = decodeBase64(body.image_base64);
      if (bytes.length < 1 || bytes.length > 8 * 1024 * 1024) return reply({ success: false, message: "La photo doit faire 8 Mo maximum." }, 400);
      // Valider le jeton avant toute écriture Storage.
      const validated = await rpc("private_status_list", { p_session_token: token });
      if (!validated.success) return reply({ success: false, message: "Session privée invalide." }, 401);
      const sessionCheck = await fetch(url + "/rest/v1/rpc/private_status_current_user", {
        method: "POST",
        headers: { apikey: key, Authorization: "Bearer " + key, "Content-Type": "application/json" },
        body: JSON.stringify({ p_session_token: token }),
      });
      const identity = await sessionCheck.json().catch(() => ({}));
      if (!sessionCheck.ok || !identity.user_id) return reply({ success: false, message: "Compte privé introuvable." }, 401);
      const path = String(identity.user_id) + "/" + crypto.randomUUID() + "." + ext;
      const uploaded = await client().storage.from("private-status-media").upload(path, bytes, { contentType: mime, upsert: false });
      if (uploaded.error) return reply({ success: false, message: "Envoi de la photo impossible." }, 502);
      try {
        const result = await rpc("private_status_publish", {
          p_session_token: token, p_status_kind: "photo", p_text_content: "",
          p_background_color: "#128C4A", p_font_style: "classic",
          p_media_path: path, p_media_type: mime,
        });
        return reply(result, result.success ? 200 : 400);
      } catch (error) {
        await client().storage.from("private-status-media").remove([path]);
        throw error;
      }
    }
    return reply({ success: false, message: "Action inconnue." }, 400);
  } catch (error) {
    return reply({ success: false, message: error instanceof Error ? error.message : "Erreur du service de statuts." }, 400);
  }
});