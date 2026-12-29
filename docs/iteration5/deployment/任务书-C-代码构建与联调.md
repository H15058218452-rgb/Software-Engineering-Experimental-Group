# 任务书 C · 代码、构建与联调

> 项目：校园二手商城（迭代 5）
> 负责人：李炫苇（C）
> 目标：保证代码可构建、可部署、可回归；向 A、B 提供构建产物、环境变量和测试支持。
> 分工：A = 童昕祺（域名/服务器/ICP 备案）；B = 杜美芳（服务器初始化/Nginx/HTTPS/部署）；C = 李炫苇（代码/构建/联调）。

---

## 1. 角色与边界

### C 负责

- 业务代码修改、提交、PR
- HTTPS 兼容修复（图片地址、混合内容）
- 后端 jar、前端 dist 的构建方式和产物
- 数据库脚本清单、初始化顺序
- 环境变量清单和密钥（私发 B）
- 部署支持、功能回归、联调记录

### C 不负责

- 买域名/服务器、ICP 备案（A 负责）
- 服务器初始化、Nginx、HTTPS 证书（B 负责）
- 决定备案网站名称/主体（A 负责，C 配合提供页面说明）

---

## 2. 最终交付物

| 交付物 | 说明 |
|---|---|
| 可构建的代码 | 后端、前端都能在 develop 上构建通过 |
| 后端 jar | `mvn -DskipTests package` 产物 |
| 前端 dist | `npm ci && npm run build` 产物 |
| 数据库脚本清单 | `schema.sql` + `migration-a..l`，注明顺序 |
| 环境变量清单 | DB、ACP、LLM，密钥私发 |
| 回归测试记录 | Cart/Checkout/Chat/图片/登录 |
| 部署说明 | 给 B 的构建和启动步骤 |
| ICP 号展示 | 与 A 配合放网站底部 |

---

## 3. 任务清单

### 3.1 代码修复（HTTPS 前必须完成）

- [ ] 修改 4 个买家页面的 `getImageUrl`，把 `http://localhost:8080` 改成相对路径：
  - `frontend/src/views/buyer/GoodsList.vue`
  - `frontend/src/views/buyer/GoodsDetail.vue`
  - `frontend/src/views/buyer/Cart.vue`
  - `frontend/src/views/buyer/Favorites.vue`
- [ ] 全局搜索确认没有遗漏：

```powershell
git grep -n "http://localhost:8080" -- frontend/src
```

- [ ] 检查其他 `http://` 图片/接口，避免 HTTPS 混合内容
- [ ] `npm run build` 通过
- [ ] 后端 `mvn compile` / `mvn -DskipTests package` 通过
- [ ] 提交 PR，合并到 develop

### 3.2 构建与产物

- [ ] 后端构建命令：`mvn -DskipTests package`
- [ ] 记录 jar 路径和 JDK 版本（17）
- [ ] 前端构建命令：`npm ci && npm run build`
- [ ] Node 版本要求 **20.19+ 或 22.12+**（Vite 8 的要求），服务器已装 22.24；Node 18 会构建失败
- [ ] 记录 dist 路径和 Node 版本
- [ ] 确认 `migration-l.sql` 已提交/已提供给 B
- [ ] 确认 `application.yml` 的 `schema-locations` 注册了所有迁移
- [ ] 如需本地私有配置，提供 `application-local.yml.example`（只放占位符）
- [ ] 交付运维脚本：`scripts/deploy.sh`（服务器更新）、`scripts/backup.sh`（每日备份），用法写在脚本头部

### 3.3 数据库

- [ ] 整理 `schema.sql` + `migration-a..l` 清单和执行顺序
- [ ] 确认新库靠 `schema.sql` 能建全表
- [ ] 确认旧库升级需要哪些迁移（尤其 `migration-l` 的 `cart.sku_no`）
- [ ] 准备演示账号/测试数据：卖家 `seller / seller123456`（首次启动自动创建）；买家账号没有种子数据，需在页面注册
- [ ] 演示商品数据用 `sql/demo_data_a.sql`（幂等，只含类别和商品，不含账号）
- [ ] 给 B 提供备份/恢复建议

### 3.4 环境变量与密钥

- [ ] 数据库：`SPRING_DATASOURCE_URL/USERNAME/PASSWORD`
- [ ] ACP：`ACP_API_KEY`、`ACP_PUBLIC_BASE_URL`、`ACP_WEB_BASE_URL`
- [ ] LLM：`LLM_BASE_URL`、`LLM_MODEL`、`LLM_API_KEY`、`LLM_TIMEOUT`
- [ ] 上传目录：`APP_UPLOAD_DIR`
- [ ] 私发 B，不写群、不进 Git
- [ ] 上线前把演示用 ACP key 换掉
- [ ] 监控 DeepSeek 余额，余额不足时 chat 会降级

### 3.5 部署支持

- [ ] 给 B：仓库地址、分支、构建命令
- [ ] 给 B：jar/dist 产物或构建方式
- [ ] 给 B：数据库脚本和初始化顺序
- [ ] 给 B：环境变量清单和密钥
- [ ] 配合 B 排查 502/504/413/混合内容
- [ ] 提供测试账号和测试数据
- [ ] 部署后确认 `/api`、`/carts`、`/uploads` 代理正常

### 3.6 回归测试

