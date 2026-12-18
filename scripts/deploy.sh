#!/usr/bin/env bash
# =====================================================
# 校园二手商城 · 服务器端部署脚本（迭代 5）
#
# 用法（在服务器上执行）：
#   ./scripts/deploy.sh               # 拉代码 + 构建后端和前端 + 重启后端 + reload Nginx
#   ./scripts/deploy.sh --backend     # 只更新后端
#   ./scripts/deploy.sh --frontend    # 只更新前端
#   ./scripts/deploy.sh --no-pull     # 用服务器上现有代码，不执行 git 拉取
#
# 前置条件：
#   - 仓库已克隆到 /opt/shop（可用 REPO_DIR 环境变量覆盖）
#   - /etc/shop/shop.env 与 systemd 服务 shop-backend 已就绪
#   - 已安装 git、mvn(JDK17)、node(20.19+/22.12+)、npm、rsync
#
# 注意：脚本执行 git reset --hard，会丢弃服务器上的本地改动，
#       部署机不要在上面手改代码。
# =====================================================
set -euo pipefail

REPO_DIR="${REPO_DIR:-/opt/shop}"
WEB_DIR="${WEB_DIR:-/var/www/shop}"
SERVICE="${SERVICE:-shop-backend}"
BRANCH="${BRANCH:-develop}"
JAR_TARGET="${JAR_TARGET:-/opt/shop/shop-backend.jar}"
HEALTH_URL="${HEALTH_URL:-http://127.0.0.1:8080/actuator/health}"

DO_BACKEND=1
DO_FRONTEND=1
DO_PULL=1

for arg in "$@"; do
  case "$arg" in
    --backend)  DO_FRONTEND=0 ;;
    --frontend) DO_BACKEND=0 ;;
    --no-pull)  DO_PULL=0 ;;
    -h|--help)  sed -n '2,22p' "$0"; exit 0 ;;
    *) echo "[ERROR] 未知参数：$arg（可用：--backend / --frontend / --no-pull）" >&2; exit 1 ;;
  esac
done

log() { printf '\033[1;34m[%s]\033[0m %s\n' "$(date +%H:%M:%S)" "$*"; }
die() { printf '\033[1;31m[ERROR]\033[0m %s\n' "$*" >&2; exit 1; }

[[ -d "$REPO_DIR" ]] || die "仓库目录不存在：$REPO_DIR"
cd "$REPO_DIR"

if [[ $DO_PULL -eq 1 ]]; then
  log "拉取代码：origin/$BRANCH"
  git fetch --prune origin
  git checkout -B "$BRANCH" "origin/$BRANCH"
  log "当前提交：$(git log -1 --oneline)"
fi

if [[ $DO_BACKEND -eq 1 ]]; then
  log "构建后端（跳过测试）"
  ( cd backend && mvn -q -DskipTests package )

  JAR_SRC=$(ls -t backend/target/online-shop-backend-*.jar 2>/dev/null | grep -v sources | head -n1 || true)
  [[ -n "$JAR_SRC" ]] || die "没找到构建产物 backend/target/online-shop-backend-*.jar"
  log "拷贝 jar：$JAR_SRC → $JAR_TARGET"
  cp -f "$JAR_SRC" "$JAR_TARGET"

  log "重启后端服务：$SERVICE"
  sudo systemctl restart "$SERVICE"

  log "等待健康检查：$HEALTH_URL"
  READY=0
  for i in $(seq 1 30); do
    if curl -fsS --max-time 3 "$HEALTH_URL" >/dev/null 2>&1; then
      log "后端已就绪（约 $((i * 2)) 秒）"
      READY=1
      break
    fi
    sleep 2
  done
  if [[ $READY -eq 0 ]]; then
    sudo journalctl -u "$SERVICE" -n 50 --no-pager
    die "后端健康检查超时，请查看上面的日志"
  fi
fi

if [[ $DO_FRONTEND -eq 1 ]]; then
  log "构建前端（Node 需 20.19+ 或 22.12+）"
  ( cd frontend && npm ci --no-audit --no-fund && npm run build )
  [[ -d frontend/dist ]] || die "没找到 frontend/dist"
  command -v rsync >/dev/null || die "缺少 rsync，请先执行 sudo apt install -y rsync"

  log "同步前端：frontend/dist → $WEB_DIR"
  sudo mkdir -p "$WEB_DIR"
  sudo rsync -a --delete frontend/dist/ "$WEB_DIR/"

  log "校验并 reload Nginx"
  sudo nginx -t
  sudo systemctl reload nginx
fi

log "部署完成"
if [[ $DO_BACKEND -eq 1 ]]; then
  printf '  后端健康：%s\n' "$(curl -fsS --max-time 3 "$HEALTH_URL" || echo '不可用')"
fi
printf '  当前提交：%s\n' "$(git log -1 --oneline)"
printf '  站点自检：curl -I http://127.0.0.1/ 与 curl -I http://127.0.0.1/.well-known/acp.json\n'
