export const CORRIDOR_COUNTRIES = [
  { countryCode: "IN", countryName: "India", currency: "inr", currencyName: "Indian Rupee", supportsUpi: true },
  { countryCode: "US", countryName: "United States", currency: "usd", currencyName: "US Dollar", supportsUpi: false },
  { countryCode: "SG", countryName: "Singapore", currency: "sgd", currencyName: "Singapore Dollar", supportsUpi: true },
  { countryCode: "GB", countryName: "United Kingdom", currency: "gbp", currencyName: "British Pound", supportsUpi: false },
  { countryCode: "EU", countryName: "Eurozone", currency: "eur", currencyName: "Euro", supportsUpi: false },
  { countryCode: "JP", countryName: "Japan", currency: "jpy", currencyName: "Japanese Yen", supportsUpi: false },
  { countryCode: "AU", countryName: "Australia", currency: "aud", currencyName: "Australian Dollar", supportsUpi: false },
  { countryCode: "CA", countryName: "Canada", currency: "cad", currencyName: "Canadian Dollar", supportsUpi: false },
];

export const CURRENCY_OPTIONS = CORRIDOR_COUNTRIES.map((c) => ({
  code: c.currency,
  label: `${c.currency.toUpperCase()} — ${c.currencyName}`,
  countryCode: c.countryCode,
  countryName: c.countryName,
}));

export function findCountryByCode(code) {
  const upper = (code || "").toUpperCase();
  return CORRIDOR_COUNTRIES.find((c) => c.countryCode === upper) || CORRIDOR_COUNTRIES[0];
}

export function countryForCurrency(currency) {
  const code = (currency || "").toLowerCase();
  return CORRIDOR_COUNTRIES.find((c) => c.currency === code)?.countryName || "United States";
}

export function supportsUpiInCountry(countryCodeOrName) {
  const clean = (countryCodeOrName || "").trim().toLowerCase();
  return clean === "in" || clean === "india" || clean === "sg" || clean === "singapore";
}

export function corridorLabel(corridorType) {
  switch (corridorType) {
    case "INDIA_DOMESTIC_UPI":
      return "India → India (UPI)";
    case "INDIA_TO_INTERNATIONAL":
      return "India → International";
    case "INTERNATIONAL_TO_INDIA":
      return "International → India";
    default:
      return corridorType || "Transfer";
  }
}

export function isZeroDecimalCurrency(currency) {
  return (currency || "").toLowerCase() === "jpy";
}

export function formatMinorAmount(amountMinor, currency) {
  if (amountMinor === null || amountMinor === undefined) {
    return "—";
  }
  const code = (currency || "usd").toUpperCase();
  const divisor = isZeroDecimalCurrency(code) ? 1 : 100;
  const major = Number(amountMinor) / divisor;
  try {
    return new Intl.NumberFormat(code === "INR" ? "en-IN" : "en-US", {
      style: "currency",
      currency: code,
      minimumFractionDigits: isZeroDecimalCurrency(code) ? 0 : 2,
      maximumFractionDigits: isZeroDecimalCurrency(code) ? 0 : 2,
    }).format(major);
  } catch {
    return `${major.toFixed(isZeroDecimalCurrency(code) ? 0 : 2)} ${code}`;
  }
}

export function minorToMajorInput(amountMinor, currency) {
  if (amountMinor === null || amountMinor === undefined) {
    return "";
  }
  if (isZeroDecimalCurrency(currency)) {
    return String(Math.round(Number(amountMinor)));
  }
  return (Number(amountMinor) / 100).toFixed(2);
}

export function majorToMinorUnits(majorStr, currency) {
  const clean = String(majorStr ?? "").replace(/,/g, "").trim();
  if (!/^\d+(\.\d+)?$/.test(clean)) {
    return null;
  }
  const zeroDec = isZeroDecimalCurrency(currency);
  const [whole, frac = ""] = clean.split(".");
  if (zeroDec && frac.length > 0 && Number(frac) !== 0) {
    return null;
  }
  if (!zeroDec && frac.length > 2) {
    return null;
  }
  const factor = zeroDec ? 1 : 100;
  const paddedFrac = zeroDec ? "" : frac.padEnd(2, "0");
  const minor = zeroDec ? Number(whole) : Number(whole) * factor + Number(paddedFrac || "0");
  return Number.isSafeInteger(minor) && minor > 0 ? minor : null;
}

export function formatRate(fxRate, sourceCurrency, targetCurrency) {
  if (!fxRate || !sourceCurrency || !targetCurrency) {
    return "—";
  }
  const num = Number(fxRate);
  const formatted = Number.isFinite(num) ? num.toFixed(4) : String(fxRate);
  return `1 ${sourceCurrency.toUpperCase()} = ${formatted} ${targetCurrency.toUpperCase()}`;
}

export function formatTimestamp(isoString) {
  if (!isoString) {
    return "—";
  }
  const date = new Date(isoString);
  if (Number.isNaN(date.getTime())) {
    return "—";
  }
  return date.toLocaleString(undefined, {
    month: "short",
    day: "numeric",
    hour: "2-digit",
    minute: "2-digit",
  });
}

export function getCountdownState(expiresAtIso, nowMs) {
  if (!expiresAtIso) {
    return { expired: false, label: "15:00" };
  }
  const remainingMs = new Date(expiresAtIso).getTime() - nowMs;
  if (remainingMs <= 0) {
    return { expired: true, label: "Expired" };
  }
  const totalSec = Math.ceil(remainingMs / 1000);
  const mins = Math.floor(totalSec / 60);
  const secs = totalSec % 60;
  return {
    expired: false,
    label: `${String(mins).padStart(2, "0")}:${String(secs).padStart(2, "0")}`,
  };
}

export function statusMeta(status) {
  switch (status) {
    case "AWAITING_PAYMENT":
      return { label: "Awaiting authorization", tone: "warn" };
    case "PAYMENT_PROCESSING":
      return { label: "Confirming payment", tone: "info" };
    case "FUNDS_COLLECTED":
      return { label: "Funds collected", tone: "info" };
    case "PAYOUT_COMPLETED":
      return { label: "Completed", tone: "success" };
    case "PARTIALLY_REFUNDED":
      return { label: "Partially refunded", tone: "warn" };
    case "REFUNDED":
      return { label: "Refunded", tone: "neutral" };
    case "EXPIRED":
      return { label: "Quote expired", tone: "danger" };
    case "CANCELLED":
      return { label: "Cancelled", tone: "neutral" };
    default:
      return { label: status || "Unknown", tone: "neutral" };
  }
}
