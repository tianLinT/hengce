<template>
  <div class="page-stack">
    <div class="page-intro"><h1>量化功能</h1><p>研究、验证、执行和监控模块集中入口</p></div>
    <PageSection v-for="group in groups" :key="group.title" :title="group.title" :description="group.note">
      <div class="action-grid"><button v-for="item in group.items" :key="item.path" class="action-link" @click="$router.push(item.path)"><span class="action-link-icon"><component :is="item.icon" /></span><span><strong>{{ item.title }}</strong><small>{{ item.note }}</small></span><RightOutlined /></button></div>
    </PageSection>
    <a-button danger block @click="logout"><LogoutOutlined />退出登录</a-button>
  </div>
</template>

<script setup>
import { useRouter } from 'vue-router'; import { BarChartOutlined, DatabaseOutlined, ExperimentOutlined, FundOutlined, LogoutOutlined, MonitorOutlined, NotificationOutlined, RightOutlined, SafetyCertificateOutlined, SettingOutlined } from '@ant-design/icons-vue'; import PageSection from '@/components/PageSection.vue'; import { authApi } from '@/api'; import { useSessionStore } from '@/stores/session';
const router=useRouter(),session=useSessionStore(); const groups=[{title:'研究与决策',note:'从数据到信号',items:[{title:'资讯与大事件',note:'行业、新闻与标的穿透',path:'/news',icon:NotificationOutlined},{title:'标的中心',note:'日K和数据质量',path:'/securities',icon:DatabaseOutlined},{title:'量化候选池',note:'多条件扫描',path:'/candidates',icon:ExperimentOutlined},{title:'策略与因子',note:'版本、权重与阈值',path:'/strategies',icon:SettingOutlined},{title:'信号中心',note:'查询历史信号',path:'/signals',icon:BarChartOutlined}]},{title:'验证与运行',note:'策略上线前后闭环',items:[{title:'模拟盘',note:'次日计划与撮合',path:'/paper',icon:FundOutlined},{title:'小资金验证',note:'实盘对照台账',path:'/validation',icon:SafetyCertificateOutlined},{title:'运行监控',note:'风险门禁与告警',path:'/monitor',icon:MonitorOutlined}]}];
async function logout(){try{await authApi.logout();}catch{}session.clear();router.replace('/login');}
</script>
