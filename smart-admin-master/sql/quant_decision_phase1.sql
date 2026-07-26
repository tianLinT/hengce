-- 衡策量化：持仓、个股决策与回测（一期增量）
-- MySQL 8.x / smart_admin_v3
-- 本文件可单独执行，也可重复执行；不会重复创建菜单、权限或帮助文档。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_position` (
  `position_id` bigint NOT NULL AUTO_INCREMENT COMMENT '持仓ID',
  `employee_id` bigint NOT NULL COMMENT '所属员工',
  `security_id` bigint NOT NULL COMMENT '股票、ETF或基金标的ID',
  `quantity` decimal(20,4) NOT NULL COMMENT '持仓数量/份额',
  `available_quantity` decimal(20,4) NOT NULL DEFAULT 0 COMMENT '可卖数量/份额',
  `cost_price` decimal(18,6) NOT NULL COMMENT '持仓成本价',
  `position_amount` decimal(20,2) NOT NULL COMMENT '投入本金，可手工录入',
  `first_buy_date` date DEFAULT NULL COMMENT '首次买入日期',
  `remark` varchar(255) DEFAULT NULL,
  `deleted_flag` tinyint(1) NOT NULL DEFAULT 0,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`position_id`),
  KEY `idx_quant_position_owner_security` (`employee_id`, `security_id`, `deleted_flag`),
  KEY `idx_quant_position_security` (`security_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化系统当前持仓';

