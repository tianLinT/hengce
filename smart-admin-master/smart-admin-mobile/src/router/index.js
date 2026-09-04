import { createRouter, createWebHashHistory } from 'vue-router';
import { TOKEN_KEY } from '@/lib/http';

const routes = [
  { path: '/login', component: () => import('@/views/LoginView.vue'), meta: { public: true, title: '登录' } },
  { path: '/register', component: () => import('@/views/RegisterView.vue'), meta: { public: true, title: '申请注册' } },
  {
    path: '/',
    component: () => import('@/layouts/MobileLayout.vue'),
    children: [
      { path: '', redirect: '/home' },
      { path: 'home', component: () => import('@/views/HomeView.vue'), meta: { title: '工作台', root: true } },
      { path: 'watchlist', component: () => import('@/views/WatchlistView.vue'), meta: { title: '我的自选', root: true } },
      { path: 'decision', component: () => import('@/views/DecisionView.vue'), meta: { title: '个股研判', root: true, accent: true } },
      { path: 'analysis', component: () => import('@/views/AnalysisView.vue'), meta: { title: '行情分析', root: true, accent: true } },
      { path: 'news', component: () => import('@/views/NewsView.vue'), meta: { title: '资讯与大事件' } },
      { path: 'market-heat', component: () => import('@/views/MarketInsightView.vue'), meta: { title: '市场热度', description: '人气、热搜和市场活跃度', insightView: 'heat' } },
      { path: 'market-flow', component: () => import('@/views/MarketInsightView.vue'), meta: { title: '资金流向', description: '个股、行业与概念资金动向', insightView: 'flow' } },
      { path: 'market-changes', component: () => import('@/views/MarketInsightView.vue'), meta: { title: '盘中异动', description: '个股与板块实时异动', insightView: 'changes' } },
      { path: 'limit-review', component: () => import('@/views/MarketInsightView.vue'), meta: { title: '涨停复盘', description: '涨停、强势、炸板与跌停股池', insightView: 'limit' } },
      { path: 'news-flash', component: () => import('@/views/NewsFlashView.vue'), meta: { title: '财经快讯' } },
      { path: 'company-research', component: () => import('@/views/CompanyResearchView.vue'), meta: { title: '个股研究' } },
      { path: 'more', component: () => import('@/views/MoreView.vue'), meta: { title: '更多功能', root: true } },
      { path: 'securities', component: () => import('@/views/SecuritiesView.vue'), meta: { title: '标的中心' } },
      { path: 'candidates', component: () => import('@/views/CandidatesView.vue'), meta: { title: '量化候选池' } },
      { path: 'paper', component: () => import('@/views/PaperView.vue'), meta: { title: '模拟盘' } },
      { path: 'strategies', component: () => import('@/views/StrategiesView.vue'), meta: { title: '策略与因子' } },
      { path: 'signals', component: () => import('@/views/SignalsView.vue'), meta: { title: '信号中心' } },
      { path: 'intraday-replay', component: () => import('@/views/IntradayReplayView.vue'), meta: { title: '分钟回放' } },
      { path: 'monitor', component: () => import('@/views/MonitorView.vue'), meta: { title: '运行监控' } },
      { path: 'validation', component: () => import('@/views/ValidationView.vue'), meta: { title: '小资金验证' } },
      { path: 'notifications', component: () => import('@/views/NotificationView.vue'), meta: { title: '持仓提醒' } },
    ],
  },
  { path: '/:pathMatch(.*)*', redirect: '/home' },
];

const router = createRouter({ history: createWebHashHistory(), routes, scrollBehavior: () => ({ top: 0 }) });

router.beforeEach((to) => {
  document.title = `${to.meta.title || '衡策量化'} · 衡策量化`;
  const token = localStorage.getItem(TOKEN_KEY);
  if (!to.meta.public && !token) return '/login';
  if (to.path === '/login' && token) return '/home';
  return true;
});

export default router;
