const isLocalHost =
  typeof window !== "undefined" &&
  (window.location.hostname === "localhost" || window.location.hostname === "127.0.0.1");

export const API_BASE_URL =
  import.meta.env.VITE_API_BASE_URL ||
  (isLocalHost ? "http://localhost:8080" : "https://stripe-payment-gateway-ra8x.onrender.com");

export const STRIPE_PUBLISHABLE_KEY =
  import.meta.env.VITE_STRIPE_PUBLISHABLE_KEY ||
  "pk_test_51U9fkuLK2yNUCpqZqKaovqvqSC6P3mTv1gjpVhYkQ13Xi3F58UCr2dKaSiVkactfGwOcfz0BcfYi0Bzj4cep3Rkw00LofThk1i";

async function requestJson(path, options = {}) {
  const { headers: customHeaders, ...restOptions } = options;
  const response = await fetch(`${API_BASE_URL}${path}`, {
    ...restOptions,
    headers: {
      "Content-Type": "application/json",
      ...(customHeaders || {}),
    },
  });

  const text = await response.text();
  let data = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = { message: text };
    }
  }

  if (!response.ok) {
    const err = new Error(data?.message || `Request failed (${response.status})`);
    err.status = response.status;
    err.code = data?.code;
    throw err;
  }

  return data;
}

// --- User Profile, Bank & UPI Onboarding APIs ---

export function registerUserProfile(payload) {
  return requestJson("/api/users", {
    method: "POST",
    body: JSON.stringify(payload),
  });
}

export function listUserProfiles() {
  return requestJson("/api/users");
}

export function getUserProfile(userId) {
  return requestJson(`/api/users/${encodeURIComponent(userId)}`);
}

export function lookupUserDirectory(query) {
  return requestJson(`/api/users/lookup?query=${encodeURIComponent(query)}`);
}

export function loadDemoProfiles() {
  return requestJson("/api/users/demo", { method: "POST" });
}

// --- FX & Transfer Gateway APIs ---

export function getHealth() {
  return requestJson("/api/health");
}

export function getCorridors() {
  return requestJson("/api/fx/corridors");
}

export function getFxQuote({ source, target, sendAmount, receiveAmount }) {
  const params = new URLSearchParams({ source, target });
  if (sendAmount !== undefined && sendAmount !== null && sendAmount !== "") {
    params.set("sendAmount", String(sendAmount));
  } else if (receiveAmount !== undefined && receiveAmount !== null && receiveAmount !== "") {
    params.set("receiveAmount", String(receiveAmount));
  }
  return requestJson(`/api/fx/quote?${params.toString()}`);
}

export function createTransfer(payload, idempotencyKey) {
  return requestJson("/api/transfers", {
    method: "POST",
    headers: { "Idempotency-Key": idempotencyKey },
    body: JSON.stringify(payload),
  });
}

export function payTransferWithUpi(transferId, upiPin) {
  return requestJson(`/api/transfers/${encodeURIComponent(transferId)}/pay-upi`, {
    method: "POST",
    body: JSON.stringify({ upiPin }),
  });
}

export function getPublicTransfer(transferId) {
  return requestJson(`/api/transfers/${encodeURIComponent(transferId)}`);
}

export function refreshTransferQuote(transferId) {
  return requestJson(`/api/transfers/${encodeURIComponent(transferId)}/refresh-quote`, {
    method: "POST",
  });
}

export function startTransferPayment(transferId) {
  return requestJson(`/api/transfers/${encodeURIComponent(transferId)}/pay`, {
    method: "POST",
  });
}

export function verifyTransfer(transferId) {
  return requestJson(`/api/transfers/${encodeURIComponent(transferId)}/verify`, {
    method: "POST",
  });
}

export function cancelTransfer(transferId) {
  return requestJson(`/api/transfers/${encodeURIComponent(transferId)}/cancel`, {
    method: "POST",
  });
}

// --- Operations, Refunds & Webhook Audit APIs ---

export function getDashboard() {
  return requestJson("/api/dashboard");
}

export function getTransferDetails(transferId) {
  return requestJson(`/api/dashboard/transfers/${encodeURIComponent(transferId)}`);
}

export function refundTransfer(transferId, { amountMinor, reason }) {
  return requestJson(`/api/dashboard/transfers/${encodeURIComponent(transferId)}/refund`, {
    method: "POST",
    body: JSON.stringify({ amountMinor, reason }),
  });
}

export function syncTransfer(transferId) {
  return requestJson(`/api/dashboard/transfers/${encodeURIComponent(transferId)}/sync`, {
    method: "POST",
  });
}

export async function testForgedWebhookSignature() {
  const sampleBody = JSON.stringify({
    id: `evt_forged_${Date.now()}`,
    type: "payment_intent.succeeded",
  });
  const response = await fetch(`${API_BASE_URL}/api/webhooks/stripe`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "Stripe-Signature": "t=1700000000,v1=forged_invalid_signature_demo",
    },
    body: sampleBody,
  });
  const data = await response.json().catch(() => ({}));
  return { status: response.status, ...data };
}
