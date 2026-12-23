import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json",
};

const SUPABASE_URL = Deno.env.get("SUPABASE_URL")!;
const SUPABASE_SERVICE_ROLE_KEY = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const BUCKET_NAME = "service-request-files";

function jsonResponse(status: number, payload: Record<string, unknown>) {
  return new Response(JSON.stringify(payload), { status, headers: corsHeaders });
}

async function sha256Hex(value: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return Array.from(new Uint8Array(digest))
    .map((byte) => byte.toString(16).padStart(2, "0"))
    .join("");
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") {
    return jsonResponse(405, { success: false, message: "Méthode non autorisée." });
  }

  try {
    const body = await req.json().catch(() => ({}));
    const sessionToken = typeof body.session_token === "string" ? body.session_token.trim() : "";
    const fileId = typeof body.file_id === "string" ? body.file_id.trim() : "";

    if (!sessionToken || !fileId) {
      return jsonResponse(400, { success: false, message: "Session ou document manquant." });
    }

    const admin = createClient(SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY, {
      auth: { autoRefreshToken: false, persistSession: false },
    });

    const tokenHash = await sha256Hex(sessionToken);
    const { data: session, error: sessionError } = await admin
      .from("client_sessions")
      .select("user_id")
      .eq("token_hash", tokenHash)
      .is("revoked_at", null)
      .gt("expires_at", new Date().toISOString())
      .maybeSingle();

    if (sessionError || !session?.user_id) {
      return jsonResponse(401, { success: false, message: "Session expirée ou invalide. Reconnectez-vous." });
    }

    const { data: file, error: fileError } = await admin
      .from("service_request_files")
      .select("id, request_id, file_name, storage_path, mime_type")
      .eq("id", fileId)
      .maybeSingle();

    if (fileError || !file?.request_id || !file.storage_path) {
      return jsonResponse(404, { success: false, message: "Document introuvable." });
    }

    const { data: request, error: requestError } = await admin
      .from("service_requests")
      .select("id, user_id, status, payment_status")
      .eq("id", file.request_id)
      .eq("user_id", session.user_id)
      .maybeSingle();

    if (requestError || !request) {
      return jsonResponse(404, { success: false, message: "Ce document ne correspond pas à votre dossier." });
    }

    const approved = ["approved", "published"].includes(String(request.status).toLowerCase());
    const paid = ["confirmed", "not_required"].includes(String(request.payment_status).toLowerCase());

    if (!approved || !paid) {
      return jsonResponse(403, {
        success: false,
        message: "Téléchargement verrouillé : ADM doit valider la demande et confirmer le paiement si nécessaire.",
      });
    }

    const { data: signed, error: signedError } = await admin.storage
      .from(BUCKET_NAME)
      .createSignedUrl(file.storage_path, 600, { download: file.file_name });

    if (signedError || !signed?.signedUrl) {
      return jsonResponse(500, { success: false, message: "Impossible de préparer le téléchargement. Réessayez." });
    }

    return jsonResponse(200, {
      success: true,
      signed_url: signed.signedUrl,
      file_name: file.file_name,
      mime_type: file.mime_type ?? "application/octet-stream",
      expires_in: 600,
    });
  } catch (_error) {
    return jsonResponse(500, { success: false, message: "Une erreur interne a empêché le téléchargement." });
  }
});
