const crypto = require("crypto");
const express = require("express");
const admin = require("firebase-admin");

if (!admin.apps.length) {
  admin.initializeApp();
}

const app = express();
app.use(express.json({ limit: "8kb" }));

const PORT = Number(process.env.PORT || 8080);
const BULKSMSBD_API_KEY = (process.env.BULKSMSBD_API_KEY || "").trim();
const BULKSMSBD_SENDER_ID = (process.env.BULKSMSBD_SENDER_ID || "").trim();
const OTP_HMAC_SECRET = (process.env.OTP_HMAC_SECRET || "").trim();

const OTP_TTL_MS = 5 * 60 * 1000;
const RESEND_COOLDOWN_MS = 60 * 1000;
const MAX_VERIFY_ATTEMPTS = 5;
const HOURLY_SEND_LIMIT = 5;

// Replace with Firestore/Redis if running multiple server instances.
const otpStore = new Map();
const sendHistory = new Map();

function normalizeBdPhone(raw) {
  const digits = String(raw || "").replace(/[^\d]/g, "");
  if (/^01[3-9]\d{8}$/.test(digits)) return `88${digits}`;
  if (/^8801[3-9]\d{8}$/.test(digits)) return digits;
  return null;
}

function hashOtp(phone, code) {
  return crypto
    .createHmac("sha256", OTP_HMAC_SECRET)
    .update(`${phone}:${code}`)
    .digest();
}

function hasServerConfig() {
  return Boolean(BULKSMSBD_API_KEY && BULKSMSBD_SENDER_ID && OTP_HMAC_SECRET.length >= 16);
}

app.get("/health", (_req, res) => {
  res.json({ ok: true });
});

app.post("/send-otp", async (req, res) => {
  if (!hasServerConfig()) {
    return res.status(503).json({ error: "OTP server is not configured" });
  }

  const phone = normalizeBdPhone(req.body?.phone);
  if (!phone) {
    return res.status(400).json({ error: "সঠিক বাংলাদেশি মোবাইল নাম্বার দিন" });
  }

  const now = Date.now();
  const existing = otpStore.get(phone);
  if (existing && now - existing.lastSentAt < RESEND_COOLDOWN_MS) {
    const waitSeconds = Math.ceil((RESEND_COOLDOWN_MS - (now - existing.lastSentAt)) / 1000);
    return res.status(429).json({ error: `${waitSeconds} সেকেন্ড পর আবার চেষ্টা করুন` });
  }

  const recent = (sendHistory.get(phone) || []).filter((ts) => now - ts < 60 * 60 * 1000);
  if (recent.length >= HOURLY_SEND_LIMIT) {
    return res.status(429).json({ error: "অনেকবার চেষ্টা হয়েছে। কিছুক্ষণ পর আবার চেষ্টা করুন" });
  }

  const otpCode = String(crypto.randomInt(100000, 1000000));
  const message = `Your Mamun login OTP code is ${otpCode}. Valid for 5 minutes. Do not share.`;

  const params = new URLSearchParams({
    api_key: BULKSMSBD_API_KEY,
    type: "text",
    number: phone,
    senderid: BULKSMSBD_SENDER_ID,
    message,
  });

  const bulkSmsErrorMap = {
    1001: "ভুল মোবাইল নাম্বার দেওয়া হয়েছে।",
    1002: "BulkSMSBD Sender ID ভুল বা নিষ্ক্রিয় আছে।",
    1003: "প্রয়োজনীয় তথ্য (API key/Sender ID) সঠিক নয়।",
    1006: "BulkSMSBD অ্যাকাউন্টের মেয়াদ শেষ হয়েছে।",
    1007: "BulkSMSBD ব্যালেন্স শেষ হয়ে গেছে।",
    1011: "BulkSMSBD API কী সঠিক নয় (নতুন কী সেট করুন)।",
    1014: "BulkSMSBD Sender Type পাওয়া যায়নি।",
    1015: "BulkSMSBD Sender ID ভ্যালিড নয়।",
    1031: "BulkSMSBD অ্যাকাউন্ট এখনো ভেরিফাই করা হয়নি।",
    1032: "BulkSMSBD প্যানেলে IP Whitelist চালু আছে — Render থেকে পাঠাতে IP restriction বন্ধ করুন।",
  };

  try {
    const response = await fetch(`https://bulksmsbd.net/api/smsapi?${params.toString()}`, {
      method: "GET",
      signal: AbortSignal.timeout(10000),
    });

    const bodyText = await response.text();
    let ok = response.ok;
    let responseCode = null;
    let gatewayMsg = "";
    try {
      const parsed = JSON.parse(bodyText);
      if (parsed.response_code !== undefined) {
        responseCode = Number(parsed.response_code);
        ok = responseCode === 202;
      }
      if (typeof parsed.error_message === "string") {
        gatewayMsg = parsed.error_message.slice(0, 120);
      }
    } catch {
      // Fall back to HTTP status if gateway returns plain text
    }

    if (!ok) {
      console.error("BulkSMSBD send failed", {
        httpStatus: response.status,
        responseCode,
        gatewayMsg,
      });
      const mapped = responseCode !== null ? bulkSmsErrorMap[responseCode] : null;
      const clientError = mapped
        ? `${mapped} (Code: ${responseCode})`
        : responseCode !== null
          ? `SMS পাঠানো যায়নি (BulkSMSBD Code: ${responseCode})।`
          : "SMS পাঠানো যায়নি। আবার চেষ্টা করুন।";
      return res.status(502).json({ error: clientError });
    }

    otpStore.set(phone, {
      hash: hashOtp(phone, otpCode),
      expiresAt: now + OTP_TTL_MS,
      attempts: 0,
      lastSentAt: now,
    });
    recent.push(now);
    sendHistory.set(phone, recent);

    return res.json({ sent: true, expiresInSeconds: OTP_TTL_MS / 1000 });
  } catch (err) {
    console.error("BulkSMSBD request error", err?.message || err);
    return res.status(502).json({ error: "SMS সার্ভারে সংযোগ পাওয়া যায়নি" });
  }
});

