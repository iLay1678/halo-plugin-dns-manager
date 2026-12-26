# 1.0.0 验收记录

2026-12-26，独立 Halo 2.26.1 社区版（H2 测试数据库、JDK 21），测试制品（首次交付的本地 JAR，仓库初始化和 manifest 链接更新前）：

- `halo-plugin-dns-manager-1.0.0.jar`
- SHA-256: `264f9e9349e05e41b1083d906f6d4607a11c4f69bce82087080efed4189f3506`
- 59,818 字节。上传到隔离 Halo 的文件和构建输出的 SHA-256 相同。

验证结果：

- [x] Java 编译、9 项 JUnit 回归测试：Cloudflare / 华为云模拟请求、分页、记录变化检测、系统记录保护、输入校验、华为云官方示例 canonical-request SHA-256、账户响应不泄漏秘密、权限校验。
- [x] Vue TypeScript 检查及 ESM 构建，Halo 2.26.0 共享组件版本相符。
- [x] JAR 包含插件清单、组件索引、ESM 入口与分块。
- [x] 隔离 Halo 2.26.1 中上传实际 JAR；启用，启动状态 STARTED。
- [x] 超级管理员读取提供商列表、添加/读取/修改/移除模拟凭据（真实 Halo Secret 持久化）；未登录请求被拒绝。
- [x] Chromium 实际打开 Halo Console DNS 管理页面，菜单、域名列表、记录表、添加/编辑表单和删除确认通过；对域名及记录 API 的浏览器测试使用模拟返回，不访问云服务。
- [x] 页面无运行时 JavaScript 错误。

仓库初始化后新增 CI/CD、Windows 构建入口和 manifest 仓库链接。下述摘要对应首次交付的确切 JAR；GitHub Actions 重新构建的 JAR 需重新核对大小、SHA-256 与安装结果。

所有 DNS 提供商写操作为模拟，不调用真实 Cloudflare 或华为云账户；没有真实解析变更。尚未在实际云账户、Halo 2.26.0 或其他 Halo 版本上验证。请先使用授权到测试域名的最小权限 API 凭据试用。

控制台截图均为隔离测试环境和虚构域名/记录。

![控制台预览](console-preview.png)

![解析记录编辑](record-editor-preview.png)
