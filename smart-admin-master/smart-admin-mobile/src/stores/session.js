import { defineStore } from 'pinia';
import { TOKEN_KEY, USER_KEY } from '@/lib/http';

export const useSessionStore = defineStore('mobile-session', {
  state: () => ({
    token: localStorage.getItem(TOKEN_KEY) || '',
    user: JSON.parse(localStorage.getItem(USER_KEY) || '{}'),
  }),
  getters: {
    displayName: (state) => state.user.actualName || state.user.loginName || '用户',
  },
  actions: {
    setLogin(data) {
      this.token = data.token || '';
      this.user = data || {};
      localStorage.setItem(TOKEN_KEY, this.token);
      localStorage.setItem(USER_KEY, JSON.stringify(this.user));
    },
    clear() {
      this.token = '';
      this.user = {};
      localStorage.removeItem(TOKEN_KEY);
      localStorage.removeItem(USER_KEY);
      try {
        ['hengce-mobile-home-cache-v1:', 'hengce-mobile-watchlist-cache-v1:'].forEach((prefix) => {
          for (let index = sessionStorage.length - 1; index >= 0; index -= 1) {
            const key = sessionStorage.key(index);
            if (key?.startsWith(prefix)) sessionStorage.removeItem(key);
          }
        });
      } catch (e) {
        // Ignore storage restrictions; the authentication state is still cleared.
      }
    },
  },
});
