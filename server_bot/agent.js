// ============================================================
//  Lily Customer Agent — WhatsApp + Messenger অটো-রিপ্লাই
//  একটাই ফাইল, কিছু install করতে হয় না। চালানোর কমান্ড:  node agent.js
//  দরকার: Node.js 18 বা তার উপরে
//
//  কীভাবে কাজ করে:
//   • আপনি অফলাইনে থাকলে (অফলাইন-মোড চালু) কাস্টমারের মেসেজে বট রিপ্লাই দেয়।
//   • দাম/স্টকের প্রশ্ন বট নিজেই তালিকা দেখে বলে (AI খরচ হয় না)।
//   • বাকি প্রশ্নের উত্তর AI দেয়: আগে ফ্রি AI, ফ্রি শেষ হলে নিজে থেকে পেইড AI।
//   • বট না বুঝলে আপনাকে WhatsApp-এ জানায়।
//
//  আপনার WhatsApp থেকে বটের নম্বরে লিখে কন্ট্রোল করুন:
//   "অফলাইন" = বট চালু | "অনলাইন" = বট বন্ধ | "স্ট্যাটাস" = অবস্থা দেখুন
//
//  সেটিংস (Environment variables, কোডে চাবি লিখবেন না):
//   VERIFY_TOKEN      Meta webhook যাচাইয়ের যেকোনো গোপন শব্দ
//   APP_SECRET        Meta অ্যাপের App Secret (নকল মেসেজ ঠেকায়, অবশ্যই দিন)
//   WA_TOKEN          WhatsApp Cloud API টোকেন
//   WA_PHONE_ID       WhatsApp Phone Number ID
//   FB_PAGE_TOKEN     ফেসবুক পেজের Page Access Token (Messenger)
//   OWNER_WA          আপনার নিজের WhatsApp নম্বর, দেশের কোডসহ (যেমন 8801XXXXXXXXX)
//   GEMINI_FREE_KEY   ফ্রি AI #১ (Google Gemini)
//   GROQ_FREE_KEY     ফ্রি AI #২ (Groq)
//   PAID_KEY          পেইড AI (Anthropic Claude), ফ্রি শেষ হলে এটা চলবে
//   WA_FREE_LIMIT     মাসে WhatsApp ফ্রি রিপ্লাই কতটা (ডিফল্ট 1000, Meta-র বর্তমান নিয়ম দেখে বদলান)
//   WA_AFTER_FREE     continue = ফ্রি শেষেও রিপ্লাই চলবে (Meta চার্জ করবে) | stop = থেমে যাবে
//   গুরুত্বপূর্ণ নয় এমন: GEMINI_MODEL, GROQ_MODEL, PAID_MODEL, GRAPH_VERSION, PORT
// ============================================================

const http = require("http");
const crypto = require("crypto");
const fs = require("fs");

// ---------- ১. আপনার দোকানের তথ্য (এখানে বদলান) ----------
const SHOP = {
  name: "আমার দোকান",
  about: "আমরা অনলাইনে পণ্য বিক্রি করি।",
  delivery: "ঢাকার ভেতরে ৬০ টাকা, বাইরে ১২০ টাকা। ২-৩ দিনে পৌঁছায়।",
  phone: "01XXXXXXXXX",
};

// stock: 0 মানে স্টকে নেই। aliases = কাস্টমার যেভাবে নাম লিখতে পারে।
const PRODUCTS = [
  { name: "পাওয়ার ব্যাংক", aliases: ["power bank", "powerbank", "পাওয়ারব্যাংক"], price: 1200, stock: 15 },
  { name: "ব্লুটুথ হেডফোন", aliases: ["headphone", "hedphone", "হেডফোন", "bluetooth headphone"], price: 1800, stock: 0 },
  { name: "ফোন কভার", aliases: ["phone cover", "cover", "কভার"], price: 250, stock: 40 },
];

