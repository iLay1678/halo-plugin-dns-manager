# DNS 管理插件

<p align="center">
  <img src="src/main/resources/logo.svg" alt="DNS 管理 Logo" width="120" height="120">
</p>

<p align="center">
  为 Halo 提供统一的 DNS 域名解析管理，支持多个 DNS 账户及可扩展的服务商适配器
</p>

<p align="center">
  <a href="https://www.halo.run"><img src="https://img.shields.io/badge/Halo-2.28.0%2B-blue?style=flat-square" alt="Halo 2.28.0+"></a>
  <a href="https://github.com/iLay1678/halo-plugin-dns-manager"><img src="https://img.shields.io/badge/Java-21-blue?style=flat-square" alt="Java 21"></a>
  <a href="./LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-green?style=flat-square" alt="GPL-3.0"></a>
</p>

## 简介

DNS 管理插件让超级管理员在 Halo 控制台集中管理多个 DNS 服务商和账户的公网域名解析。通过统一的 Provider 接口隔离服务商认证、分页及记录模型差异，后续可扩展接入其他 DNS 服务商。无需额外容器或单独管理面板。

## 功能特性

| 功能 | 说明 |
| --- | --- |
| 多服务商 | 支持 Cloudflare、华为云 DNS、阿里云 DNS 和腾讯云 DNSPod |
| 多账户 | 同一服务商可添加多个独立账户，切换账户与托管域名 |
| 解析记录 | 查询、新增、编辑和删除 A、AAAA、CNAME、TXT、MX、非根域 NS |
| Cloudflare 代理 | 支持 A/AAAA/CNAME 橙云代理及自动 TTL |
| 华为云记录集 | 支持默认线路、同一记录集多个值 |
| 搜索与筛选 | 搜索域名、主机名、记录值及备注，按记录类型筛选和分页 |
| 安全保护 | 超级管理员鉴权、服务端凭据存储、记录更新前检查版本、删除二次确认 |
| 可扩展适配器 | 服务商独立实现，统一数据模型及能力描述 |

## 截图预览

### DNS 管理

![PC 端 DNS 管理](docs/console-preview.png)

### 添加账户

![华为云站点选择](docs/account-editor-preview.png)

### 添加解析

![PC 端添加 DNS 解析](docs/record-editor-preview.png)

![深色模式](docs/record-editor-dark-preview.png)

截图来自隔离 Halo 测试实例，域名与记录为模拟数据。

## 系统要求

| 要求 | 说明 |
| --- | --- |
| Halo | 2.28.0 及以上 |
| 管理权限 | 超级管理员 |
| 网络 | Halo 服务端可访问所选 DNS 服务商的 HTTPS API |
| 浏览器 | 支持 Halo 控制台的现代浏览器 |

## 安装

