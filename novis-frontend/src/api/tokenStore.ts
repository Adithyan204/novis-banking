// Login tokens are kept per browser tab (sessionStorage), not shared across tabs (localStorage).
// So two tabs can be signed in as two different users without mixing their data, and the
// login is cleared when the tab is closed, which is the safer default for a banking app.

const ACCESS = 'accessToken';
const REFRESH = 'refreshToken';

// One-time cleanup: older versions stored tokens in localStorage, shared by every tab.
try {
  localStorage.removeItem(ACCESS);
  localStorage.removeItem(REFRESH);
} catch {
  /* storage unavailable */
}

const read = (key: string): string | null => {
  try {
    return sessionStorage.getItem(key);
  } catch {
    return null;
  }
};

export const tokenStore = {
  getAccess: () => read(ACCESS),
  getRefresh: () => read(REFRESH),
  set(access: string, refresh: string) {
    try {
      sessionStorage.setItem(ACCESS, access);
      sessionStorage.setItem(REFRESH, refresh);
    } catch {
      /* storage unavailable */
    }
  },
  clear() {
    try {
      sessionStorage.removeItem(ACCESS);
      sessionStorage.removeItem(REFRESH);
    } catch {
      /* storage unavailable */
    }
  },
};
