# 任务书 B · 服务器初始化、Nginx、HTTPS 与部署支持

> 项目：校园二手商城（迭代 5）
> 负责人：杜美芳（B）
> 配套任务书：任务书-A（童昕祺）、任务书-C（李炫苇）
> 目标：把 A（童昕祺）买好的服务器初始化好，部署应用，配置 Nginx，备案通过后开启 HTTPS，并保证证书不过期。
> 边界：A（童昕祺）负责域名、服务器购买和 ICP 备案；C（李炫苇）负责代码和构建；B（杜美芳）负责运行环境、部署执行和 HTTPS。

---

## 1. 角色与边界

### B 负责

- 接手 A 购买的服务器，初始化系统
- 安装 JDK 17、MySQL 8、Nginx
- 部署后端 jar、前端 dist
- 配置 Nginx 反向代理
- 备案通过后申请、配置、续期 HTTPS 证书
- 基础安全、备份、日志、证书到期监控

### B 不负责

- 买域名、买服务器、ICP 备案（A 负责）
- 修改业务代码（C 负责）
- 决定网站内容/备案名称（A、C 负责）

---

## 2. 最终交付物

| 交付物 | 说明 |
|---|---|
| 可用服务器 | 系统初始化完成，安全组符合要求 |
| 部署文档 | 后端/前端/数据库启动方式 |
| Nginx 配置 | `/api`、`/carts`、`/uploads` 反代 |
| systemd 服务 | 后端开机自启、异常重启 |
| HTTPS 地址 | `https://域名` |
| 证书续期 | 自动续期或到期提醒 |
| 备份脚本 | 数据库 + 上传目录 |
| 监控/日志 | 磁盘、服务状态、证书到期 |

---

## 3. 任务清单

### 3.1 接手服务器

- [ ] 从 A 处私聊拿到 SSH 密钥/临时密码、公网 IP、实例 ID、系统版本
- [ ] 首次登录后修改密码/更换密钥
- [ ] 创建部署用户（如 `shop`），配置 sudo 权限
- [ ] 确认安全组：22、80、443 开放；8080、3306 关闭
- [ ] 检查磁盘、内存、时区；设置 `Asia/Shanghai`
- [ ] 记录服务器到期时间，提前提醒 A

### 3.2 初始化环境

- [ ] 安装 JDK 17、MySQL 8、Nginx、Git、curl
- [ ] MySQL 只监听 `127.0.0.1`
- [ ] 创建数据库 `shop` 和专用用户 `shop_app`
- [ ] 首次用 root 执行 `schema.sql` 和 `migration-*.sql`，确认表结构
- [ ] 创建上传目录 `/var/lib/shop/uploads`，属主 `shop`
- [ ] 创建日志目录，配置日志轮转
- [ ] 2C2G 内存建议：Java `-Xmx512m`，MySQL `innodb_buffer_pool_size=256M`

### 3.3 部署后端

- [ ] 拉代码到 `/opt/shop`（分支以 develop 最新为准）
- [ ] 日常更新直接用仓库里的 `scripts/deploy.sh`：默认拉 develop、构建前后端、重启后端、reload Nginx
- [ ] `mvn -DskipTests package` 生成 jar
- [ ] 创建 `/etc/shop/shop.env`，权限 600
- [ ] 配置 systemd 服务，设置开机自启
- [ ] 启动后 `curl` 后端公开接口，确认 200
- [ ] 查看日志，确认无数据库/密钥错误

### 3.4 部署前端

- [ ] Node 版本要求 **20.19+ 或 22.12+**（Vite 8 的要求），服务器已装 22.24；Node 18 会构建失败
- [ ] `cd frontend && npm ci && npm run build`
- [ ] 把 `dist` 内容放到 `/var/www/shop`
- [ ] Nginx 配置 `try_files`，支持 Vue history 路由
- [ ] **上线前检查硬编码地址**：

```powershell
git grep -n "http://localhost:8080" -- frontend/src
```

以下 4 个文件必须由 C 改成相对路径，否则 HTTPS 下商品图会被浏览器拦截：

- `frontend/src/views/buyer/GoodsList.vue`
- `frontend/src/views/buyer/GoodsDetail.vue`
- `frontend/src/views/buyer/Cart.vue`
- `frontend/src/views/buyer/Favorites.vue`

### 3.5 配置 Nginx

