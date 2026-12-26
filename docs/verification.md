# Halo 2.28.0 验证记录

## 构建和兼容性

- 最低版本、Halo BOM、开发镜像及前端 Halo 包统一为 2.28.0。保留 JDK 21、Gradle 9.4.0、pnpm 10.33.0。
- Java 回归 29 项（四家 provider、签名、分页、CRUD、过期版本和权限保护）；前端回归 6 项。Gradle build 同时执行 TypeScript 检查和 ESM 构建。
- 新增构建产物审计：检查 `ui-plugin.json`、禁止残留 `require()`、要求 CSS 位于 `halo-plugins.halo-plugin-dns-manager` 层且不定义宿主主题变量或全局规则。
- 使用 Halo 内置 VPageShell、VPageHeader、VButton、VTag 和受控 VModal；自有原生表单保持浏览器校验和键盘选择，外层边框与颜色跟随宿主 design tokens。无需导入宿主 CSS。
- DNS 后端业务逻辑、插件 ID、账户存储键和接口保持不变。

## 本地构建制品

- JAR：`halo-plugin-dns-manager-1.0.0.jar`，85,252 字节。
- SHA-256：`6aa1b6a3d46b83e372de79792acb7ace3c38912561b305e8e02236cb86552c44`。
- 生产发布的 CI JAR 另行核对 SHA-256 并安装验证，不以上述本地包替代发布制品的验证。

## 实际安装及浏览器

2026-12-26，官方 Halo 2.28.0 独立 H2 测试实例：上传上述本地 JAR、启用达 STARTED，实际安装文件与构建文件逐字节相同。

- 真实 Halo API：四家服务商能力、四家模拟凭据的 Secret 添加/列表/移除，响应不回显密钥。
- Chromium：1440px 桌面与 390px 手机宽度，宿主菜单切换浅色/深色，账户和解析记录弹窗、下拉键盘选择、Escape 关闭、原生表单校验均通过；边框、颜色、按钮尺寸跟随主题变量。
- 华为云固定站点与多值记录、旧区域显式选择、切换服务商清空输入密钥、Cloudflare 自动 TTL、阿里云只读备注、腾讯云备注编辑入口。
- 390×500 短屏表单滚动且提交按钮可见；无横向页面溢出、页面异常或相关 HTTP 错误。

![账户编辑](account-editor-preview.png)
![深色解析编辑](record-editor-dark-preview.png)
![手机解析编辑](record-editor-mobile-preview.png)

测试凭据及域名为合成数据，云端记录读写使用模拟接口，不使用真实云服务商账户，也未修改生产 DNS。未进行用户生产实例覆盖升级。
