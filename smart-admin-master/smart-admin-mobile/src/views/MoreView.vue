<template>
  <div class="page-stack">
    <div class="page-intro"><h1>功能中心</h1><p>看盘、资讯、量化研究和验证运行</p></div>
    <PageSection v-for="group in groups" :key="group.title" :title="group.title" :description="group.note">
      <div class="action-grid"><button v-for="item in group.items" :key="item.path" class="action-link" @click="$router.push(item.path)"><span class="action-link-icon"><component :is="item.icon" /></span><span><strong>{{ item.title }}</strong><small>{{ item.note }}</small></span><RightOutlined /></button></div>
    </PageSection>
    <a-button danger block @click="logout"><LogoutOutlined />退出登录</a-button>
  </div>
</template>

<script setup>
import { useRouter } from 'vue-router';
import {
  BarChartOutlined, BellOutlined, DatabaseOutlined, ExperimentOutlined, FileSearchOutlined,
  FieldTimeOutlined, FireOutlined, FundOutlined, LineChartOutlined, LogoutOutlined, MonitorOutlined,
  NotificationOutlined, ReadOutlined, RightOutlined, RiseOutlined,
  SafetyCertificateOutlined, SettingOutlined, ThunderboltOutlined,
} from '@ant-design/icons-vue';
import PageSection from '@/components/PageSection.vue';
import { authApi } from '@/api';
import { useSessionStore } from '@/stores/session';

const router = useRouter();
const session = useSessionStore();
const groups = [
  {
    title: '实时看盘', note: '盘中观察与收盘复盘',
    items: [
      { title: '市场热度', note: '人气榜、热搜和活跃度', path: '/market-heat', icon: FireOutlined },
      { title: '资金流向', note: '个股、行业和概念资金', path: '/market-flow', icon: LineChartOutlined },
      { title: '盘中异动', note: '个股与板块异动', path: '/market-changes', icon: ThunderboltOutlined },
      { title: '涨停复盘', note: '涨停、强势和炸板股池', path: '/limit-review', icon: RiseOutlined },
    ],
  },
  {
    title: '资讯研究', note: '新闻、主题与公司资料',
    items: [
      { title: '财经快讯', note: '六类来源实时资讯', path: '/news-flash', icon: NotificationOutlined },
      { title: '资讯与大事件', note: '行业、新闻和标的穿透', path: '/news', icon: ReadOutlined },
      { title: '个股研究', note: '资料、财务、预测和研报', path: '/company-research', icon: FileSearchOutlined },
      { title: '标的中心', note: '日K和数据质量', path: '/securities', icon: DatabaseOutlined },
    ],
  },
  {
    title: '量化研究', note: '从候选到信号',
    items: [
      { title: '量化候选池', note: '多条件研究扫描', path: '/candidates', icon: ExperimentOutlined },
      { title: '策略与因子', note: '版本、权重与阈值', path: '/strategies', icon: SettingOutlined },
      { title: '信号中心', note: '查询历史信号', path: '/signals', icon: BarChartOutlined },
    ],
  },
  {
    title: '验证与运行', note: '策略上线前后闭环',
    items: [
      { title: '模拟盘', note: '次日计划与撮合', path: '/paper', icon: FundOutlined },
      { title: '分钟回放', note: '验证盘中信号和成本', path: '/intraday-replay', icon: FieldTimeOutlined },
      { title: '小资金验证', note: '实盘对照台账', path: '/validation', icon: SafetyCertificateOutlined },
      { title: '运行监控', note: '风险门禁与告警', path: '/monitor', icon: MonitorOutlined },
      { title: '持仓提醒', note: '微信接收研究与风险提示', path: '/notifications', icon: BellOutlined },
    ],
  },
];
async function logout() {
  try { await authApi.logout(); } catch {}
  session.clear();
  router.replace('/login');
}
</script>