- [ ] 静态站点指向 `/var/www/shop`
- [ ] `/api/` 反代到 `127.0.0.1:8080`
- [ ] `/carts` 反代到 `127.0.0.1:8080`（ACP Cart 没有 `/api` 前缀）
- [ ] `/checkout_sessions` 反代到 `127.0.0.1:8080`（ACP 结算会话，同样没有 `/api` 前缀）
- [ ] `/.well-known/acp.json` 反代到 `127.0.0.1:8080`（ACP 发现端点，漏了平台探测直接 404）
- [ ] `/uploads/` 反代到 `127.0.0.1:8080`
- [ ] 拒绝外网访问 `/actuator/`、`/swagger-ui`、`/v3/api-docs`
- [ ] `client_max_body_size 120m`
- [ ] `proxy_read_timeout 180s`（大模型接口可能 60 秒）
- [ ] 透传 `Host`、`X-Real-IP`、`X-Forwarded-For`、`X-Forwarded-Proto`
- [ ] 备案前先用 `http://公网IP` 测试，不要对外宣传域名

### 3.6 HTTPS：申请、配置、续期

> 说明：DV 证书不需要“定期实名认证”，只需要**续期**。
> Let's Encrypt 证书 90 天有效，certbot 自动续期；云厂商免费证书通常 1 年，需要手动续。

- [ ] 等 A 通知备案通过、DNS A 记录生效
- [ ] `nslookup 域名` 确认解析到服务器 IP
- [ ] 申请证书：
  - 方案 1：Let's Encrypt `certbot --nginx -d 域名`
  - 方案 2：云厂商免费 DV 证书，下载 Nginx 格式
- [ ] 如果备案前 80 端口被拦，用 DNS-01 验证或云厂商免费证书
- [ ] Nginx 配置 443、80→443 跳转、HTTP/2
- [ ] 证书路径使用 `fullchain.pem` / `privkey.pem`
- [ ] 配置自动续期：
  - Let's Encrypt：`systemctl status certbot.timer`、`certbot renew --dry-run`
  - 云免费证书：设置到期前 30 天提醒
- [ ] 更新环境变量：
  - `ACP_PUBLIC_BASE_URL=https://域名`
  - `ACP_WEB_BASE_URL=https://域名`
- [ ] 重启后端，回归 Cart、Checkout、Chat、商品图片
- [ ] 浏览器控制台确认没有 Mixed Content

### 3.6.1 兜底：备案赶不上时用香港服务器保证公网可访问

> 触发条件：A 提交备案后，如果判断两周内下不了号，立即启用这条线，不要等到验收前一天。

- [ ] 购置香港/海外轻量应用服务器（**不需要 ICP 备案**，当天可开）
- [ ] 部署内容与大陆方案完全一致：同一个 jar、同一份 dist、同一份 Nginx 配置
- [ ] 域名 DNS A 记录直接指向香港服务器 IP（不需要备案号）
- [ ] 证书照常签发（Let's Encrypt 对域名验证，不要求备案）
- [ ] 环境变量 `ACP_PUBLIC_BASE_URL` / `ACP_WEB_BASE_URL` 指向该域名
- [ ] 说明：访问延迟高于大陆、大文件上传慢，仅作演示兜底
- [ ] 备案下号后切回大陆：只改 DNS A 记录并确认证书，代码和 Nginx 配置不用动

### 3.7 安全、备份与监控

- [ ] 改数据库 root 密码，应用使用 `shop_app`，只授权 `shop.*`
- [ ] 改默认卖家密码、演示用 ACP key：`openssl rand -hex 16` 生成新值 → 写入 shop.env → 同步给 ACP 平台侧调用方
- [ ] 备案下号后把 `ACP_PUBLIC_BASE_URL` / `ACP_WEB_BASE_URL` 改成 `https://域名`（和 `ACP_API_KEY` 是两回事，别混）
- [ ] 安全组/防火墙只开 22、80、443
- [ ] SSH 密钥登录，禁用密码登录（可选 fail2ban）
- [ ] 密钥只放 `/etc/shop/shop.env`，权限 600，不进 Git
- [ ] 检查是否暴露 `/actuator/env` 等敏感端点
- [ ] 配置数据库每日备份和上传目录备份（用仓库里的 `scripts/backup.sh` 配 crontab）
- [ ] 配置日志轮转，监控磁盘
- [ ] 证书到期提醒/自动续期
- [ ] 监控后端服务状态（systemd + 简单探活）

