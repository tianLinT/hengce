# 东方财富 Choice Quant API 接入说明

## 接入结论

当前下载的 `EmQuantAPI_Java V2.7.3.0.0` 可以用于本项目。Choice JAR 已放入 `sa-admin/lib/choice` 并通过 Maven 直接依赖；Windows x64 JNI DLL、服务器列表和设备激活文件仍从本机 SDK 目录加载。

本项目使用以下 Choice 能力：

- `cfn`：查询公司资讯、行业资讯、公告和重大事项。
- 后续可扩展 `csqsnapshot`：Choice 实时行情快照。
- 后续可扩展 `cst`：日内跳价数据。
- 后续可扩展 `csd`：日、周、月等历史序列。

主要指数快照和走势图当前使用东方财富公开行情接口，因此即使 Choice 尚未激活，指数模块也可以正常工作。热点新闻优先使用 Choice，Choice 关闭、无权限或调用失败时自动回退到东方财富公开资讯搜索。

## 首次启用

1. 运行以下程序并完成设备激活：

   `C:/Users/admin/Downloads/EMQuantAPI_Java/EmQuantAPI_Java/libs/windows/lib/LoginActivator.exe`

2. 确认激活生成的 `userInfo` 文件位于 SDK 库目录。
3. 打开后端配置文件：

   `smart-admin-api-java8-springboot2/sa-admin/src/main/resources/choice.yaml`

4. 将 `enabled` 改为 `true`。
5. 在 `username` 和 `password` 中填写注册 Choice 量化接口时使用的账号密码，然后将 `enabled` 改为 `true`。本机实测仅有 `userInfo`、不传账号密码时返回 `10001003 用户无API权限`。
6. 重启 Java 后端。Choice SDK 使用 JNI，本地库或激活状态变化后必须重启 JVM。

## 权限确认

只有下载 SDK 并不代表账号已经拥有全部数据权限。需要在 Choice 量化接口官网或联系客户经理确认以下权限：

- `EM_CFN` 资讯查询权限。
- 公司资讯 `companynews`。
- 行业资讯 `industrynews`。
- 公告 `report`。
- 重大事项 `tradeinfo`。

常见错误码：

- `10001003`：账号未获得 API 权限，或启动时没有传入有效的 Choice 账号密码。
- `10001019`：激活设备与当前登录设备不一致。
- `10001020`：本机 `userInfo` 已失效，需要重新激活。
- `10001023`：资讯查询服务登录验证失败。
- `10001025`：资讯服务流量或权限验证失败。
- `10000016`：请求频率过高。
- `10003025`：指定条件下没有资讯数据。

## 部署限制

- 当前配置针对 Windows x64。
- SDK 依赖本机 JNI DLL 和设备激活文件，不能只复制 Spring Boot JAR 到另一台机器。
- 更换电脑、Windows 用户或部署目录后，应重新运行激活程序并更新 `choice.yaml` 路径。
- 不要将真实 Choice 密码提交到 Git。闭源项目也建议只保留在本地配置中。
