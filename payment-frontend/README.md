# WiseFlow — Frontend (`payment-frontend`)

Account-first React UI combining PhonePe/GPay-style UPI onboarding & PIN authorization with Wise-style cross-border transparency:

- `src/pages/ProfilePage.jsx` — Account, Residency, KYC, Bank Account, UPI ID + PIN setup & switcher
- `src/pages/SendMoneyWizardPage.jsx` — Corridor -> Receiver -> Amount & FX -> UPI PIN / Stripe Card flow
- `src/pages/TrackTransferPage.jsx` — Live 4-stage progress tracker, printable receipt & QR share card
- `src/pages/OperationsPage.jsx` — Double-entry ledger, `@Version` lock inspector, refunds & webhook log