---

## 4. 需要 A 提供的信息

| 信息 | 用途 | 状态 |
|---|---|---|
| 服务器 SSH/临时密码 | 初始化 | ☐ |
| 公网 IP、实例 ID、地域、系统、到期时间 | 部署/备案 | ☐ |
| 安全组权限或操作配合 | 开 80/443、关 8080/3306 | ☐ |
| 域名 | Nginx `server_name`、证书 | ☐ |
| DNS A 记录状态 | 证书申请 | ☐ |
| 备案状态、ICP 号 | 决定能否对外提供域名访问 | ☐ |
| DNS TXT 记录配合 | DNS-01 证书验证 | ☐ |
| ICP 号放置要求 | 网站底部展示 | ☐ |

---

## 5. 需要 C（李炫苇）提供的信息

| 信息 | 说明 |
|---|---|
| 后端仓库/分支 | 以 develop 最新为准 |
| 后端构建命令 | `mvn -DskipTests package` |
| 数据库脚本 | `schema.sql` + `migration-a..l` |
| 环境变量清单 | DB、ACP、LLM，密钥私发 |
| ACP API Key | 不要用演示 key |
| DeepSeek Key | 私发，余额有限 |
| 前端构建方式 | `npm ci && npm run build` |
| 4 个硬编码图片地址修复 | HTTPS 上线前必须完成 |
| 测试账号/测试数据 | 上线验收 |
| 功能回归清单 | Cart/Checkout/Chat/图片 |

---

## 6. 需要交给 A / C 的信息

交给 A：

- 服务器初始化完成
- 安全组调整建议（A 在云控制台操作）
- HTTPS 地址、证书到期时间
- 需要添加的 DNS TXT 记录
- 备案通过后可以上 HTTPS 的确认

交给 C：

- 部署地址（备案前 `http://IP`，备案后 `https://域名`）
- 后端日志位置、启动方式
- 环境变量需求
- 部署/回归结果
- 发现的前端/后端阻塞项

---

## 7. 时间线

| 时间 | 事项 |
|---|---|
| 第 1 天 | 接手服务器，初始化环境 |
| 第 1~2 天 | 部署后端/前端，IP 测试 |
| 备案期间 | 准备 Nginx/证书配置，修复硬编码地址 |
| 备案通过当天 | 确认 DNS，申请证书，开 443 |
| 上线后 | 回归测试、备份、证书续期、安全收尾 |

---

## 8. 注意事项

1. **B 不买服务器**：服务器由 A 购买，B 只负责初始化和运维。
2. **备案前不要用域名对外提供服务**：大陆服务器未备案时，域名访问 80/443 可能被拦截。
3. **证书不能签给 IP**：必须用域名；Let's Encrypt 也不支持纯 IP 证书。
4. **证书不是“定期认证”**：DV 证书只验证域名控制权；Let's Encrypt 自动续期，云免费证书手动续。
5. **`/carts` 没有 `/api` 前缀**：Nginx 必须单独代理，否则 ACP 平台调 Cart 会 404。
6. **混合内容**：HTTPS 页面加载 `http://localhost:8080` 图片会被浏览器拦截；上线前必须让 C 改 4 个文件。
7. **大模型超时**：Nginx 默认 60 秒可能不够，`/api/agent/chat` 建议 `proxy_read_timeout 180s`。
8. **上传大小**：Nginx 和后端都要放宽，否则富文本视频会 413。
9. **同源部署**：前端和 API 都走同一个域名，不需要 CORS；拆子域名要额外配 CORS。
10. **密钥管理**：`shop.env` 权限 600，不进 Git、不发群；演示 key 上线前换掉。
11. **数据库安全**：MySQL 只监听 127.0.0.1，专用账号，强密码，定期备份。
12. **2C2G 内存**：Java `-Xmx512m`，MySQL buffer pool 256M 左右，避免 OOM。
13. **磁盘**：40GB 要留足上传/视频空间，配置清理策略。
14. **ICP 号展示**：备案通过后按 A 提供的信息放到网站底部。
15. **兜底线路**：香港/海外服务器不需要备案，可当天实现公网访问；证书能签给域名，但不能签给 IP。

---

## 9. 验收清单

