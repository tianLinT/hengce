# PushPlus多用户持仓提醒接入与使用说明

## 1. 功能目标

系统按登录用户隔离现有持仓，每5分钟复用盘中分时决策体系。满足条件时推送试探加仓、加仓、减仓、退出和止损风险预警，不扫描全市场、不连接券商、不自动下单。

HOLD、WAIT、行情过期和数据不足默认不推送。每条通知记录所属用户、接收关系、决策、价格、建议数量、发送状态和PushPlus返回结果。

完整绑定流程如下：

```text
用户登录系统
  -> 生成该用户专属的一次性PushPlus好友二维码
  -> 用户微信扫码并成为管理员的PushPlus好友
  -> PushPlus回调一次性随机邀请码和好友令牌
  -> 系统自动识别对应用户并保存绑定
  -> 系统自动发送测试消息
  -> 测试成功后启用该用户的持仓提醒
```

PC端、移动网页和微信小程序均支持该流程，同时保留手工好友令牌绑定作为兜底。

## 2. 多用户发送原理

- 管理员本人：recipient_type=OWNER，发送时不传to，消息直接发给管理员Token对应的微信。
- 普通用户：recipient_type=FRIEND，发送时通过该用户的好友令牌to定向投递。
- 一名系统用户只能有一个有效接收关系，不会把多名用户的持仓合并发送。
- 管理员Token、PushPlus secretKey、AccessKey和回调密钥只保存在后端。
- 好友令牌明文只保存在接收关系表，前端、接口和邀请审计只展示脱敏值。

好友关系属于管理员的PushPlus账号。普通用户的好友推送必须使用这个管理员账号的用户Token，不能切换到另一个没有相同好友关系的备用账号Token。

## 3. 扫码绑定安全机制

PushPlus新增好友回调没有提供官方签名，因此系统采用两层校验：

1. callback-secret：配置在PushPlus回调URL和后端YAML中，用于拒绝未知来源请求。
2. invite-code：每次生成32字节安全随机数，一人一码、一次有效、默认30分钟过期、扫码后立即失效。

系统不使用“好友列表前后差异”推断用户，多个用户同时扫码也不会串绑。重复回调会按已绑定结果幂等返回，不会重复创建绑定或重复测试。回调审计内容会移除好友令牌。

## 4. PushPlus后台配置

### 4.1 开启开放接口

在PushPlus开发设置中完成以下配置：

1. 开启开放接口。
2. 生成secretKey，建议至少32位随机字符。
3. 将服务器公网出口IP加入安全IP列表。
4. 使用管理员的“用户Token”，不要使用消息Token。

AccessKey由后端集中获取和缓存，按PushPlus返回的expiresIn提前刷新。不要让其他脚本重复获取同一账号的AccessKey，否则旧AccessKey会失效。

### 4.2 配置新增好友回调

PushPlus功能设置中的回调地址填写：

```text
https://你的域名/api/quant/notification/pushplus/callback/friend?secret=你的callback-secret
```

当前服务器Nginx使用/api/转发到后端，所以线上地址必须保留/api。回调地址应使用公网可访问的HTTPS域名；内网地址、127.0.0.1和仅本机可访问地址无法接收PushPlus回调。

callback-secret建议使用至少32位随机字符，不要与PushPlus secretKey、登录密码或数据库密码相同。不要把完整回调URL发到公开群、截图或工单中。

## 5. 后端YAML配置

dev和prod使用相同字段，实际值只填写在要运行的环境配置中：

```yaml
quant:
  notification:
    pushplus:
      enabled: true
      endpoint: https://www.pushplus.plus/send
      mode: AUTO
      member-token: 管理员PushPlus用户Token
      free-token: ""
      owner-employee-id: 1
      channel: wechat
      template: html

      open-api-enabled: true
      secret-key: PushPlus开发设置中的secretKey
      access-key-endpoint: https://www.pushplus.plus/api/common/openApi/getAccessKey
      friend-qr-code-endpoint: https://www.pushplus.plus/api/open/friend/getQrCode
      friend-qr-code-app-id: ""
      friend-invite-seconds: 1800
      friend-invite-scan-count: 1
      access-key-refresh-ahead-seconds: 300
      callback-secret: 与回调URL中secret完全相同的随机值
```

owner-employee-id必须是管理员在t_employee中的真实employee_id。该用户自动建立OWNER接收关系，不生成好友二维码。

配置未完成时保持open-api-enabled=false。此时三端扫码按钮不可用，但手工好友令牌绑定仍可使用。

## 6. 数据库升级

在本地和线上目标数据库执行：

```text
sql/quant_pushplus_position_notification_upgrade.sql
```

脚本兼容MySQL 5.7和8.0，主要内容包括：

- t_quant_pushplus_recipient_binding：多用户接收关系。
- t_quant_pushplus_friend_invite：一次性二维码、过期和回调审计。
- t_quant_push_notification：通知审计、去重和重试。
- PC端“消息提醒”管理员菜单和“我的提醒”用户菜单。
- 默认管理员角色1及普通用户角色59菜单分配。
- 每5分钟执行的持仓提醒任务。

