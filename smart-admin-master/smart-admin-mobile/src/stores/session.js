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
    },
  },
});