- [ ] 买家商品列表/详情图片 HTTPS 正常
- [ ] 加购、改数量、删除、多规格加购
- [ ] Cart 四端点：建车、查车、改车、取消
- [ ] Checkout、订单、支付（以 develop 已合并功能为准）
- [ ] Chat：`model=deepseek-chat`，能召回商品
- [ ] ACP Feed/Checkout 联调（与杜美芳）
- [ ] 登录/注册/JWT
- [ ] 图片/视频上传
- [ ] 记录测试结果和截图

### 3.7 ICP 号与页面

- [ ] 从 A 拿到 ICP 号
- [ ] 放到网站底部，链接 `https://beian.miit.gov.cn/`
- [ ] 重新构建前端，交给 B 部署

### 3.8 文档与提交

- [ ] 部署说明（构建、启动、环境变量）
- [ ] 环境变量模板
- [ ] PR/commit 记录
- [ ] 禅道任务状态/工时登记

---

## 4. 需要 A（童昕祺）提供

| 信息 | 用途 |
|---|---|
| 网站名称/简介/备案内容确认 | 备案申报 |
| 备案进度 | 安排上线 |
| ICP 号 | 网站底部展示 |
| 域名、公网地址 | 回归测试 |
| 服务器公网 IP | 备案前测试 |

---

## 5. 需要 B（杜美芳）提供

| 信息 | 用途 |
|---|---|
| 部署地址（IP/域名） | 回归测试 |
| 服务器 JDK/Node 版本 | 构建兼容 |
| 后端日志位置 | 排查问题 |
| HTTPS 证书状态 | 混合内容检查 |
| 测试环境是否就绪 | 安排回归 |
| 发现的部署阻塞项 | 代码修复 |

---

## 6. 需要交给 A / B

交给 A：

- 页面实际内容说明（配合备案）
- ICP 号放置位置
- 上线后的测试地址
- 回归结果

交给 B：

- 仓库/分支
- 构建命令和产物
- 数据库脚本
- 环境变量清单（密钥私发）
- 测试账号/测试数据
- 4 个图片地址修复确认
- 回归清单

---

## 7. 时间线

| 时间 | 事项 |
|---|---|
| 第 1 天 | 修 4 个图片地址，跑构建 |
| 第 1~2 天 | 提供 jar/dist/DB 脚本/env 给 B |
| 备案期间 | 配合 B 用 IP 测试，修部署问题 |
| 备案通过后 | 配合 B 上 HTTPS，做回归 |
| 上线后 | 记录测试结果、禅道登记、收尾 |

---

## 8. 注意事项

1. **密钥不进 Git**：`application-local.yml` 已在 `.gitignore`，不要 `git add -f`；密钥私发 B。
2. **`migration-l.sql` 当前还未提交**：要么提交到仓库，要么单独发给 B；否则旧库升级会缺 `cart.sku_no`。
3. **4 个图片地址是 HTTPS 阻塞项**：不改的话 HTTPS 页面商品图会裂。
4. **`/carts`、`/checkout_sessions`、`/.well-known/acp.json` 都没有 `/api` 前缀**：Nginx 必须逐个代理，漏一个 ACP 就对接不上。
5. **大模型超时**：`/api/agent/chat` 可能 60 秒，提醒 B 把 `proxy_read_timeout` 调到 180s。
6. **上传大小**：Nginx 和后端都要放宽到 120m。
7. **同源部署**：前端和 API 同域名，不需要 CORS；拆子域名要额外处理。
8. **ACP key/版本头**：联调时 `Authorization: Bearer`、`API-Version`、`Idempotency-Key` 不能少。
9. **DeepSeek 余额**：只有 1 元左右，联调不要压测；余额不足会降级为 fallback。
10. **测试数据清理**：回归后清理测试商品/买家，避免污染演示数据。
11. **代码评审**：改动走 PR，合并前至少 1 人 Approve。
12. **备案内容一致**：页面名称/内容和 A 申报的备案信息不要差太多。

---

## 9. 验收清单

- [ ] 4 个图片地址已改相对路径
- [ ] `npm run build` 通过
- [ ] `mvn -DskipTests package` 通过
- [ ] jar/dist/DB 脚本已交给 B
- [ ] 环境变量清单已私发 B
- [ ] `migration-l.sql` 已提交或已提供
- [ ] 备案通过后 HTTPS 回归通过
- [ ] Chat `model=deepseek-chat`
- [ ] Cart 四端点正常
- [ ] Checkout/订单/支付正常
- [ ] 图片/视频上传正常
- [ ] 无 Mixed Content
- [ ] ICP 号已放网站底部
- [ ] 测试记录/截图已保存
- [ ] 禅道状态已更新

---

## 10. 交接模板

### 10.1 给 B 的部署交接

```text
代码/构建信息：
- 仓库/分支：
- 后端构建：mvn -DskipTests package
- 后端 jar：
- 前端构建：npm ci && npm run build
- 前端 dist：
- JDK/Node 版本：
- 数据库脚本：schema.sql + migration-a..l
- 环境变量：见私发清单（不要发群）

已修复 4 个图片地址，HTTPS 下不会再有 Mixed Content。
```

### 10.2 给 A 的备案配合

```text
网站名称建议：
网站用途/简介：
页面主要内容：
ICP 号放置位置：网站底部
备案通过后把 ICP 号发我，我重新构建前端并交给杜美芳部署。
```