- **应用市场（推荐）：** 在 Halo 控制台进入「插件 → 安装 → 应用市场」，搜索“DNS 管理”并安装，也可访问 [Halo 应用市场](https://www.halo.run/store/apps/app-pllg3dmq)。
- **本地安装：** 从 [GitHub Releases](https://github.com/iLay1678/halo-plugin-dns-manager/releases) 下载对应版本的插件 JAR，或自行构建，在 Halo「插件 → 安装 → 本地上传」安装。

启用插件后，使用超级管理员登录，刷新控制台并进入「系统 → DNS 管理」。

## 使用指南

### 添加 DNS 账户

1. 在 DNS 管理页面点击“添加 DNS 账户”，填写账户名称并选择服务商。
2. 按服务商配置 API 凭据并保存；保存后读取授权范围内的公网域名。
3. 切换左侧账户或域名，查看当前域名的解析记录。

| 服务商 | 凭据 | 权限 |
| --- | --- | --- |
| Cloudflare | API Token | Zone:Read、DNS:Edit；Zone Resources 仅选择需要管理的域名 |
| 华为云 DNS | IAM Access Key / Secret Key、中国站或国际站 | 专用 IAM 用户的 DNS 域名查询及记录集查询、创建、修改、删除权限 |
| 阿里云 DNS | RAM AccessKey ID / AccessKey Secret | `alidns:DescribeDomains`、`DescribeDomainRecords`、`AddDomainRecord`、`UpdateDomainRecord`、`DeleteDomainRecord` |
| 腾讯云 DNSPod | CAM SecretId / SecretKey | `dnspod:DescribeDomainList`、`DescribeRecordList`、`DescribeRecord`、`CreateRecord`、`ModifyRecord`、`DeleteRecord` |

华为云权限参考：`dns:zone:list`、`dns:recordset:list`、`dns:recordset:get`、`dns:recordset:create`、`dns:recordset:update`、`dns:recordset:delete`，同时参考官方权限文档授权创建和删除操作所需依赖项。采用 SDK-HMAC-SHA256 认证规范，Halo 服务端时间须准确。公网域名是全局资源：中国站固定使用 `dns.cn-north-4.myhuaweicloud.com`，国际站固定使用 `dns.ap-southeast-3.myhuaweicloud.com`，选择账号所属站点即可，无需输入区域代码。旧版本中填写了其他区域的账户请编辑并重新选择站点；不会自动切换站点或跨站点发送密钥。其他独立站点、联邦及临时凭据暂不支持。

阿里云使用固定 `alidns.aliyuncs.com`，腾讯云使用固定 `dnspod.tencentcloudapi.com`。请创建最小权限 RAM/CAM 用户并根据官方文档为每项操作授权；上述列表中省略的服务名前缀与首项相同。两个服务商均无需填写区域。

编辑账户时密钥不回显，留空保留现有凭据。移除账户只删除 Halo 本地凭据，不删除云端域名和解析记录。

### 新增、编辑或删除解析记录

1. 选择账户及域名，点击“添加解析”。
2. 选择记录类型，填写主机记录、记录值、TTL 及备注；Cloudflare 支持适用类型的代理开关。
3. 核对域名和值后确认添加。已有记录可编辑；删除操作需要二次确认。

| 记录类型 | 记录值示例 |
| --- | --- |
| A | `192.0.2.10` |
| AAAA | `2001:db8::1` |
| CNAME | `target.example.net` |
| TXT | `v=spf1 -all` |
| MX | `10 mail.example.net` |
| NS | `ns1.example.net`（仅非根域） |

`@` 表示根域名；可输入相对主机名或当前域名下的完整域名。Cloudflare、阿里云和腾讯云每个条目对应一个记录值；华为云普通记录集可以每行填写多个值。华为云域名值按接口规范转换为 FQDN，TXT 值补充必要引号。Cloudflare 开启代理时 TTL 自动。阿里云备注暂为只读（备注使用独立 API，避免多步写入产生部分成功）；腾讯云支持普通记录备注。TTL、MX 优先级等最终仍以各服务商及当前套餐限制为准。

保存后直接向所选服务商提交变更，云端处理和 DNS 缓存可能需要时间。若网络异常，先刷新确认云端实际状态，不要盲目重复创建或删除。

### 权限和记录保护

- DNS 操作仅限 Halo 超级管理员。凭据保存在 Halo Secret 的 `data` 中，不返回前端、不写入 ConfigMap 或 URL；此访问受控存储不保证数据库级加密，仍需保护数据库与备份。
- 后端只连接固定 HTTPS 服务商 API 主机，不跟随重定向。
- 编辑与删除前重新读取云端记录并校验版本指纹。服务商本身没有统一原子 CAS，外部并发写入仍可能在检查与更新间发生。
- 系统记录、根域 NS、SOA 及其他不支持编辑的类型只读，华为云高级线路、别名、健康检查关联、非 ACTIVE 状态也只读；阿里云和腾讯云的非默认线路、暂停、权重/负载均衡等特殊记录不允许普通编辑。
- 停用插件不会触发云端写操作；卸载前如不再使用凭据，建议先移除本地账户。

暂不支持域名注册、创建或删除域名本身、私有 DNS、DNSSEC、动态 DNS、批量写入以及启停解析。云端分页最多遍历 5000 条资源，不静默截断。

## 开发指南

### 环境准备

| 工具 | 版本 |
| --- | --- |
| JDK | 21，必须包含 `javac` |
| Node.js | >=22.12.0（CI 使用 24） |
| pnpm | 10.33.0，由 Gradle 工程工具链准备 |
| Gradle | 9.4.0（使用 Wrapper） |

### 构建插件

Windows 使用工程提供的入口，按本机情况指定完整 JDK 路径：

```powershell
./build-local.ps1 -JdkPath "D:/your-jdk-21" -GradleArguments @("build", "--console=plain")
```

`build-local.ps1` 默认 JDK 路径为 `D:/jdk/jdk-21.0.12.15`，可通过 `-JdkPath` 覆盖，不修改全局环境变量。

macOS / Linux 安装 JDK 21 并确保 `JAVA_HOME` 指向该 JDK 后执行：

```bash
./gradlew clean build
```

首个正式版本 **1.0.0**，对应产物为 `build/libs/halo-plugin-dns-manager-1.0.0.jar`，包含后端、插件清单与控制台 ESM 资源。Gradle build 执行 Java 测试、UI 回归测试、类型检查和构建。

1.0.0 对齐 Halo 2.28.0 后端及控制台依赖，使用 ESM 与宿主 design tokens，样式放入独立插件层。正式发布的 `halo-plugin-dns-manager-1.0.0.jar` 已在 Halo 2.28.0 完成实际安装、启用与运行验证，29 项 Java 回归、6 项 UI 回归及 ESM/CSS 审计通过。云端 DNS 请求使用模拟接口，未修改真实云账户。参见 [发布说明和正式制品](https://github.com/iLay1678/halo-plugin-dns-manager/releases/tag/v1.0.0) 及 [本地验证记录](docs/verification.md)。Halo 2.26.x、2.27.x 不在兼容范围。

### 工程结构

```text
halo-plugin-dns-manager/
├── src/main/java/top/ilay/dns/   # 管理 API、账户存储、Provider 适配及校验
├── src/main/resources/           # plugin.yaml 与 Logo
├── src/test/                     # Java 回归测试
├── ui/src/                       # Halo 控制台
├── docs/                         # 截图和验证记录
├── build-local.ps1               # Windows JDK 构建入口
└── build.gradle                  # Halo 依赖与打包配置
```

### 扩展 DNS 服务商

1. 实现 `DnsProvider` 接口并声明 Spring `@Component`，与现有 `CloudflareProvider`、`HuaweiProvider` 并列。
2. 在 `info()` 返回服务商 ID、名称、记录类型、认证字段描述、可选区域/站点列表，以及多值、代理、备注编辑能力。
3. 实现 `validate`、`zones`、`records`、`create`、`update`、`delete`；使用统一 `Models` 对象，处理签名、分页和记录集转换。
4. 在 `DnsTransport` 中明确允许新供应商的固定 HTTPS 主机；不能任意指定凭据接收地址。ProviderRegistry 自动发现适配器。新增认证模型时同步扩展表单元数据。
5. 添加模拟 API 的回归测试，避免使用真实云账户测试写入。

### 持续集成与发布

与站内通知等 Halo 插件使用相同的官方可复用工作流：

- CI：`plugin-ci.yaml@v4`，main 推送、针对 main 的 Pull Request 时运行构建测试。
- CD：`plugin-cd.yaml@v5`，GitHub Release 发布后，根据 tag 版本重新构建并上传 JAR 附件（另执行测试）。

应用市场 ID 为 `app-pllg3dmq`，自动发布使用仓库 Secret `HALO_PAT`（版本管理及同步 GitHub README 权限）。发布 GitHub Release 后，官方 CD 工作流自动构建并上传制品，同时将对应版本和 README 同步至 Halo 应用市场。

## 管理 API

接口仅超级管理员可用，基路径为 `/apis/console.api.dns-manager.ilay.top/v1alpha1`。

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| GET | `/providers` | DNS 服务商及支持能力 |
| GET / POST | `/accounts` | 账户列表 / 新建账户 |
| PUT / DELETE | `/accounts/{account}` | 更新账户 / 删除本地凭据 |
| GET | `/accounts/{account}/zones` | 公网托管域名 |
| GET / POST | `/accounts/{account}/zones/{zone}/records` | 查询 / 创建解析 |
| PUT | `/accounts/{account}/zones/{zone}/records/{record}` | 更新解析（携带 revision） |
| POST | `/accounts/{account}/zones/{zone}/records/{record}/delete` | 删除解析（携带 revision） |

接口不返回 API Token 或 AK/SK。记录版本不匹配返回 409，无权访问返回 403。所有 DNS 调用均使用所选账户对应的服务商。

## 常见问题

### 为什么看不到“DNS 管理”菜单？

确认 Halo 版本至少为 2.28.0、插件已启用，并使用超级管理员登录。安装或升级后刷新控制台。

### 添加账户后没有域名或读取失败？

先检查 API 凭据授权范围及是否正确，确认 Halo 服务端能连接服务商 API。华为云还需确认账号所属站点（中国站或国际站）；签名服务商均需确保系统时间准确。多项目、专有云环境所需额外项目级鉴权尚未验证。

### 为什么不能修改某些解析？

系统 DNS 记录、高级线路以及当前适配器不支持的高级记录类型只允许查看，以避免修改服务商特殊配置。

## 反馈与贡献

通过 [Issues](https://github.com/iLay1678/halo-plugin-dns-manager/issues) 提交问题或建议，也可提交 Pull Request。反馈请提供 Halo 版本、插件版本、服务商、复现步骤和已脱敏的错误信息，请勿附带 Token、AK/SK、密码或敏感解析记录。

## 许可证

本项目采用 [GPL-3.0](./LICENSE) 许可证，作者为 [iLay1678](https://github.com/iLay1678)（[ilay.top](https://ilay.top)）。

## 相关链接

- [源码仓库](https://github.com/iLay1678/halo-plugin-dns-manager)
- [Halo 应用市场](https://www.halo.run/store/apps/app-pllg3dmq)
- [Halo 官网](https://www.halo.run)
- [Halo 插件开发文档](https://docs.halo.run/developer-guide/plugin/index)
- [插件 manifest 说明](https://docs.halo.run/developer-guide/plugin/basics/manifest)
- [Cloudflare DNS API](https://developers.cloudflare.com/api/dns/records/)
- [华为云 DNS API](https://support.huaweicloud.com/api-dns/zh-cn_topic_0132421999.html)
- [华为云 API 签名规范](https://support.huaweicloud.com/intl/en-us/devg-apisign/api-sign-algorithm-001.html)

- [华为云中国站公网域名列表 API](https://support.huaweicloud.com/api-dns/dns_api_62003.html)
- [华为云国际站公网域名列表 API](https://support.huaweicloud.com/intl/en-us/api-dns/dns_api_62003.html)
- [阿里云 DNS API](https://www.alibabacloud.com/help/zh/dns/api-alidns-2015-01-09-overview)
- [阿里云 OpenAPI V3 签名](https://www.alibabacloud.com/help/en/sdk/product-overview/v3-request-structure-and-signature)
- [腾讯云 DNSPod API](https://cloud.tencent.com/document/product/1427/56180)
- [腾讯云 API 公共参数](https://cloud.tencent.com/document/api/1427/56188)
