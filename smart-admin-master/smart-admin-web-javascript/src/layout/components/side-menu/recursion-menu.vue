<!--
  * 传统菜单-递归菜单
  * 
  * @Author:    1024创新实验室-主任：卓大 
  * @Date:      2022-09-06 20:29:12 
  * @Wechat:    zhuda1024 
  * @Email:     lab1024@163.com 
  * @Copyright  1024创新实验室 （ https://1024lab.net ），Since 2012 
-->
<template>
  <a-menu
    v-model:openKeys="openKeys"
    v-model:selectedKeys="selectedKeys"
    class="smart-menu"
    mode="inline"
    :theme="theme"
    :inlineCollapsed="collapsed"
  >
    <template v-for="item in menuItems" :key="item.menuId">
      <a-menu-item v-if="!item.flatChildren.length" :key="item.menuId" :disabled="Boolean(item.disabledFlag)" @click="turnToPage(item)">
        <template v-if="antIcons[item.icon]" #icon><component :is="antIcons[item.icon]" /></template>
        {{ item.menuName }}
      </a-menu-item>
      <a-sub-menu v-else :key="item.menuId" :disabled="Boolean(item.disabledFlag)">
        <template v-if="antIcons[item.icon]" #icon><component :is="antIcons[item.icon]" /></template>
        <template #title>{{ item.menuName }}</template>
        <a-menu-item
          v-for="leaf in item.flatChildren"
          :key="leaf.menuId"
          :disabled="Boolean(leaf.disabledFlag)"
          @click="turnToPage(leaf)"
        >
          <template v-if="antIcons[leaf.icon]" #icon><component :is="antIcons[leaf.icon]" /></template>
          {{ leaf.displayName }}
        </a-menu-item>
      </a-sub-menu>
    </template>
  </a-menu>
</template>
<script setup>
  import { computed, getCurrentInstance, ref, watch } from 'vue';
  import { useRoute } from 'vue-router';
  import { router } from '/@/router/index';
  import { useAppConfigStore } from '/@/store/modules/system/app-config';
  import { useUserStore } from '/@/store/modules/system/user';

  const theme = computed(() => useAppConfigStore().$state.sideMenuTheme);

  const props = defineProps({
    collapsed: {
      type: Boolean,
      default: false,
    },
  });

  const menuTree = computed(() => useUserStore().getMenuTree || []);
  const antIcons = getCurrentInstance()?.appContext.config.globalProperties.$antIcons || {};
  // 保留一级目录，只把更深层目录折叠进叶子标题，避免递归 SubMenu 丢失上下文。
  const menuItems = computed(() => menuTree.value
    .filter((item) => item.visibleFlag)
    .map((item) => ({ ...item, flatChildren: buildLeafItems(item.children || []) })));

  function buildLeafItems(items = [], parentLabels = []) {
    return items
      .filter((item) => item.visibleFlag)
      .flatMap((item) => {
        const children = (item.children || []).filter((child) => child.visibleFlag);
        if (children.length) {
          return buildLeafItems(children, [...parentLabels, item.menuName]);
        }
        const label = parentLabels.length ? `${parentLabels.join(' / ')} / ${item.menuName}` : item.menuName;
        return [{ ...item, displayName: label }];
      });
  }

  //展开的菜单
  let currentRoute = useRoute();
  const selectedKeys = ref([]);
  const openKeys = ref([]);

  // 页面跳转
  function turnToPage(menu) {
    if (!menu?.path || (!menu.frameFlag && !menu.component)) {
      return;
    }
    useUserStore().deleteKeepAliveIncludes(menu.menuId.toString());
    router.push({ path: menu.path });
  }

  /**
   * SmartAdmin中 router的name 就是 后端存储menu的id
   * 所以此处可以直接监听路由，根据路由更新菜单的选中和展开
   */
  function updateOpenKeysAndSelectKeys() {
    // 更新选中
    selectedKeys.value = [Number(currentRoute.name)];

    /**
     * 更新展开（1、获取新展开的menu key集合；2、保留原有的openkeys，然后把新展开的与之合并）
     */
    //获取需要展开的menu key集合
    let menuParentIdListMap = useUserStore().getMenuParentIdListMap;
    let parentList = menuParentIdListMap.get(currentRoute.name) || [];

    // 如果是折叠菜单的话，则不需要设置openkey
    if(!props.collapsed){
      // 使用lodash的union函数，进行 去重合并两个数组
      let needOpenKeys = parentList.map((item) => item.name).map(Number);
      openKeys.value = [...new Set([...openKeys.value, ...needOpenKeys])];
    }
  }

  watch(
    currentRoute,
    () => {
      updateOpenKeysAndSelectKeys();
    },
    {
      immediate: true,
    }
  );

  defineExpose({
    updateOpenKeysAndSelectKeys,
  });
</script>

<style lang="less" scoped>
  .smart-menu {
    position: relative;
  }
</style>