// ---------- ২. সেটিংস ----------
const E = process.env;
const CFG = {
  port: Number(E.PORT) || 3000,
  verifyToken: E.VERIFY_TOKEN || "lily123",
  appSecret: E.APP_SECRET || "",
  graph: E.GRAPH_VERSION || "v23.0",
  waToken: E.WA_TOKEN || "",
  waPhoneId: E.WA_PHONE_ID || "",
  fbToken: E.FB_PAGE_TOKEN || "",
  owner: (E.OWNER_WA || "").replace(/\D/g, ""),
  waFreeLimit: Number(E.WA_FREE_LIMIT) || 1000,
  waAfterFree: E.WA_AFTER_FREE || "continue",
};

const log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);

// ---------- ৩. মনে রাখার জায়গা (state.json ফাইলে) ----------
const STATE_FILE = "state.json";
let S = { offline: true, month: "", waCount: 0, alerted90: false, cooldown: {} };
try { S = { ...S, ...JSON.parse(fs.readFileSync(STATE_FILE, "utf8")) }; } catch (_) {}
const save = () => { try { fs.writeFileSync(STATE_FILE, JSON.stringify(S)); } catch (_) {} };

function rollMonth() {
  const m = new Date().toISOString().slice(0, 7);
  if (S.month !== m) { S.month = m; S.waCount = 0; S.alerted90 = false; save(); }
}

// ---------- ৪. AI সরবরাহকারী: ফ্রি আগে, শেষে পেইড ----------
async function post(url, body, headers = {}) {
  const r = await fetch(url, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...headers },
    body: JSON.stringify(body),
  });
  const t = await r.text();
  if (!r.ok) {
    const e = new Error(`HTTP ${r.status}: ${t.slice(0, 200)}`);
    e.status = r.status;
    throw e;
  }
  try { return JSON.parse(t); } catch (_) { return {}; }
}

async function callGemini(key, system, history, text) {
  const model = E.GEMINI_MODEL || "gemini-2.0-flash";
  const contents = [...history, { role: "user", text }].map((m) => ({
    role: m.role === "assistant" ? "model" : "user",
    parts: [{ text: m.text }],
  }));
  const j = await post(
    `https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent?key=${encodeURIComponent(key)}`,
    { systemInstruction: { parts: [{ text: system }] }, contents }
  );
  const out = j.candidates?.[0]?.content?.parts?.map((p) => p.text).join("") || "";
  if (!out) throw new Error("Gemini খালি উত্তর দিয়েছে");
  return out;
}

async function callGroq(key, system, history, text) {
  const model = E.GROQ_MODEL || "llama-3.3-70b-versatile";
  const messages = [
    { role: "system", content: system },
    ...history.map((m) => ({ role: m.role, content: m.text })),
    { role: "user", content: text },
  ];
  const j = await post(
    "https://api.groq.com/openai/v1/chat/completions",
    { model, messages, max_tokens: 400 },
    { Authorization: `Bearer ${key}` }
  );
  const out = j.choices?.[0]?.message?.content || "";
  if (!out) throw new Error("Groq খালি উত্তর দিয়েছে");
  return out;
}

async function callClaude(key, system, history, text) {
  const model = E.PAID_MODEL || "claude-haiku-5-5";
  const messages = [
    ...history.map((m) => ({ role: m.role, content: m.text })),
    { role: "user", content: text },
  ];
  const j = await post(
    "https://api.anthropic.com/v1/messages",
    { model, max_tokens: 400, system, messages },
    { "x-api-key": key, "anthropic-version": "2023-06-01" }
  );
  const out = j.content?.map((c) => c.text || "").join("") || "";
  if (!out) throw new Error("Claude খালি উত্তর দিয়েছে");
  return out;
}

