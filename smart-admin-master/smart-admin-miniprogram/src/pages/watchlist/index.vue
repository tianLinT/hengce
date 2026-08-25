<template>
  <view class="page stack">
    <scroll-view scroll-x class="chips"><text v-for="group in groups" :key="group.groupId" class="chip" :class="{active:group.groupId===activeId}" @tap="selectGroup(group.groupId)">{{ group.groupName }} {{ group.itemCount || 0 }}</text><text class="chip" @tap="groupVisible=true">＋ 分组</text></scroll-view>
    <view class="toolbar"><button class="security-search" @tap="picker?.open()">搜索股票或基金加入自选</button><button class="refresh" :loading="loading" @tap="loadQuotes(true)">刷新</button></view>
    <view class="notice">盘中行情用于研究提醒，正式判断以收盘日K和个人风险承受能力综合确认</view>
    <view v-if="quotes.length" class="stack"><view v-for="item in quotes" :key="item.itemId" class="card quote-card"><view class="quote-head"><view class="row-main"><text class="name">{{ item.securityName }}</text><text class="muted">{{ item.symbol }}</text></view><view class="value"><text :class="gainClass(item.changePct)">{{ price(item.lastPrice) }}</text><text class="muted" :class="gainClass(item.changePct)">{{ signedPercent(item.changePct) }}</text></view></view><view class="levels"><text>今开 <text class="level-value">{{ price(item.openPrice) }}</text></text><text>最高 <text class="level-value">{{ price(item.highPrice) }}</text></text><text>最低 <text class="level-value">{{ price(item.lowPrice) }}</text></text><text>成交额 <text class="level-value">{{ amount(item.amount) }}</text></text></view><view class="quote-foot"><view><text class="status" :class="trendClass(item.trendStatus)">{{ displayTrendStatus(item.trendStatus) }}</text><text class="advice">{{ trendAdvice(item.trendStatus) }}</text></view><view class="actions"><text @tap="kline?.open(item)">分时</text><text class="down" @tap="remove(item)">删除</text></view></view></view></view>
    <view v-else-if="!loading" class="empty">当前分组没有自选标的</view>
    <view v-if="loading && !quotes.length" class="empty">正在加载自选行情...</view>
  </view>
  <SecurityPicker ref="picker" @choose="add" />
  <KlinePanel ref="kline" />
  <view v-if="groupVisible" class="overlay" @tap.self="groupVisible=false"><view class="sheet"><view class="sheet-head"><text>新建自选分组</text><text @tap="groupVisible=false">关闭</text></view><view class="form-item"><text class="form-label">分组名称</text><input v-model.trim="groupName" class="input" maxlength="60" /></view><button class="primary-button" @tap="saveGroup">保存分组</button></view></view>
</template>

<script setup>
import { nextTick, ref } from 'vue'; import { onHide, onShow } from '@dcloudio/uni-app';
import SecurityPicker from '@/components/SecurityPicker.vue'; import KlinePanel from '@/components/KlinePanel.vue'; import { quantApi } from '@/api'; import { requireAuth } from '@/lib/session'; import { safeRun } from '@/lib/runtime-guard'; import { amount, gainClass, price, signedPercent } from '@/utils/format';
const groups=ref([]),activeId=ref(),quotes=ref([]),loading=ref(false),picker=ref(),kline=ref(),groupVisible=ref(false),groupName=ref('');let timer;
async function loadGroups(){const r=await quantApi.groups();groups.value=r.data||[];if(!groups.value.some(i=>i.groupId===activeId.value))activeId.value=groups.value[0]?.groupId;}
async function loadQuotes(force=false){if(!activeId.value)return;loading.value=true;try{const nextQuotes=(await quantApi.watchQuotes(activeId.value,force)).data||[];if(nextQuotes.length||!quotes.value.length)quotes.value=nextQuotes;}finally{loading.value=false;schedule();}}
async function selectGroup(id){await safeRun(async()=>{activeId.value=id;quotes.value=[];await loadQuotes();},'切换自选分组失败');}
async function add(item){await safeRun(async()=>{if(!activeId.value)return uni.showToast({title:'请先新建自选分组',icon:'none'});await quantApi.addWatch({groupId:activeId.value,securityId:item.securityId});uni.showToast({title:'已加入自选',icon:'success'});await loadGroups();await loadQuotes(true);},'添加自选失败');}
function remove(item){uni.showModal({title:'移出自选',content:`确认移出${item.securityName}？`,success:(r)=>{if(r.confirm)safeRun(async()=>{await quantApi.deleteWatch(item.itemId);await loadGroups();await loadQuotes();},'移出自选失败');}});}
async function saveGroup(){await safeRun(async()=>{if(!groupName.value)return uni.showToast({title:'请输入分组名称',icon:'none'});await quantApi.saveGroup({groupName:groupName.value,sort:groups.value.length+1});groupVisible.value=false;groupName.value='';await loadGroups();await loadQuotes();},'保存分组失败');}
function schedule(){clearTimeout(timer);timer=setTimeout(()=>safeRun(()=>loadQuotes(true),'刷新自选行情失败'),quotes.value.length<=10?30000:60000);}function trendClass(v){return v==='趋势持有'?'green':v==='高风险'?'red':v==='减仓观察'||v==='降低风险观察'?'orange':'';}function trendAdvice(v){return({高风险:'高风险，建议人工复核并降低风险暴露',减仓观察:'偏弱观察，关注MA60支撑',降低风险观察:'偏弱观察，关注MA60支撑',趋势持有:'趋势观察，关注MA26'}[v]||'数据不足，暂时观望');}function displayTrendStatus(v){return({减仓观察:'降低风险观察',加仓观察:'增强观察',买入观察:'关注观察',卖出观察:'退出观察'}[v]||v||'等待计算');}
onShow(()=>safeRun(async()=>{if(!requireAuth())return;await loadGroups();await loadQuotes();await nextTick();kline.value?.restoreLast?.();},'自选页加载失败'));onHide(()=>clearTimeout(timer));
</script>

<style scoped>
.security-search{flex:1;height:76rpx;margin:0;border:1rpx solid #dfe3e7;background:#fff;color:#858d96;font-size:24rpx;line-height:76rpx;text-align:left}.refresh{width:126rpx;height:76rpx;margin:0;background:#fff;border:1rpx solid #dfe3e7;font-size:24rpx;line-height:76rpx}.notice{padding:18rpx 20rpx;border:1rpx solid #b9d9ef;border-radius:8rpx;background:#edf8ff;color:#397594;font-size:22rpx}.quote-head{padding:22rpx;display:flex;justify-content:space-between}.levels{padding:18rpx 22rpx;background:#fafbfc;border-top:1rpx solid #edf0f2;border-bottom:1rpx solid #edf0f2;display:grid;grid-template-columns:repeat(2,1fr);gap:12rpx}.levels text{display:flex;justify-content:space-between;color:#7c858e;font-size:21rpx}.level-value{color:#343a41}.quote-foot{padding:16rpx 20rpx;display:flex;align-items:center;justify-content:space-between;gap:12rpx}.quote-foot>view{display:flex;align-items:center;gap:12rpx}.advice{max-width:260rpx;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;color:#69727b;font-size:21rpx}.actions{flex:none}.actions text{padding:12rpx;color:#b42330;font-size:23rpx}
</style>
