<template>
  <div class="mobile-stage">
    <div class="mobile-app">
      <header class="app-header" :class="{ 'app-header--accent': route.meta.accent }">
        <button v-if="!route.meta.root" class="icon-button header-back" aria-label="返回" @click="router.back()">
          <LeftOutlined />
        </button>
        <img v-else src="/logo.svg" alt="衡策量化" class="header-logo" />
        <div class="header-context">
          <strong>{{ route.meta.title }}</strong>
          <span>{{ marketStatus }}</span>
        </div>
        <button class="icon-button" aria-label="刷新当前页面" @click="refreshPage"><ReloadOutlined /></button>
      </header>

      <main class="app-content">
        <NotificationBindingBanner v-if="route.path !== '/notifications'" />
        <router-view :key="refreshKey" />
      </main>

      <nav class="bottom-nav" aria-label="主要导航">
        <router-link v-for="item in navItems" :key="item.path" :to="item.path" :class="{ active: activeNav === item.path }">
          <component :is="item.icon" />
          <span>{{ item.label }}</span>
        </router-link>
      </nav>
    </div>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { AppstoreOutlined, CompassOutlined, HomeOutlined, LeftOutlined, LineChartOutlined, ReloadOutlined, StarOutlined } from '@ant-design/icons-vue';
import NotificationBindingBanner from '@/components/NotificationBindingBanner.vue';

const route = useRoute();
const router = useRouter();
const refreshKey = ref(0);
const navItems = [
  { path: '/home', label: '首页', icon: HomeOutlined },
  { path: '/watchlist', label: '自选', icon: StarOutlined },
  { path: '/decision', label: '研判', icon: CompassOutlined },
  { path: '/analysis', label: '行情', icon: LineChartOutlined },
  { path: '/more', label: '更多', icon: AppstoreOutlined },
];
const activeNav = computed(() => navItems.find((item) => route.path.startsWith(item.path))?.path || '/more');
const marketStatus = computed(() => {
  const now = new Date();
  const minutes = now.getHours() * 60 + now.getMinutes();
  const weekday = now.getDay();
  const open = weekday > 0 && weekday < 6 && ((minutes >= 570 && minutes < 690) || (minutes >= 780 && minutes < 900));
  return open ? 'A股交易中' : '非交易时段';
});
function refreshPage() { refreshKey.value += 1; }
</script>