CREATE TABLE IF NOT EXISTS `t_quant_portfolio_setting` (
  `setting_id` bigint NOT NULL AUTO_INCREMENT COMMENT '账户设置ID',
  `employee_id` bigint NOT NULL COMMENT '所属员工',
  `total_capital` decimal(20,2) NOT NULL DEFAULT 100000 COMMENT '账户总资金',
  `max_total_position_pct` decimal(7,2) NOT NULL DEFAULT 70 COMMENT '总仓位上限百分比',
  `max_single_position_pct` decimal(7,2) NOT NULL DEFAULT 10 COMMENT '单只仓位上限百分比',
  `risk_budget_pct` decimal(7,2) NOT NULL DEFAULT 1.00 COMMENT '单笔风险预算占账户资金百分比',
  `risk_profile` varchar(20) NOT NULL DEFAULT 'BALANCED' COMMENT 'CONSERVATIVE/BALANCED/AGGRESSIVE',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`setting_id`),
  UNIQUE KEY `uk_quant_portfolio_setting_employee` (`employee_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化账户与风控设置';

INSERT INTO `t_menu` (`menu_id`, `menu_name`, `menu_type`, `parent_id`, `sort`, `path`, `component`, `perms_type`, `api_perms`, `web_perms`, `icon`, `context_menu_id`, `frame_flag`, `frame_url`, `cache_flag`, `visible_flag`, `disabled_flag`, `deleted_flag`, `create_user_id`, `create_time`, `update_user_id`, `update_time`) VALUES
(3006, '个股决策', 2, 3000, 1, '/quant/decision', '/business/quant/decision/index.vue', 1, NULL, NULL, 'DashboardOutlined', NULL, 0, NULL, 1, 1, 0, 0, 1, NOW(), 1, NOW()),
(3020, '查询持仓决策', 3, 3006, 1, NULL, NULL, 1, 'quant:decision:query', 'quant:decision:query', NULL, 3006, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3021, '维护持仓设置', 3, 3006, 2, NULL, NULL, 1, 'quant:decision:update', 'quant:decision:update', NULL, 3006, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3022, '执行分析回测', 3, 3006, 3, NULL, NULL, 1, 'quant:decision:analyze', 'quant:decision:analyze', NULL, 3006, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW())
ON DUPLICATE KEY UPDATE `menu_name` = VALUES(`menu_name`), `parent_id` = VALUES(`parent_id`), `sort` = VALUES(`sort`), `path` = VALUES(`path`), `component` = VALUES(`component`), `api_perms` = VALUES(`api_perms`), `web_perms` = VALUES(`web_perms`), `icon` = VALUES(`icon`), `context_menu_id` = VALUES(`context_menu_id`), `visible_flag` = VALUES(`visible_flag`), `disabled_flag` = VALUES(`disabled_flag`), `deleted_flag` = VALUES(`deleted_flag`), `update_time` = NOW();

INSERT INTO `t_role_menu` (`role_id`, `menu_id`, `update_time`, `create_time`)
SELECT 1, m.menu_id, NOW(), NOW()
FROM `t_menu` m
WHERE m.menu_id IN (3006, 3020, 3021, 3022)
  AND NOT EXISTS (
    SELECT 1 FROM `t_role_menu` rm WHERE rm.role_id = 1 AND rm.menu_id = m.menu_id
  );

INSERT INTO `t_help_doc` (`help_doc_id`, `help_doc_catalog_id`, `title`, `content_text`, `content_html`, `attachment`, `sort`, `page_view_count`, `user_view_count`, `author`, `update_time`, `create_time`) VALUES
(30006, 3000, '持仓录入、个股决策与回测',
 '录入股票或基金的数量、可用数量、成本、持仓金额和首次买入日期；配置账户资金与仓位上限；生成买入、加仓、持有、减仓、卖出或观望建议，并查看历史回测。',
 '<h2>持仓与个股决策</h2><h3>1. 账户设置</h3><p>先填写账户总资金、总仓位上限、单只标的仓位上限和风险偏好。建议仓位均按账户总资金计算。</p><h3>2. 录入现有持仓</h3><p>单击“录入持仓”，搜索股票、ETF或基金，填写持仓数量、可用数量、成本价、持仓金额、首次买入日期和备注。持仓金额不填时，系统按数量乘成本价计算。同一账户同一标的只保留一条当前持仓，可通过编辑更新。</p><h3>3. 决策分析</h3><p>选择标的并单击“分析”。系统以趋势、动量、量价、波动风险和走势稳定性五项合计100分，并结合是否持仓、当前盈亏和仓位上限，给出可以买入、可以加仓、继续持有、建议减仓、建议卖出或暂时观望。页面同时展示参考买入区间、ATR止损、两档目标价和建议仓位。</p><h3>4. 历史回测</h3><p>选择日期、初始资金和交易成本后执行。信号只使用前一交易日数据，并在下一交易日开盘成交，结果包含收益率、基准收益、最大回撤、胜率、交易记录和资金曲线。</p><h3>名词说明</h3><ul><li><strong>持仓金额：</strong>买入所投入的本金，不等于当前市值。</li><li><strong>可用数量：</strong>当前可卖的数量；A股当日买入通常下一交易日才可卖。</li><li><strong>ATR：</strong>平均真实波幅，用于衡量近期波动并计算止损和目标价。</li><li><strong>最大回撤：</strong>资金曲线从历史高点到后续低点的最大跌幅。</li><li><strong>基准收益：</strong>同期买入并持有该标的的收益。</li></ul><p><strong>风险提示：</strong>结果是基于历史量价的规则化研究，不含突发公告、政策与流动性影响，不构成投资建议，系统不会自动下单。</p>',
 '', 7, 0, 0, '衡策量化', NOW(), NOW())
ON DUPLICATE KEY UPDATE `help_doc_catalog_id` = VALUES(`help_doc_catalog_id`), `title` = VALUES(`title`), `content_text` = VALUES(`content_text`), `content_html` = VALUES(`content_html`), `sort` = VALUES(`sort`), `author` = VALUES(`author`), `update_time` = NOW();

INSERT INTO `t_help_doc_relation` (`relation_id`, `relation_name`, `help_doc_id`, `create_time`, `update_time`) VALUES
(3006, '个股决策', 30006, NOW(), NOW())
ON DUPLICATE KEY UPDATE `relation_name` = VALUES(`relation_name`), `help_doc_id` = VALUES(`help_doc_id`), `update_time` = NOW();
