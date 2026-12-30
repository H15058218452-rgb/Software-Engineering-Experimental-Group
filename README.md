# 校园二手商城（单卖家多商品在线购物系统）

单卖家、多商品同时在售的在线购物系统。买家注册登录后浏览商品、加入购物车/收藏、提交订单；卖家在后台管理商品、库存、订单与售后。系统已接入 **ACP（Agentic Commerce Protocol）智能体**，并提供收藏分组、降价提醒、到货提醒等个性化能力。

- **后端**：Java 17 + Spring Boot 3.3 + MyBatis-Plus + MySQL 8.0
- **前端**：Vue 3 + Vite + Element Plus
- **智能体**：DeepSeek 大模型（商家智能体客服）
- **部署**：Docker Compose 全栈容器化 / 阿里云 ECS + Nginx + HTTPS
- **接口风格**：REST / JSON

## 线上环境

| 项目 | 地址 |
|---|---|
| 生产站点（HTTPS） | https://campusreuse.online |
| IP 直访（HTTP，排障用） | http://47.99.109.36 |
| ICP 备案 | 浙ICP备2026117594号-1 |
| ACP 发现文档 | `https://campusreuse.online/.well-known/acp.json` |

演示账号：买家 `buyer1 / buyer2`，卖家 `seller`（生产密码由部署负责人私发）。

## 功能概览

| 模块 | 能力 | 迭代 |
|---|---|---|
| 商品浏览 | 多商品列表、商品详情、关键词搜索、二级类别筛选、多规格 SKU | A |
| 客户账号 | 买家注册、登录、个人资料、历史订单查询 | A |
| 购物车 | 多件商品合并下单、勾选持久化、网页购物车与智能体购物车互通 | B / Agent+ |
| 收藏夹升级 | 自定义收藏分组（新建/重命名/删除/移动）、按分组筛选、收藏价格快照、降价标识与降幅提示 | 个性化 |
| 库存 | 非负整数；成交扣减；库存归零自动售罄下架；补货恢复在售；防超卖 | A / Agent+ |
| 订单流转 | 待支付 → 已支付 → 备货完成 → 发货 → 交易完成；取消订单库存回滚 | B / C |
| 支付与结算 | 收银台支付、支付回调幂等防刷、订单待支付状态 + 支付时限 | C |
| 配送 | 多收货地址管理、默认地址、发货填物流单号、物流轨迹查询 | C |
| 售后服务 | 买家发起售后（含图片凭证）、卖家审核同意/拒绝、退款与库存回滚、越权拦截 | C |
| 商家后台 | 商品发布/编辑/上下架、多图上传与富媒体描述、类别维护、库存调整、订单处理、售后处理 | A / C |
| ACP 智能体接入 | 发现文档、商品 Feed 流、ACP Cart 四端点、Checkout 五端点、幂等键重放、下单出车 | Agent+ |
| 商家智能体客服 | 基于 DeepSeek 的商品问答（仅登录买家可用），AI 生成内容标识 | Agent+ |
| 到货提醒 | 缺货商品订阅到货提醒、多规格独立订阅、卖家补货同事务联动置已到货、提醒列表与状态筛选 | 个性化 |
| 历史与台账 | 客户历史下单、商家历史交易链路、客户台账 | A |
| 操作日志 | 登录、改密、商品、类别、库存、交易等关键操作留痕 | A |

## 仓库结构

| 路径 | 说明 |
|---|---|
| backend/ | Java 后端（Spring Boot + MyBatis-Plus + MySQL） |
| frontend/ | 前端（Vue 3 + Vite + Element Plus） |
| sql/ | 数据库初始化建表脚本（shop_schema.sql）与 demo 数据 |
| scripts/ | API 冒烟测试脚本、部署脚本（deploy.sh / backup.sh） |
| tests/ | 自动化接口回归测试集（Thunder Client JSON，迭代 2~6） |
| docs/ | 需求文档、接口契约、用户故事、评审报告、部署材料 |
| docker-compose.yml | 全栈编排（MySQL / Backend / Frontend） |

## 后端快速开始

环境要求：JDK 17、Maven 3.8+、MySQL 8.0。

1. 初始化数据库：先在 MySQL 中创建 `shop` 库，再运行 `sql/shop_schema.sql` 建表（启动时 `migration-*.sql` 会幂等升级表结构）。
2. 启动后端：

```bash
cd backend
mvn spring-boot:run
```

- 服务地址：http://127.0.0.1:8080
- 默认卖家账号：`seller / seller123456`（首次启动自动写入）
- 上传文件目录：`backend/uploads/`

### 运行测试

```bash
cd backend
mvn test
```

此外还提供基于 PowerShell 的 API 冒烟测试脚本，位于 `scripts/api-smoke-test.ps1`。

## 前端快速开始

环境要求：Node.js 18+。

```bash
cd frontend
npm install
npm run dev
```

- 开发地址：http://localhost:5173
- 开发期由 Vite 将 `/api`、`/uploads` 代理到 http://localhost:8080
- 生产构建：`npm run build`，产物在 `frontend/dist/`

## Docker 一键启动

```bash
docker compose up -d --build
```

- MySQL 映射 `3307:3306`（避开本机 MySQL 3306 冲突）
- Backend `8080`、Frontend `5173`
- 首次启动后导入 `sql/shop_schema.sql` + `sql/demo_data_a.sql` 完成数据初始化

## 接口与文档

- 构建部署手册：[点击查看 Wiki](https://github.com/H15058218452-rgb/Software-Engineering-Experimental-Group/wiki/构建部署手册)
- 数据库设计文档：[sql/shop_schema.sql](sql/shop_schema.sql)
- ACP 接入协议约定：[docs/iteration5/01-接入协议约定-ACP.md](docs/iteration5/01-接入协议约定-ACP.md)
- 个性化功能接口约定：[docs/iteration6/02-接口约定-个性化功能.md](docs/iteration6/02-接口约定-个性化功能.md)
- 测试用例（挑战 B/C、迭代 5/6）：见 Wiki 与 `tests/` 目录

## 并发与一致性说明

- 后端基于 Spring Boot 事务控制 + MySQL 行级锁处理并发；购物车合并下单、订单状态流转、库存扣减保证原子性，防止超卖。
- 所有写操作支持 `Idempotency-Key` 幂等键，重复提交返回首次结果并带 `Idempotent-Replayed` 响应头。
- ACP 结算完成后自动"下单出车"：Web 购物车对应 SKU 移除、订单落库为待支付、带支付时限。
- 个性化功能迁移脚本（`migration-m.sql`）幂等可重复执行，旧收藏数据自动回填快照价。
