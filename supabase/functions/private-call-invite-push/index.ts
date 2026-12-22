import "jsr:@supabase/functions-js/edge-runtime.d.ts";
const corsHeaders={"Access-Control-Allow-Origin":"*","Access-Control-Allow-Headers":"authorization, x-client-info, apikey, content-type","Access-Control-Allow-Methods":"POST, OPTIONS"};
let cachedAccessToken="",cachedAccessTokenExpiresAt=0;
function jsonResponse(body:unknown,status=200){return new Response(JSON.stringify(body),{status,headers:{...corsHeaders,"Content-Type":"application/json"}});}
function base64Url(input:Uint8Array|string):string{const bytes=typeof input==="string"?new TextEncoder().encode(input):input;let binary="";for(const byte of bytes)binary+=String.fromCharCode(byte);return btoa(binary).replace(/=/g,"").replace(/\+/g,"-").replace(/\//g,"_");}
function pemToArrayBuffer(pem:string):ArrayBuffer{const clean=pem.replace("-----BEGIN PRIVATE KEY-----","").replace("-----END PRIVATE KEY-----","").replace(/\s/g,"");const binary=atob(clean);const bytes=new Uint8Array(binary.length);for(let i=0;i<binary.length;i++)bytes[i]=binary.charCodeAt(i);return bytes.buffer;}
async function getFirebaseAccessToken(sa:{project_id:string;client_email:string;private_key:string;token_uri?:string}):Promise<string>{
 if(cachedAccessToken&&Date.now()<cachedAccessTokenExpiresAt-60000)return cachedAccessToken;
 const now=Math.floor(Date.now()/1000),header=base64Url(JSON.stringify({alg:"RS256",typ:"JWT"}));
 const claim=base64Url(JSON.stringify({iss:sa.client_email,scope:"https://www.googleapis.com/auth/firebase.messaging",aud:sa.token_uri||"https://oauth2.googleapis.com/token",iat:now,exp:now+3600}));
 const unsigned=header+"."+claim;const key=await crypto.subtle.importKey("pkcs8",pemToArrayBuffer(sa.private_key),{name:"RSASSA-PKCS1-v1_5",hash:"SHA-256"},false,["sign"]);
 const signature=new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5",key,new TextEncoder().encode(unsigned)));
 const assertion=unsigned+"."+base64Url(signature);
 const response=await fetch(sa.token_uri||"https://oauth2.googleapis.com/token",{method:"POST",headers:{"Content-Type":"application/x-www-form-urlencoded"},body:new URLSearchParams({grant_type:"urn:ietf:params:oauth:grant-type:jwt-bearer",assertion})});
 const body=await response.json();if(!response.ok||!body.access_token)throw new Error("Échec de l'authentification Firebase.");
 cachedAccessToken=body.access_token;cachedAccessTokenExpiresAt=Date.now()+Number(body.expires_in||3600)*1000;return cachedAccessToken;
}
Deno.serve(async(req:Request)=>{
 if(req.method==="OPTIONS")return new Response("ok",{headers:corsHeaders});
 if(req.method!=="POST")return jsonResponse({success:false,message:"Méthode non autorisée."},405);
 try{
  const body=await req.json(),sessionToken=typeof body.session_token==="string"?body.session_token.trim():"",callId=typeof body.call_id==="string"?body.call_id.trim():"",invitedUserId=typeof body.invited_user_id==="string"?body.invited_user_id.trim():"";
  const uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
  if(!sessionToken||sessionToken.length>4096||!uuid.test(callId)||!uuid.test(invitedUserId))return jsonResponse({success:false,message:"Paramètres d'invitation invalides."},400);
  const supabaseUrl=Deno.env.get("SUPABASE_URL"),serviceRoleKey=Deno.env.get("SUPABASE_SERVICE_ROLE_KEY"),firebaseJson=Deno.env.get("FIREBASE_SERVICE_ACCOUNT_JSON");
  if(!supabaseUrl||!serviceRoleKey||!firebaseJson)return jsonResponse({success:false,message:"Configuration serveur des notifications incomplète."},503);
  const rpc=await fetch(supabaseUrl.replace(/\/$/,"")+"/rest/v1/rpc/get_private_call_invite_push_payload",{method:"POST",headers:{"Content-Type":"application/json","apikey":serviceRoleKey,"Authorization":"Bearer "+serviceRoleKey},body:JSON.stringify({p_session_token:sessionToken,p_call_id:callId,p_invited_user_id:invitedUserId})});
  const payload=await rpc.json();if(!rpc.ok||payload?.success!==true)return jsonResponse({success:false,message:payload?.message||"Invitation d'appel non autorisée ou expirée."},403);
  const tokens=Array.isArray(payload.tokens)?payload.tokens.filter((v:unknown)=>typeof v==="string"&&v.length>20):[];
  if(!tokens.length)return jsonResponse({success:true,sent:0,message:"Aucun appareil destinataire enregistré."});
  let sa:{project_id:string;client_email:string;private_key:string;token_uri?:string};try{sa=JSON.parse(firebaseJson);}catch{return jsonResponse({success:false,message:"Le secret Firebase n'est pas un JSON valide."},500);}
  if(!sa.project_id||!sa.client_email||!sa.private_key)return jsonResponse({success:false,message:"Le compte de service Firebase est incomplet."},500);
  const accessToken=await getFirebaseAccessToken(sa),endpoint="https://fcm.googleapis.com/v1/projects/"+encodeURIComponent(sa.project_id)+"/messages:send";
  const results=await Promise.all(tokens.map(async(token:string)=>{
   const response=await fetch(endpoint,{method:"POST",headers:{"Authorization":"Bearer "+accessToken,"Content-Type":"application/json"},body:JSON.stringify({message:{token,notification:{title:payload.call_type==="video"?"Invitation à un appel vidéo":"Invitation à un appel audio",body:(payload.caller_name||"Votre contact")+" vous invite à rejoindre un appel TECHNONKJJEAN"},data:{call_id:String(payload.call_id),call_type:payload.call_type==="video"?"video":"audio",caller_user_id:String(payload.caller_user_id),caller_name:String(payload.caller_name||"Votre contact"),call_invitation:"true"},android:{priority:"HIGH",ttl:"90s",notification:{channel_id:"private_incoming_calls",sound:"default",visibility:"PUBLIC"}}}})});
   return {ok:response.ok,status:response.status};
  }));
  const sent=results.filter(x=>x.ok).length;
  return jsonResponse({success:sent>0,sent,failed:results.length-sent,message:sent>0?"Notification d'invitation envoyée.":"Firebase n'a accepté aucune notification."},sent>0?200:502);
 }catch{return jsonResponse({success:false,message:"Erreur interne pendant l'envoi de l'invitation."},500);}
});
