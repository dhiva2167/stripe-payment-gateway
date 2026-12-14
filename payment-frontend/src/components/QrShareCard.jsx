import { useEffect, useState } from "react";
import QRCode from "qrcode";

export default function QrShareCard({ transferId }) {
  const [qrDataUrl, setQrDataUrl] = useState("");
  const [copied, setCopied] = useState(false);

  const trackingUrl =
    typeof window !== "undefined"
      ? `${window.location.origin}/?track=${encodeURIComponent(transferId)}`
      : `/?track=${encodeURIComponent(transferId)}`;

  useEffect(() => {
    let cancelled = false;
    QRCode.toDataURL(trackingUrl, {
      width: 176,
      margin: 2,
      color: { dark: "#163300", light: "#FFFFFF" },
    })
      .then((url) => {
        if (!cancelled) {
          setQrDataUrl(url);
        }
      })
      .catch(() => {
        if (!cancelled) {
          setQrDataUrl("");
        }
      });
    return () => {
      cancelled = true;
    };
  }, [trackingUrl]);

  async function handleCopy() {
    try {
      await navigator.clipboard.writeText(trackingUrl);
      setCopied(true);
      setTimeout(() => setCopied(false), 1800);
    } catch {
      setCopied(false);
    }
  }

  return (
    <div className="qr-share-card no-print">
      <div className="qr-box">
        {qrDataUrl ? (
          <img src={qrDataUrl} alt={`QR code for tracking transfer ${transferId}`} />
        ) : (
          <span className="muted-copy">Generating QR...</span>
        )}
      </div>
      <div className="qr-actions">
        <h4>Share live transfer status</h4>
        <p className="muted-copy">
          Recipient can scan or open this link to track conversion and payout status.
        </p>
        <div className="share-url mono">{trackingUrl}</div>
        <div className="btn-row">
          <button type="button" className="btn-wise-secondary" onClick={handleCopy}>
            {copied ? "Copied link" : "Copy link"}
          </button>
          {qrDataUrl && (
            <a
              className="btn-wise-secondary"
              href={qrDataUrl}
              download={`wiseflow-${transferId}.png`}
            >
              Download QR
            </a>
          )}
        </div>
      </div>
    </div>
  );
}