// এই ক্রমেই চেষ্টা হবে। চাবি না দিলে সেটা বাদ।
const PROVIDERS = [
  { id: "gemini-free", paid: false, key: E.GEMINI_FREE_KEY, call: callGemini },
  { id: "groq-free", paid: false, key: E.GROQ_FREE_KEY, call: callGroq },
  { id: "paid-claude", paid: true, key: E.PAID_KEY, call: callClaude },
].filter((p) => p.key);

async function askAI(history, text) {
  const system = buildSystem();
  let lastErr;
  for (const p of PROVIDERS) {
    if ((S.cooldown[p.id] || 0) > Date.now()) continue; // এখন বিশ্রামে
    try {
      const out = await p.call(p.key, system, history, text);
      return { text: out, by: p.id, paid: p.paid };
    } catch (e) {
      lastErr = e;
      // সীমা/কোটা শেষ হলে ১ ঘণ্টা এটাকে বাদ, অন্য ভুলে ২ মিনিট
      const quota = [402, 403, 429].includes(e.status) || /quota|rate|limit|exhaust/i.test(e.message);
      S.cooldown[p.id] = Date.now() + (quota ? 60 : 2) * 60 * 1000;
      save();
      log(`⚠️ ${p.id} কাজ করেনি${quota ? " (ফ্রি সীমা শেষ?)" : ""}: ${e.message}`);
    }
  }
  throw lastErr || new Error("কোনো AI চালু নেই (চাবি দেওয়া হয়নি)");
}

// ---------- ৫. দাম/স্টকের দ্রুত উত্তর (AI ছাড়া, ভুল হওয়ার ভয় নেই) ----------
const norm = (s) => String(s).toLowerCase().replace(/[\s\-_.,।?!]+/g, " ").trim();

function quickAnswer(text) {
  if (text.length > 80) return null; // লম্বা/জটিল মেসেজ AI দেখবে
  if (!/দাম|price|কত|rate|রেট|আছে|স্টক|stock|available|পাওয়া/i.test(text)) return null;
  const t = norm(text);
  const found = PRODUCTS.filter((p) => [p.name, ...(p.aliases || [])].some((a) => t.includes(norm(a))));
  if (!found.length) return null;
  const lines = found.map((p) =>
    `${p.name}: ${p.price} টাকা। ` + (p.stock > 0 ? `স্টকে আছে ✅` : `দুঃখিত, এখন স্টকে নেই।`)
  );
  return lines.join("\n") + "\nঅর্ডার করতে চাইলে আপনার নাম, ফোন নম্বর ও ঠিকানা লিখে দিন।";
}

function buildSystem() {
  const list = PRODUCTS.map(
    (p) => `- ${p.name}: ${p.price} টাকা, ${p.stock > 0 ? "স্টকে আছে" : "স্টকে নেই"}`
  ).join("\n");
  return `তুমি "${SHOP.name}" এর সহকারী। মালিক এখন অফলাইনে, তাই কাস্টমারের সাথে তুমি কথা বলছ।
${SHOP.about}
ডেলিভারি: ${SHOP.delivery}
ফোন: ${SHOP.phone}

পণ্য ও দামের তালিকা (শুধু এটাই সত্য):
${list}

নিয়ম:
- কাস্টমার যে ভাষায় লেখে (বাংলা, ইংরেজি বা বাংলিশ) সেই ভাষায় ছোট ও ভদ্র উত্তর দাও।
- তালিকার বাইরের দাম, স্টক, ছাড় বা প্রতিশ্রুতি কখনো বানিয়ে বলবে না।
- জানা না থাকলে, অথবা অভিযোগ/রিফান্ড/বড় অর্ডারের কথা হলে বলো "মালিক অনলাইনে এসে আপনাকে জানাবেন" এবং উত্তরের একদম শেষে [HANDOFF] লিখো।
- কেউ অর্ডার করতে চাইলে নাম, ফোন নম্বর ও ঠিকানা চাও।`;
}

