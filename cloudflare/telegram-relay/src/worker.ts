// Telegram backup relay entrypoint.
// Keep deployment configuration synchronized with this service.
export interface Env {
  BACKUPS: KVNamespace;
  TELEGRAM_BOT_TOKEN: string;
  TELEGRAM_WEBHOOK_SECRET: string;
}

type UserRecord = {
  chatId: number;
  verifier: string;
  fileId?: string;
  fileSize?: number;
  backedUpAt?: string;
  messageId?: number;
};

const MAX_RESTORABLE_BYTES = 20_000_000;

function json(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" }
  });
}

function validEmail(value: string): boolean {
  return value.length <= 254 && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value);
}

function randomCode(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(12));
  return Array.from(bytes, b => b.toString(16).padStart(2, "0")).join("");
}

async function sha256(value: string): Promise<string> {
  const bytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return Array.from(new Uint8Array(bytes), b => b.toString(16).padStart(2, "0")).join("");
}

function constantTimeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

async function telegram(env: Env, method: string, body?: FormData | URLSearchParams): Promise<any> {
  const response = await fetch(`https://api.telegram.org/bot${env.TELEGRAM_BOT_TOKEN}/${method}`, {
    method: body ? "POST" : "GET",
    body
  });
  const data: any = await response.json();
  if (!response.ok || !data.ok) throw new Error(data.description || "Telegram API request failed");
  return data.result;
}

async function sendMessage(env: Env, chatId: number, text: string): Promise<void> {
  await telegram(env, "sendMessage", new URLSearchParams({ chat_id: String(chatId), text }));
}

async function authorizedUser(request: Request, env: Env): Promise<{ email: string; user: UserRecord } | null> {
  const email = (request.headers.get("x-qalab-email") || "").trim().toLowerCase();
  const token = (request.headers.get("authorization") || "").replace(/^Bearer\s+/i, "");
  if (!validEmail(email) || token.length < 32) return null;
  const raw = await env.BACKUPS.get<UserRecord>(`user:${email}`, "json");
  if (!raw) return null;
  const verifier = await sha256(token);
  if (!constantTimeEqual(verifier, raw.verifier)) return null;
  return { email, user: raw };
}

async function handleWebhook(request: Request, env: Env): Promise<Response> {
  if (request.headers.get("x-telegram-bot-api-secret-token") !== env.TELEGRAM_WEBHOOK_SECRET) {
    return new Response("Forbidden", { status: 403 });
  }
  const update: any = await request.json();
  const message = update.message;
  const text = String(message?.text || "");
  const match = text.match(/^\/start\s+([a-f0-9]{24})$/i);
  if (!message?.chat?.id || !match) return json({ ok: true });
  const code = match[1].toLowerCase();
  const link = await env.BACKUPS.get<{ email: string; verifier: string }>(`link:${code}`, "json");
  if (!link) {
    await sendMessage(env, message.chat.id, "رابط الربط غير صالح أو انتهت صلاحيته. ارجع لتطبيق قِلاب واطلب رابطاً جديداً.");
    return json({ ok: true });
  }
  const record: UserRecord = { chatId: message.chat.id, verifier: link.verifier };
  await env.BACKUPS.put(`user:${link.email}`, JSON.stringify(record));
  await env.BACKUPS.delete(`link:${code}`);
  await sendMessage(env, message.chat.id, "تم ربط تيليجرام بتطبيق قِلاب. النسخ الاحتياطية حتكون مشفّرة وما بقدر البوت يقرأ محتواها.");
  return json({ ok: true });
}