如果线上已执行过旧版本脚本，可以再次执行本文件。CREATE TABLE IF NOT EXISTS、菜单主键更新和角色菜单存在判断不会重复创建业务数据。

执行后重新部署后端和三端前端，并重启后端。非默认普通用户角色需要在角色管理中分配“我的提醒”菜单。

## 7. 三端操作

### 7.1 PC端

- 普通用户：投研与量化 -> 我的提醒。
- 管理员全用户管理：投研与量化 -> 消息提醒。

普通用户点击“生成微信二维码”，扫码后页面每3秒自动刷新。绑定成功后系统自动发送测试消息；测试成功显示“提醒已启用”。未收到测试消息时点击“发送测试并启用”。

管理员全用户管理页继续支持手工录入、测试、启停和删除普通用户的好友令牌。

### 7.2 移动网页

进入“更多 -> 验证与运行 -> 持仓提醒”，操作与PC端一致。二维码待扫码期间页面自动刷新绑定状态。

### 7.3 微信小程序

进入“更多 -> 验证与运行 -> 持仓提醒”。生产版小程序除业务API域名外，还需要在微信公众平台配置二维码图片域名：

```text
https://mp.weixin.qq.com
```

将其加入downloadFile合法域名。开发者工具勾选“不校验合法域名”只对本地调试有效，体验版和正式版仍以微信后台合法域名配置为准。

### 7.4 手工绑定兜底

扫码功能尚未配置或临时不可用时：

1. 管理员在PushPlus好友列表找到对应用户。
2. 复制“好友令牌”，不要复制管理员Token。
3. 用户在“持仓提醒”页面点击“手工绑定”。
4. 填写好友名称和好友令牌。
5. 点击“测试并启用”，确认微信收到测试消息。

## 8. 状态说明

- PENDING：二维码有效，等待扫码。
- BOUND：回调已完成，好友令牌已绑定。
- EXPIRED：二维码已过期，需要重新生成。
- CANCELLED：用户生成新二维码或主动取消了旧二维码。
- FAILED：PushPlus开放接口或回调数据异常，页面展示脱敏后的原因。
- 已绑定，待测试：好友令牌已保存但尚未验证，不进入定时扫描。
- 已验证，当前暂停：测试成功但用户关闭了提醒。
- 已绑定并启用：进入交易时段的定时持仓扫描。

## 9. 去重、限频与重试

- 只在A股交易日9:30-11:30、13:00-15:00扫描。
- 同一持仓同一信号默认30分钟去重。
- 每只标的默认每天最多5条，每个用户默认每天最多50条。
- 会员本地上限2000条/日，免费本地上限200条/日。
- 失败最多尝试3次，默认间隔10分钟。
- 超过决策validUntil的失败消息标记为EXPIRED，不补发旧建议。
- 重试前重新检查绑定；停用、删除或未验证时停止重试。

## 10. 线上检查

查看绑定状态：

```sql
SELECT binding_id, employee_id, recipient_type, friend_name,
       enabled_flag, verified_flag, last_test_status, last_test_time
FROM t_quant_pushplus_recipient_binding
ORDER BY binding_id;
```

查看二维码邀请状态，不查询好友令牌明文：

```sql
SELECT invite_id, employee_id, invite_status, expire_time,
       pushplus_friend_id, friend_name, bound_binding_id,
       failure_reason, create_time, bound_time
FROM t_quant_pushplus_friend_invite
ORDER BY invite_id DESC
LIMIT 50;
```

查看最近推送：

```sql
SELECT notification_id, employee_id, recipient_type, recipient_mask,
       event_type, channel_profile, status, provider_code,
       provider_message, sent_time
FROM t_quant_push_notification
ORDER BY notification_id DESC
LIMIT 50;
```

查看定时任务：

```sql
SELECT job_id, job_name, trigger_value, enabled_flag
FROM t_smart_job
WHERE job_class='net.lab1024.sa.admin.module.business.quant.notification.job.QuantPositionNotificationJob';
```

Docker后端日志：

```bash
cd /opt/hengce-quant/deploy
docker compose logs -f --tail=200 backend
```

日志中只应出现错误类型和脱敏业务说明，不应出现管理员Token、secretKey、AccessKey、callback-secret或好友令牌明文。

## 11. 上线顺序

1. 执行数据库升级SQL。
2. 在PushPlus开启开放接口，配置secretKey和服务器安全IP。
3. 在prod/application.yaml配置开放接口与callback-secret。
4. 部署后端并确认健康检查通过。
5. 在PushPlus保存HTTPS回调地址。
6. 部署PC端和移动网页。
7. 构建并上传微信小程序，同时配置API和二维码图片合法域名。
8. 使用一个普通测试账号生成二维码并扫码。
9. 确认页面变为已启用、微信收到测试消息、数据库邀请状态为BOUND。
10. 用测试持仓执行一次手动扫描，再观察定时任务日志。

推送结果只用于人工研究和操作参考，不构成投资建议。行情中断、涨跌停、停牌、T+1或交易限制仍可能导致无法按建议成交。