app.post("/verify-otp", async (req, res) => {
  if (!hasServerConfig()) {
    return res.status(503).json({ error: "OTP server is not configured" });
  }

  const phone = normalizeBdPhone(req.body?.phone);
  const code = String(req.body?.code || "").trim();
  if (!phone || !/^\d{6}$/.test(code)) {
    return res.status(400).json({ error: "সঠিক নাম্বার ও ৬ সংখ্যার OTP দিন" });
  }

  const entry = otpStore.get(phone);
  if (!entry) {
    return res.status(400).json({ error: "OTP পাওয়া যায়নি। নতুন কোড পাঠান" });
  }

  if (Date.now() > entry.expiresAt) {
    otpStore.delete(phone);
    return res.status(400).json({ error: "OTP-এর মেয়াদ শেষ হয়েছে" });
  }

  if (entry.attempts >= MAX_VERIFY_ATTEMPTS) {
    otpStore.delete(phone);
    return res.status(429).json({ error: "অনেকবার ভুল OTP দেওয়া হয়েছে। নতুন কোড পাঠান" });
  }

  const candidateHash = hashOtp(phone, code);
  const matches =
    candidateHash.length === entry.hash.length &&
    crypto.timingSafeEqual(candidateHash, entry.hash);

  if (!matches) {
    entry.attempts += 1;
    otpStore.set(phone, entry);
    return res.status(400).json({ error: "ভুল OTP কোড" });
  }

  // Single-use OTP: remove before minting custom token
  otpStore.delete(phone);

  try {
    const uid = `phone_${phone}`;
    const customToken = await admin.auth().createCustomToken(uid, {
      phoneNumber: `+${phone}`,
    });
    return res.json({ customToken, uid, phoneNumber: `+${phone}` });
  } catch (err) {
    console.error("Failed creating Firebase custom token", err?.message || err);
    return res.status(500).json({ error: "লগইন টোকেন তৈরি করা যায়নি" });
  }
});

app.listen(PORT, () => {
  console.log(`Mamun OTP backend listening on port ${PORT}`);
});