async function route(request: Request, env: Env): Promise<Response> {
  const url = new URL(request.url);
  if (request.method === "GET" && url.pathname === "/health") return json({ ok: true, service: "qalab-telegram-relay" });
  if (request.method === "POST" && url.pathname === "/telegram/webhook") return handleWebhook(request, env);

  if (request.method === "POST" && url.pathname === "/api/link") {
    const body: any = await request.json();
    const email = String(body.email || "").trim().toLowerCase();
    const token = String(body.authToken || "");
    if (!validEmail(email) || token.length < 32) return json({ error: "بيانات الربط غير صالحة" }, 400);
    const verifier = await sha256(token);
    const existing = await env.BACKUPS.get<UserRecord>(`user:${email}`, "json");
    if (existing && !constantTimeEqual(existing.verifier, verifier)) return json({ error: "هذا البريد مربوط بمفتاح نسخ مختلف" }, 409);
    const code = randomCode();
    await env.BACKUPS.put(`link:${code}`, JSON.stringify({ email, verifier }), { expirationTtl: 600 });
    const bot = await telegram(env, "getMe");
    return json({ url: `https://t.me/${bot.username}?start=${code}`, expiresInSeconds: 600 });
  }

  if (request.method === "GET" && url.pathname === "/api/status") {
    const auth = await authorizedUser(request, env);
    if (!auth) return json({ error: "غير مصرح" }, 401);
    return json({ linked: true, lastBackup: auth.user.backedUpAt || null, size: auth.user.fileSize || 0 });
  }

  if (request.method === "POST" && url.pathname === "/api/backup") {
    const auth = await authorizedUser(request, env);
    if (!auth) return json({ error: "غير مصرح" }, 401);
    const declaredLength = Number(request.headers.get("content-length") || 0);
    if (declaredLength > MAX_RESTORABLE_BYTES) {
      return json({ error: "حجم النسخة أكبر من الحد القابل للاستعادة عبر Telegram Bot API (20 MB)" }, 413);
    }
    const bytes = await request.arrayBuffer();
    if (bytes.byteLength === 0 || bytes.byteLength > MAX_RESTORABLE_BYTES) {
      return json({ error: "حجم النسخة أكبر من الحد القابل للاستعادة عبر Telegram Bot API (20 MB)" }, 413);
    }
    const form = new FormData();
    form.set("chat_id", String(auth.user.chatId));
    form.set("caption", "نسخة قِلاب الاحتياطية المشفّرة");
    form.set("document", new File([bytes], "qalab-backup.qbackup", { type: "application/octet-stream" }));
    const sent: any = await telegram(env, "sendDocument", form);
    const fileId = sent.document?.file_id;
    if (!fileId) return json({ error: "Telegram لم يرجع معرّف الملف" }, 502);
    const next: UserRecord = {
      ...auth.user,
      fileId,
      fileSize: Number(sent.document.file_size || bytes.byteLength),
      messageId: Number(sent.message_id),
      backedUpAt: new Date().toISOString()
    };
    await env.BACKUPS.put(`user:${auth.email}`, JSON.stringify(next));
    if (auth.user.messageId) {
      try {
        await telegram(env, "deleteMessage", new URLSearchParams({
          chat_id: String(auth.user.chatId),
          message_id: String(auth.user.messageId)
        }));
      } catch (_error) { /* Keep the new backup even if Telegram cannot delete the previous message. */ }
    }
    return json({ ok: true, size: next.fileSize, backedUpAt: next.backedUpAt });
  }

  if (request.method === "GET" && url.pathname === "/api/restore") {
    const auth = await authorizedUser(request, env);
    if (!auth) return json({ error: "غير مصرح" }, 401);
    if (!auth.user.fileId) return json({ error: "ما في نسخة تيليجرام حتى الآن" }, 404);
    if ((auth.user.fileSize || 0) > MAX_RESTORABLE_BYTES) return json({ error: "النسخة أكبر من حد الاستعادة 20 MB" }, 413);
    const file: any = await telegram(env, "getFile", new URLSearchParams({ file_id: auth.user.fileId }));
    const response = await fetch(`https://api.telegram.org/file/bot${env.TELEGRAM_BOT_TOKEN}/${file.file_path}`);
    if (!response.ok) return json({ error: "تعذر تنزيل النسخة من Telegram" }, 502);
    return new Response(response.body, {
      headers: {
        "content-type": "application/octet-stream",
        "content-length": String(auth.user.fileSize || 0),
        "cache-control": "no-store"
      }
    });
  }

  return json({ error: "Not found" }, 404);
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    try {
      return await route(request, env);
    } catch (_error) {
      return json({ error: "حدث خطأ أثناء الاتصال بخدمة النسخ الاحتياطي" }, 500);
    }
  }
};
