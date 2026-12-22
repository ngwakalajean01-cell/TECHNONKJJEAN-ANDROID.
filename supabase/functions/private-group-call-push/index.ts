import "jsr:@supabase/functions-js/edge-runtime.d.ts";

const headers = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};
let cachedToken = "";
let cachedUntil = 0;
const response = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { ...headers, "Content-Type": "application/json" } });

function b64url(value: Uint8Array | string): string {
  const bytes = typeof value === "string" ? new TextEncoder().encode(value) : value;
  let binary = "";
  for (const b of bytes) binary += String.fromCharCode(b);
  return btoa(binary).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
}
function pemBuffer(pem: string): ArrayBuffer {
  const raw = atob(pem.replace("-----BEGIN PRIVATE KEY-----", "").replace("-----END PRIVATE KEY-----", "").replace(/\s/g, ""));
  const bytes = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i++) bytes[i] = raw.charCodeAt(i);
  return bytes.buffer;
}
async function getFcmAccessToken(sa: {project_id:string;client_email:string;private_key:string;token_uri?:string}): Promise<string> {
  if (cachedToken && Date.now() < cachedUntil - 60000) return cachedToken;
  const now = Math.floor(Date.now() / 1000);
  const unsigned = b64url(JSON.stringify({alg:"RS256",typ:"JWT"})) + "." +
    b64url(JSON.stringify({iss:sa.client_email,scope:"https://www.googleapis.com/auth/firebase.messaging",aud:sa.token_uri || "https://oauth2.googleapis.com/token",iat:now,exp:now+3600}));
  const key = await crypto.subtle.importKey("pkcs8",pemBuffer(sa.private_key),{name:"RSASSA-PKCS1-v1_5",hash:"SHA-256"},false,["sign"]);
  const sig = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5",key,new TextEncoder().encode(unsigned)));
  const tokenRes = await fetch(sa.token_uri || "https://oauth2.googleapis.com/token",{method:"POST",headers:{"Content-Type":"application/x-www-form-urlencoded"},body:new URLSearchParams({grant_type:"urn:ietf:params:oauth:grant-type:jwt-bearer",assertion:unsigned+"."+b64url(sig)})});
  const tokenBody = await tokenRes.json();
  if (!tokenRes.ok || !tokenBody.access_token) throw new Error("Firebase OAuth failed");
  cachedToken = tokenBody.access_token;
  cachedUntil = Date.now() + Number(tokenBody.expires_in || 3600) * 1000;
  return cachedToken;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok",{headers});
  if (req.method !== "POST") return response({success:false,message:"Méthode non autorisée."},405);
  try {
    const body = await req.json();
    const sessionToken = typeof body.session_token === "string" ? body.session_token.trim() : "";
    const callId = typeof body.call_id === "string" ? body.call_id.trim() : "";
    if (!sessionToken || sessionToken.length > 4096 || !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(callId))
      return response({success:false,message:"Paramètres d'appel invalides."},400);

    const url = Deno.env.get("SUPABASE_URL");
    const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
    const firebaseJson = Deno.env.get("FIREBASE_SERVICE_ACCOUNT_JSON");
    if (!url || !serviceKey || !firebaseJson) return response({success:false,message:"Configuration des notifications incomplète."},503);

    const payloadRes = await fetch(url.replace(/\/$/,"") + "/rest/v1/rpc/get_private_group_call_push_payload",{
      method:"POST",headers:{"Content-Type":"application/json",apikey:serviceKey,Authorization:"Bearer "+serviceKey},
      body:JSON.stringify({p_session_token:sessionToken,p_call_id:callId}),
    });
    const payload = await payloadRes.json();
    if (!payloadRes.ok || payload?.success !== true) return response({success:false,message:payload?.message || "Appel non autorisé ou expiré."},403);
    const tokens = Array.isArray(payload.tokens) ? [...new Set(payload.tokens.filter((v:unknown)=>typeof v==="string" && v.length>20))] : [];
    if (!tokens.length) return response({success:true,sent:0,failed:0,message:"Aucun appareil membre ne possède de jeton FCM actif."});

    let sa: {project_id:string;client_email:string;private_key:string;token_uri?:string};
    try { sa = JSON.parse(firebaseJson); } catch { return response({success:false,message:"Secret Firebase JSON invalide."},500); }
    if (!sa.project_id || !sa.client_email || !sa.private_key) return response({success:false,message:"Compte de service Firebase incomplet."},500);
    const access = await getFcmAccessToken(sa);
    const endpoint = "https://fcm.googleapis.com/v1/projects/" + encodeURIComponent(sa.project_id) + "/messages:send";
    const results = await Promise.all(tokens.map(async (token:string) => {
      const sent = await fetch(endpoint,{method:"POST",headers:{Authorization:"Bearer "+access,"Content-Type":"application/json"},body:JSON.stringify({
        message:{
          token,
          notification:{title:"Appel audio de groupe",body:(payload.caller_name || "Un membre")+" appelle le groupe TECHNONKJJEAN"},
          data:{call_id:String(payload.call_id),conversation_id:String(payload.conversation_id),call_type:"audio",caller_user_id:String(payload.caller_user_id),caller_name:String(payload.caller_name || "Un membre"),group_call:"true",call_invitation:"true"},
          android:{priority:"HIGH",ttl:"90s",notification:{channel_id:"private_group_incoming_calls",sound:"default",visibility:"PUBLIC",tag:"nkj-group-call-"+String(payload.call_id)}},
        },
      })});
      return sent.ok;
    }));
    const sent = results.filter(Boolean).length;
    return response({success:sent>0,sent,failed:results.length-sent,message:sent>0?"Invitation audio envoyée aux appareils des membres du groupe.":"Firebase n'a accepté aucune invitation."},sent>0?200:502);
  } catch (_error) {
    return response({success:false,message:"Erreur interne pendant l'invitation audio de groupe."},500);
  }
});