// ---------- ৬. মেসেজ পাঠানো ----------
const sendWA = (to, text) =>
  post(
    `https://graph.facebook.com/${CFG.graph}/${CFG.waPhoneId}/messages`,
    { messaging_product: "whatsapp", to, type: "text", text: { body: text.slice(0, 4000) } },
    { Authorization: `Bearer ${CFG.waToken}` }
  );

const sendFB = (id, text) =>
  post(`https://graph.facebook.com/${CFG.graph}/me/messages?access_token=${encodeURIComponent(CFG.fbToken)}`, {
    recipient: { id },
    messaging_type: "RESPONSE",
    message: { text: text.slice(0, 1900) },
  });

// মালিককে খবর (মালিককে আগে বটের নম্বরে একবার মেসেজ দিতে হবে, নইলে WhatsApp পাঠাতে দেয় না)
function notifyOwner(msg) {
  log("📣 মালিকের জন্য:", msg);
  if (CFG.owner && CFG.waToken && CFG.waPhoneId) {
    sendWA(CFG.owner, msg).catch((e) => log("মালিককে পাঠানো যায়নি:", e.message));
  }
}

// ---------- ৭. মালিকের কমান্ড ----------
function ownerCommand(t) {
  const x = norm(t);
  if (/^(\/?offline|অফলাইন)/.test(x)) { S.offline = true; save(); return "✅ বট চালু হয়েছে। কাস্টমারদের রিপ্লাই দেবে।"; }
  if (/^(\/?online|অনলাইন)/.test(x)) { S.offline = false; save(); return "✅ বট বন্ধ। এখন আপনি নিজে রিপ্লাই দিন।"; }
  if (/^(\/?status|স্ট্যাটাস)/.test(x)) {
    rollMonth();
    return `বট: ${S.offline ? "চালু" : "বন্ধ"}\nএই মাসে WhatsApp রিপ্লাই: ${S.waCount}/${CFG.waFreeLimit}\nAI: ${PROVIDERS.map((p) => p.id).join(" → ") || "নেই"}`;
  }
  return null;
}

// ---------- ৮. মূল কাজ ----------
const memory = new Map(); // কাস্টমারের সাথে শেষ কথাবার্তা
const seen = new Set();   // একই মেসেজ দুইবার সামলানো ঠেকায়

async function handle(channel, userId, text, msgId, reply) {
  if (msgId) {
    if (seen.has(msgId)) return;
    seen.add(msgId);
    if (seen.size > 2000) seen.clear();
  }
  rollMonth();

  if (channel === "wa" && CFG.owner && userId === CFG.owner) {
    const c = ownerCommand(text);
    if (c) await reply(c);
    return; // মালিকের অন্য মেসেজে বট রিপ্লাই দেয় না
  }
  if (!S.offline) return; // মালিক অনলাইনে, বট চুপ

  if (channel === "wa" && S.waCount >= CFG.waFreeLimit && CFG.waAfterFree === "stop") {
    notifyOwner("⚠️ WhatsApp-এর ফ্রি সীমা শেষ, বট থেমে আছে। কাস্টমার অপেক্ষা করছে।");
    return;
  }

  let answer = "";
  let by = "rule";
  let handoff = false;

  if (!text) {
    answer = "দুঃখিত, আমি শুধু লেখা বার্তা বুঝতে পারি। দয়া করে লিখে জানান।";
  } else {
    answer = quickAnswer(text);
    if (!answer) {
      const hist = memory.get(channel + userId) || [];
      try {
        const r = await askAI(hist, text);
        answer = r.text;
        by = r.by;
        hist.push({ role: "user", text }, { role: "assistant", text: answer.replace(/\[HANDOFF\]/g, "").trim() });
        memory.set(channel + userId, hist.slice(-12));
      } catch (e) {
        log("❌ কোনো AI কাজ করেনি:", e.message);
        answer = "ধন্যবাদ! মালিক অনলাইনে এসে আপনাকে জানাবেন।";
        by = "fallback";
        handoff = true;
      }
    }
  }

  if (/\[HANDOFF\]/.test(answer)) handoff = true;
  answer = answer.replace(/\[HANDOFF\]/g, "").trim();

  await reply(answer);
  log(`💬 ${channel}:${userId} [${by}] "${String(text).slice(0, 40)}" → উত্তর পাঠানো হয়েছে`);

  if (channel === "wa") {
    S.waCount++;
    if (!S.alerted90 && S.waCount >= CFG.waFreeLimit * 0.9) {
      S.alerted90 = true;
      notifyOwner(`⚠️ এই মাসে WhatsApp রিপ্লাই ${S.waCount}টি হয়েছে। ফ্রি সীমা (${CFG.waFreeLimit}) প্রায় শেষ।`);
    }
    save();
  }
  if (handoff) notifyOwner(`🔔 ${channel === "wa" ? "WhatsApp" : "Messenger"} ${userId}: "${String(text).slice(0, 200)}" (আপনার উত্তর দরকার)`);
}

