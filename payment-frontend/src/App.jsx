import { useCallback, useEffect, useState } from "react";
import "./App.css";
import { listUserProfiles, loadDemoProfiles } from "./api/paymentApi";
import ProfilePage from "./pages/ProfilePage";
import SendMoneyWizardPage from "./pages/SendMoneyWizardPage";
import TrackTransferPage from "./pages/TrackTransferPage";
import OperationsPage from "./pages/OperationsPage";

const ACTIVE_USER_KEY = "wiseflow_active_user_id";
const ACTIVE_USER_SNAPSHOT_KEY = "wiseflow_active_user_snapshot";

function readCachedActiveUser() {
  try {
    const raw = localStorage.getItem(ACTIVE_USER_SNAPSHOT_KEY);
    return raw ? JSON.parse(raw) : null;
  } catch {
    return null;
  }
}

function writeCachedActiveUser(user) {
  try {
    if (user) {
      localStorage.setItem(ACTIVE_USER_KEY, user.id);
      localStorage.setItem(ACTIVE_USER_SNAPSHOT_KEY, JSON.stringify(user));
    } else {
      localStorage.removeItem(ACTIVE_USER_KEY);
      localStorage.removeItem(ACTIVE_USER_SNAPSHOT_KEY);
    }
  } catch {
    // Ignore storage quota issues
  }
}

function parseLocation() {
  if (typeof window === "undefined") {
    return { view: "send", trackId: "", verifyOnLoad: false, payOnLoad: false };
  }
  const params = new URLSearchParams(window.location.search);
  const trackId = params.get("track") || "";
  const verifyOnLoad = params.get("verify") === "1";
  const payOnLoad = params.get("pay") === "1";
  const viewParam = params.get("view");

  if (trackId) {
    return { view: "track", trackId, verifyOnLoad, payOnLoad };
  }
  if (viewParam === "ops") {
    return { view: "ops", trackId: "", verifyOnLoad: false, payOnLoad: false };
  }
  if (viewParam === "track") {
    return { view: "track", trackId: "", verifyOnLoad: false, payOnLoad: false };
  }
  if (viewParam === "profile") {
    return { view: "profile", trackId: "", verifyOnLoad: false, payOnLoad: false };
  }
  return { view: "send", trackId: "", verifyOnLoad: false, payOnLoad: false };
}

export default function App() {
  const [route, setRoute] = useState(parseLocation);
  const [profiles, setProfiles] = useState([]);
  const [activeUser, setActiveUser] = useState(readCachedActiveUser);
  const [profilesLoaded, setProfilesLoaded] = useState(false);

  const syncProfiles = useCallback(async (preferredUser = null) => {
    try {
      const list = await listUserProfiles();
      setProfiles(list);

      let chosen = preferredUser;
      if (!chosen) {
        const storedId = localStorage.getItem(ACTIVE_USER_KEY);
        chosen = list.find((u) => u.id === storedId) || null;
      }
      writeCachedActiveUser(chosen);
      setActiveUser(chosen);
    } catch {
      // Keep cached activeUser if backend is momentarily unavailable during refresh
    } finally {
      setProfilesLoaded(true);
    }
  }, []);

  useEffect(() => {
    syncProfiles();
  }, [syncProfiles]);

  useEffect(() => {
    const onPopState = () => setRoute(parseLocation());
    window.addEventListener("popstate", onPopState);
    return () => window.removeEventListener("popstate", onPopState);
  }, []);

  function navigate(nextView, trackId = "", payOnLoad = false) {
    let url = "/";
    if (nextView === "profile") {
      url = "/?view=profile";
    } else if (nextView === "ops") {
      url = "/?view=ops";
    } else if (nextView === "track") {
      url = trackId
        ? `/?track=${encodeURIComponent(trackId)}${payOnLoad ? "&pay=1" : ""}`
        : "/?view=track";
    }
    window.history.pushState({}, "", url);
    setRoute({ view: nextView, trackId, verifyOnLoad: false, payOnLoad });
  }

  function handleSelectUser(user) {
    setActiveUser(user);
    writeCachedActiveUser(user);
  }

  async function handleProfilesChanged(preferredUser) {
    await syncProfiles(preferredUser);
  }

  async function handleSwitchToCorridorUser(targetCountryCode) {
    const matchInList = profiles.find((u) =>
      targetCountryCode === "IN" ? u.countryCode === "IN" : u.countryCode !== "IN"
    );
    if (matchInList) {
      handleSelectUser(matchInList);
      return;
    }
    try {
      const updated = await loadDemoProfiles();
      setProfiles(updated);
      const picked = updated.find((u) =>
        targetCountryCode === "IN" ? u.countryCode === "IN" : u.countryCode !== "IN"
      );
      if (picked) {
        handleSelectUser(picked);
        return;
      }
    } catch {
      // Fall back to Profile creation screen
    }
    navigate("profile");
  }

  const effectiveView =
    route.view === "send" && profilesLoaded && !activeUser ? "profile" : route.view;

  return (
    <div className="app-frame">
      <header className="wise-topbar no-print">
        <div className="topbar-inner">
          <button type="button" className="brand-btn" onClick={() => navigate("send")}>
            <span className="brand-mark">W</span>
            <span className="brand-name">WiseFlow</span>
            <span className="brand-tag">UPI &amp; Cross-Border Gateway</span>
          </button>

          <nav className="topbar-nav" aria-label="Main navigation">
            <button
              type="button"
              className={`nav-pill ${effectiveView === "profile" ? "active" : ""}`}
              onClick={() => navigate("profile")}
            >
              My Profile {activeUser ? `(${activeUser.countryCode})` : ""}
            </button>
            <button
              type="button"
              className={`nav-pill ${effectiveView === "send" ? "active" : ""}`}
              onClick={() => navigate(activeUser ? "send" : "profile")}
            >
              Send &amp; Receive
            </button>
            <button
              type="button"
              className={`nav-pill ${effectiveView === "track" ? "active" : ""}`}
              onClick={() => navigate("track", route.trackId)}
            >
              Track Transfer
            </button>
            <button
              type="button"
              className={`nav-pill ${effectiveView === "ops" ? "active" : ""}`}
              onClick={() => navigate("ops")}
            >
              Operations &amp; Ledger
            </button>
          </nav>
        </div>
      </header>

      <main className="main-container">
        {effectiveView === "profile" && (
          <ProfilePage
            activeUser={activeUser}
            profiles={profiles}
            onSelectUser={(user) => {
              handleSelectUser(user);
              navigate("send");
            }}
            onProfilesChanged={async (saved) => {
              await handleProfilesChanged(saved);
              if (saved) {
                navigate("send");
              }
            }}
            onContinueToGateway={() => navigate("send")}
          />
        )}

        {effectiveView === "send" && activeUser && (
          <SendMoneyWizardPage
            key={activeUser.id}
            activeUser={activeUser}
            onOpenProfile={() => navigate("profile")}
            onOpenTracker={(id) => navigate("track", id)}
            onSwitchToCorridorUser={handleSwitchToCorridorUser}
          />
        )}

        {effectiveView === "track" && (
          <TrackTransferPage
            transferId={route.trackId}
            shouldVerifyOnLoad={route.verifyOnLoad}
            shouldOpenPayOnLoad={route.payOnLoad}
            onSelectTransferId={(id) => navigate("track", id)}
            onStartNew={() => navigate(activeUser ? "send" : "profile")}
          />
        )}

        {effectiveView === "ops" && (
          <OperationsPage onOpenTracker={(id, openPay = false) => navigate("track", id, openPay)} />
        )}
      </main>
    </div>
  );
}
