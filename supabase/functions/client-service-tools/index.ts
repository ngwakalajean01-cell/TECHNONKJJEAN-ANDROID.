const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json; charset=utf-8",
};

function reply(status: number, body: Record<string, unknown>) {
  return new Response(JSON.stringify(body), { status, headers: corsHeaders });
}
async function sha256(value: string): Promise<string> {
  const bytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return Array.from(new Uint8Array(bytes)).map(b => b.toString(16).padStart(2, "0")).join("");
}
function normalize(value: string): string {
  return value.normalize("NFD").replace(/[\u0300-\u036f]/g, "").toLocaleLowerCase("fr")
    .replace(/[^\p{L}\p{N}]+/gu, " ").trim();
}
function questionData(row: Record<string, unknown>) {
  let d: Record<string, unknown> = {};
  try { d = JSON.parse(String(row.description ?? "{}")); } catch { return null; }
  const question = String(d.question ?? d.prompt ?? "").trim();
  const answer = String(d.answer ?? d.correct_answer ?? "").trim();
  if (!question || !answer) return null;
  const options = Array.isArray(d.options) ? d.options.map(x => String(x)) : [];
  return {
    id: Number(row.id), title: String(row.title ?? ""),
    category: String(d.category ?? "Culture générale"),
    trade: String(d.trade ?? ""), level: String(d.level ?? "Tous niveaux"),
    prompt: question, options, answer,
    explanation: String(d.explanation ?? "Aucune explication détaillée n’a été publiée pour cette question."),
  };
}
async function rest(path: string, method = "GET", body?: unknown) {
  const base = Deno.env.get("SUPABASE_URL")!;
  const key = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
  const response = await fetch(base.replace(/\/$/, "") + "/rest/v1/" + path, {
    method,
    headers: { apikey: key, Authorization: "Bearer " + key, "Content-Type": "application/json", Prefer: "return=representation" },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await response.text();
  if (!response.ok) throw new Error("Database request failed: " + response.status);
  return text ? JSON.parse(text) : [];
}
async function sessionUserId(token: string): Promise<string | null> {
  if (!token) return null;
  const hash = await sha256(token);
  const rows = await rest("client_sessions?select=user_id&token_hash=eq." + encodeURIComponent(hash) +
    "&revoked_at=is.null&expires_at=gt." + encodeURIComponent(new Date().toISOString()) + "&limit=1");
  if (!Array.isArray(rows) || rows.length !== 1) return null;
  const userId = String(rows[0]?.user_id ?? "").trim();
  return userId || null;
}
async function hasConfirmedServiceAccess(userId: string, serviceNumber: number): Promise<boolean> {
  const base = "service_requests?select=id&user_id=eq." + encodeURIComponent(userId) +
    "&service_number=eq." + serviceNumber + "&payment_status=eq.confirmed";
  const filter = serviceNumber === 25 ? base + "&limit=1" : base + "&status=in.(approved,published)&limit=1";
  const rows = await rest(filter);
  return Array.isArray(rows) && rows.length > 0;
}
async function ai(prompt: string, maxTokens = 1200, systemPrompt = "Tu es un assistant pédagogique francophone de TECHNONKJJEAN. Sois exact, structuré et transparent. N’invente pas de faits ni de sources. Réponds en français.") {
  const key = Deno.env.get("OPENROUTER_API_KEY");
  if (!key) throw new Error("L’outil IA n’est pas configuré sur le serveur.");
  const model = Deno.env.get("OPENROUTER_MODEL") || "openrouter/free";
  const response = await fetch("https://openrouter.ai/api/v1/chat/completions", {
    method: "POST",
    headers: { Authorization: "Bearer " + key, "Content-Type": "application/json" },
    body: JSON.stringify({ model, temperature: 0.25, max_tokens: maxTokens,
      messages: [
        { role: "system", content: systemPrompt },
        { role: "user", content: prompt }
      ] })
  });
  const data = await response.json();
  if (!response.ok) throw new Error("Le moteur IA est indisponible (HTTP " + response.status + ").");
  const answer = data?.choices?.[0]?.message?.content;
  if (typeof answer !== "string" || !answer.trim()) throw new Error("Aucune réponse IA exploitable.");
  return answer.trim();
}
Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return reply(405, { success: false, error: "Méthode non autorisée." });
  try {
    const body = await req.json();
    const token = typeof body.sessionToken === "string" ? body.sessionToken.trim() : "";
    const userId = await sessionUserId(token);
    if (!userId) return reply(401, { success: false, error: "Session client invalide ou expirée. Reconnectez-vous." });
    const task = String(body.task ?? "");
    const requiredServiceByTask: Record<string, number> = {
      school_assistant: 22,
      translate: 23,
      exam_list: 25,
      exam_grade: 25,
      exam_history: 25,
      summarize: 26,
      digital_lesson: 27,
      correct_french: 28,
    };
    const requiredService = requiredServiceByTask[task];
    if (requiredService && !(await hasConfirmedServiceAccess(userId, requiredService))) {
      return reply(403, { success: false, error: "Accès verrouillé : le paiement du service doit être confirmé avant de commencer le questionnaire." });
    }
    if (task === "exam_list") {
      const offset = Math.max(0, Math.min(100000000, Number(body.offset) || 0));
      const limit = Math.max(1, Math.min(100, Number(body.limit) || 50));
      const category = String(body.category ?? "").trim();
      const categoryFilter = category ? "&description=ilike.*" + encodeURIComponent(category) + "*" : "";
      const rows = await rest("content?select=id,title,description&content_type=eq.exam_question&is_published=eq.true" + categoryFilter + "&order=id.asc&limit=" + limit + "&offset=" + offset);
      const questions = (Array.isArray(rows) ? rows : []).map(questionData).filter(Boolean).map((q: any) => ({
        id: q.id, title: q.title, category: q.category, trade: q.trade, level: q.level, prompt: q.prompt, options: q.options
      }));
      return reply(200, { success: true, questions, nextOffset: offset + (Array.isArray(rows) ? rows.length : 0), hasMore: Array.isArray(rows) && rows.length === limit });
    }
    if (task === "exam_grade") {
      const responses = Array.isArray(body.responses) ? body.responses.slice(0, 100) : [];
      const ids = [...new Set(responses.map((x: any) => Number(x.id)).filter((x: number) => Number.isSafeInteger(x) && x > 0))];
      if (!ids.length) return reply(400, { success: false, error: "Aucune réponse à corriger." });
      const filter = "content?select=id,title,description&content_type=eq.exam_question&is_published=eq.true&id=in.(" + ids.join(",") + ")";
      const rows = await rest(filter);
      const byId = new Map<number, ReturnType<typeof questionData>>((rows as any[]).map(row => [Number(row.id), questionData(row)] as [number, ReturnType<typeof questionData>]));
      const results = responses.map((r: any) => {
        const q: any = byId.get(Number(r.id));
        if (!q) return null;
        const userAnswer = String(r.answer ?? "");
        const correct = normalize(userAnswer) === normalize(q.answer);
        return {
          id: q.id, title: q.title, prompt: q.prompt, userAnswer,
          correct, expectedAnswer: q.answer, explanation: q.explanation
        };
      }).filter(Boolean);
      const score = results.filter((x: any) => x.correct).length;
      const total = results.length;
      if (total < 1) return reply(400, { success: false, error: "Aucune question valide à enregistrer." });
      const saved = await rest("exam_attempts", "POST", {
        user_id: userId,
        discipline: String(body.category ?? "Tous les domaines").trim() || "Tous les domaines",
        score,
        total,
        score_percent: Math.round(score * 100 / total),
        responses: results
      });
      const attempt = Array.isArray(saved) ? saved[0] : null;
      return reply(200, {
        success: true, score, total, results,
        attemptId: attempt?.id ? String(attempt.id) : ""
      });
    }
    if (task === "exam_history") {
      const rows = await rest(
        "exam_attempts?select=id,discipline,score,total,score_percent,responses,created_at&user_id=eq." +
        encodeURIComponent(userId) + "&order=created_at.desc&limit=50"
      );
      return reply(200, { success: true, attempts: Array.isArray(rows) ? rows : [] });
    }
    if (task === "summarize" || task === "correct_french" || task === "digital_lesson") {
      const text = String(body.text ?? "").trim();
      if (!text || text.length > 18000) return reply(400, { success: false, error: "Le texte est vide ou dépasse 18 000 caractères." });
      let prompt = "";
      if (task === "summarize") prompt = "Résume fidèlement le cours ci-dessous. Donne : résumé structuré, notions clés, définitions importantes, puis 5 questions de révision sans inventer de notions absentes.\n\nCOURS :\n" + text;
      if (task === "correct_french") prompt = "Corrige l’orthographe, la grammaire, les accords, la conjugaison et la ponctuation du texte. Affiche d’abord le texte corrigé, puis explique brièvement les principales corrections. Préserve le sens et n’ajoute pas de faits.\n\nTEXTE :\n" + text;
      if (task === "digital_lesson") prompt = "Crée une leçon progressive d’initiation à l’informatique pour débutant sur le thème suivant : " + text + ". Structure : objectifs, explication simple, étapes pratiques, exemple, exercice et corrigé détaillé. Précise les précautions de sécurité numérique utiles.";
      return reply(200, { success: true, answer: await ai(prompt, 1800) });
    }
    if (task === "school_assistant") {
      const text = String(body.text ?? "").trim();
      const subject = String(body.subject ?? "Scolaire").trim();
      if (!text || text.length > 8000) return reply(400, { success: false, error: "La question est vide ou dépasse 8 000 caractères." });
      const prompt = "Réponds comme un enseignant patient pour un élève. Matière : " + subject +
        ". Explique les notions progressivement, détaille les étapes de résolution, donne un exemple simple et termine par un petit exercice de vérification si cela est pertinent. Ne fabrique pas de données et signale clairement toute incertitude.\n\nQUESTION :\n" + text;
      return reply(200, { success: true, answer: await ai(prompt, 1800) });
    }
    if (task === "translate") {
      const text = String(body.text ?? "").trim();
      const sourceLanguage = String(body.sourceLanguage ?? "").trim();
      const targetLanguage = String(body.targetLanguage ?? "").trim();
      const supported = ["Français", "English", "Lingala", "Kikongo", "Swahili", "Tshiluba"];
      if (!text || text.length > 12000) return reply(400, { success: false, error: "Le texte est vide ou dépasse 12 000 caractères." });
      if (!supported.includes(sourceLanguage) || !supported.includes(targetLanguage)) {
        return reply(400, { success: false, error: "Langue source ou cible non prise en charge." });
      }
      if (sourceLanguage === targetLanguage) return reply(200, { success: true, answer: text });
      const prompt = "Traduis fidèlement le texte suivant de " + sourceLanguage + " vers " + targetLanguage +
        ". Retourne la traduction uniquement, sans préambule. Préserve le sens, les noms propres, les nombres, les paragraphes et la ponctuation. Pour les langues ayant des variantes régionales, utilise une forme courante et signale une incertitude seulement si une expression est réellement ambiguë. N'invente pas une traduction lorsque tu ne connais pas un terme.\n\nTEXTE :\n" + text;
      const translationSystem = "Tu es un traducteur multilingue prudent. Respecte strictement la langue cible indiquée dans la demande. Ne réponds pas en français sauf si le français est la langue cible. Ne prétends pas à une certitude lorsque la traduction d'une langue locale ou d'une expression régionale est incertaine.";
      return reply(200, { success: true, answer: await ai(prompt, 1800, translationSystem) });
    }
    return reply(400, { success: false, error: "Fonction demandée inconnue." });
  } catch (error) {
    console.error("client-service-tools:", error instanceof Error ? error.message : "unknown");
    return reply(502, { success: false, error: error instanceof Error ? error.message : "Service temporairement indisponible." });
  }
});