- [ ] 安全组只开 22/80/443
- [ ] 后端 systemd 正常运行，异常自动重启
- [ ] MySQL 只监听 127.0.0.1，强密码
- [ ] `http://公网IP` 前端可打开
- [ ] `/api`、`/carts`、`/uploads` 代理正常
- [ ] HTTPS 返回 200，HTTP 301 跳转
- [ ] 证书有效，续期已配置
- [ ] `ACP_PUBLIC_BASE_URL` 已改为 HTTPS
- [ ] Chat 返回 `model=deepseek-chat`
- [ ] Cart 建车/查车/取消正常
- [ ] 商品图片 HTTPS 加载正常，无 Mixed Content
- [ ] 数据库/上传目录备份已配置
- [ ] 日志轮转和磁盘监控已配置
- [ ] ICP 号已放网站底部（A 提供）
- [ ] 密钥未进 Git

---

## 10. 配置模板

### 10.1 Nginx

```nginx
server {
    listen 80;
    server_name example.com;
    return 301 https://$host$request_uri;
}

server {
    listen 443 ssl http2;
    server_name example.com;

    ssl_certificate     /etc/letsencrypt/live/example.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/example.com/privkey.pem;
    ssl_protocols       TLSv1.2 TLSv1.3;
    ssl_ciphers         HIGH:!aNULL:!MD5;
    server_tokens       off;

    root  /var/www/shop;
    index index.html;
    client_max_body_size 120m;

    location / {
        try_files $uri $uri/ /index.html;
    }

    location /api/ {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_read_timeout 180s;
    }

    # ACP Cart 没有 /api 前缀
    location /carts {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
    }

    # ACP 结算会话，没有 /api 前缀
    location /checkout_sessions {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
    }

    # ACP 发现端点，没有 /api 前缀，平台探测靠它
    location = /.well-known/acp.json {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto $scheme;
    }

    # 内部端点不对外暴露
    location ~ ^/(actuator|swagger-ui|v3/api-docs) {
        return 404;
    }

    location /uploads/ {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto $scheme;
    }
}
```

### 10.2 systemd

`/etc/systemd/system/shop-backend.service`：

```ini
[Unit]
Description=Shop Backend
After=network.target mysql.service

[Service]
User=shop
WorkingDirectory=/opt/shop
EnvironmentFile=/etc/shop/shop.env
ExecStart=/usr/bin/java -Xms256m -Xmx512m -jar /opt/shop/shop-backend.jar
Restart=always
RestartSec=5
StandardOutput=journal
StandardError=journal

[Install]
WantedBy=multi-user.target
```

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now shop-backend
sudo systemctl status shop-backend
```

### 10.3 环境变量

`/etc/shop/shop.env`（权限 600）：

```bash
TZ=Asia/Shanghai

SPRING_DATASOURCE_URL=jdbc:mysql://127.0.0.1:3306/shop?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true
SPRING_DATASOURCE_USERNAME=shop_app
SPRING_DATASOURCE_PASSWORD=换成强密码

SERVER_ADDRESS=127.0.0.1

ACP_API_KEY=换成正式key
ACP_PUBLIC_BASE_URL=https://example.com
ACP_WEB_BASE_URL=https://example.com

LLM_BASE_URL=https://api.deepseek.com/v1
LLM_MODEL=deepseek-chat
LLM_API_KEY=换成私发key
LLM_TIMEOUT=60

APP_UPLOAD_DIR=/var/lib/shop/uploads
```

---

## 11. 常见故障排查

| 现象 | 排查 |
|---|---|
| 502 Bad Gateway | 后端没起/端口不对：`systemctl status shop-backend`、`journalctl -u shop-backend` |
| 504 Gateway Timeout | 大模型慢：检查 DeepSeek、把 `proxy_read_timeout` 调到 180s |
| 413 Request Entity Too Large | Nginx `client_max_body_size` 太小 |
| 图片裂/控制台 Mixed Content | 4 个页面还有 `http://localhost:8080`，让 C 改相对路径 |
| 证书申请失败 | DNS 未生效、80 被拦、备案未通过；改用 DNS-01 或云免费证书 |
| ACP Cart 404 | Nginx 没代理 `/carts` |
| ACP 401/400 | `Authorization`/`API-Version` 没带，或 key 不对 |
| 数据库连接失败 | `shop.env` 的 URL/账号/密码；MySQL 是否监听 127.0.0.1 |
| 上传失败 | `APP_UPLOAD_DIR` 不存在或 `shop` 用户无写权限 |
| 启动 OOM | 降低 `-Xmx` 或 MySQL buffer pool，加 swap |