// ---------- ৯. Meta থেকে আসা মেসেজ ----------
function route(b) {
  if (b.object === "whatsapp_business_account") {
    for (const en of b.entry || []) for (const ch of en.changes || []) {
      for (const m of ch.value?.messages || []) {
        handle("wa", m.from, m.type === "text" ? m.text?.body || "" : "", m.id, (t) => sendWA(m.from, t))
          .catch((e) => log("WA এরর:", e.message));
      }
    }
  } else if (b.object === "page") {
    for (const en of b.entry || []) for (const ev of en.messaging || []) {
      if (!ev.message || ev.message.is_echo) continue;
      handle("fb", ev.sender.id, ev.message.text || "", ev.message.mid, (t) => sendFB(ev.sender.id, t))
        .catch((e) => log("Messenger এরর:", e.message));
    }
  }
}

http.createServer((req, res) => {
  const url = new URL(req.url, "http://localhost");

  // Meta প্রথমবার webhook যাচাই করে
  if (req.method === "GET" && url.pathname === "/webhook") {
    const ok = url.searchParams.get("hub.mode") === "subscribe" &&
               url.searchParams.get("hub.verify_token") === CFG.verifyToken;
    res.statusCode = ok ? 200 : 403;
    return res.end(ok ? url.searchParams.get("hub.challenge") : "");
  }

  if (req.method === "POST" && url.pathname === "/webhook") {
    const chunks = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => {
      const raw = Buffer.concat(chunks);
      if (CFG.appSecret) {
        const want = crypto.createHmac("sha256", CFG.appSecret).update(raw).digest("hex");
        const got = (req.headers["x-hub-signature-256"] || "").replace("sha256=", "");
        if (got.length !== want.length || !crypto.timingSafeEqual(Buffer.from(got), Buffer.from(want))) {
          res.statusCode = 401;
          return res.end();
        }
      }
      res.end("ok"); // Meta-কে সাথে সাথে উত্তর
      try { route(JSON.parse(raw.toString("utf8"))); } catch (e) { log("পার্স এরর:", e.message); }
    });
    return;
  }

  res.end(`Lily Agent চালু ✅ | অফলাইন-মোড: ${S.offline ? "চালু" : "বন্ধ"}`);
}).listen(CFG.port, () => {
  log(`🚀 চালু, পোর্ট ${CFG.port} | AI ক্রম: ${PROVIDERS.map((p) => p.id).join(" → ") || "কোনো AI চাবি নেই!"}`);
  if (!CFG.appSecret) log("⚠️ APP_SECRET দেওয়া নেই, নকল মেসেজ ঠেকানো যাচ্ছে না");
  if (!CFG.waToken) log("ℹ️ WA_TOKEN নেই, WhatsApp বন্ধ");
  if (!CFG.fbToken) log("ℹ️ FB_PAGE_TOKEN নেই, Messenger বন্ধ");
});
