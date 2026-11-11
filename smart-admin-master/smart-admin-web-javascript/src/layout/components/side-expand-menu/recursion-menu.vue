<!--
  * 递归菜单
  * 
  * @Author:    1024创新实验室-主任：卓大 
  * @Date:      2022-09-06 20:29:12 
  * @Wechat:    zhuda1024 
  * @Email:     lab1024@163.com 
  * @Copyright  1024创新实验室 （ https://1024lab.net ），Since 2012 
-->
<template>
  <div class="recursion-container" v-show="topMenu.children && topMenu.children.length > 0">
    <!-- 顶部顶级菜单名称 -->
    <div class="top-menu">
      <span class="ant-menu">{{ topMenu.menuName }}</span>
    </div>
    <!-- 次级菜单展示 -->
    <a-menu :selectedKeys="selectedKeys" :openKeys="openKeys" :items="menuItems" mode="inline" @click="handleMenuClick" />
  </div>
</template>
<script setup>
  import { computed, getCurrentInstance, h, ref } from 'vue';
  import { HOME_PAGE_NAME } from '/@/constants/system/home-const';
  import { router } from '/@/router';
  import menuEmitter from './side-expand-menu-mitt';
  import { useUserStore } from '/@/store/modules/system/user';

  // 选中的顶级菜单
  let topMenu = ref({});
  const antIcons = getCurrentInstance()?.appContext.config.globalProperties.$antIcons || {};
  const menuMap = computed(() => {
    const result = new Map();
    const collect = (items = []) => items.forEach((item) => {
      result.set(String(item.menuId), item);
      collect(item.children || []);
    });
    collect(topMenu.value.children || []);
    return result;
  });
  const menuItems = computed(() => buildLeafItems(topMenu.value.children || []));

  function toMenuItem(item, label = item.menuName) {
    const iconComponent = antIcons[item.icon];
    return {
      key: item.menuId.toString(),
      label,
      disabled: Boolean(item.disabledFlag),
      icon: iconComponent ? () => h(iconComponent) : undefined,
    };
  }

  function buildLeafItems(items = [], parentLabels = []) {
    return items
      .filter((item) => item.visibleFlag)
      .flatMap((item) => {
        const children = (item.children || []).filter((child) => child.visibleFlag);
        if (children.length) {
          return buildLeafItems(children, [...parentLabels, item.menuName]);
        }
        const label = parentLabels.length ? `${parentLabels.join(' / ')} / ${item.menuName}` : item.menuName;
        return [toMenuItem(item, label)];
      });
  }
  menuEmitter.on('selectTopMenu', onSelectTopMenu);

  // 监听选中顶级菜单事件
  function onSelectTopMenu(selectedTopMenu) {
    topMenu.value = selectedTopMenu;
    if (selectedTopMenu.children && selectedTopMenu.children.length > 0) {
      openKeys.value = selectedTopMenu.children.map((item) => item.menuId).map((e) => e.toString());
    } else {
      openKeys.value = [];
    }
    selectedKeys.value = [];
  }

  //展开的菜单
  const selectedKeys = ref([]);
  const openKeys = ref([]);

  function updateSelectKeyAndOpenKey(parentList, currentSelectKey) {
    if (!parentList) {
      return;
    }
    //获取需要展开的menu key集合
    openKeys.value = parentList.map((item) => item.name);
    selectedKeys.value = [currentSelectKey];
  }

  // 页面跳转
  function turnToPage(route) {
    if (!route?.path || (!route.frameFlag && !route.component)) {
      return;
    }
    useUserStore().deleteKeepAliveIncludes(route.menuId.toString());
    router.push({ name: route.menuId.toString() });
  }

  function handleMenuClick({ key }) {
    turnToPage(menuMap.value.get(String(key)));
  }

  function goHome() {
    router.push({ name: HOME_PAGE_NAME });
  }

  defineExpose({ updateSelectKeyAndOpenKey });
</script>
<style scoped lang="less">
  .recursion-container {
    height: 100%;
    background: #ffffff;
  }

  .top-menu {
    overflow: hidden;
    display: flex;
    align-items: center;
    justify-content: center;
    height: @header-user-height;
    font-size: 16px;
    color: #515a6e;
    border-bottom: 1px solid #f3f3f3;
    border-right: 1px solid #f3f3f3;
  }
</style>
