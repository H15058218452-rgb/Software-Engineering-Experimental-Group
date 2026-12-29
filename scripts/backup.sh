#!/usr/bin/env bash
# =====================================================
# 校园二手商城 · 数据库与上传目录备份（迭代 5）
#
# 用法：
#   ./scripts/backup.sh                 # 备份到 /var/backups/shop
#   BACKUP_DIR=/data/backup ./scripts/backup.sh
#
# 建议加入 crontab（每天 03:00）：
#   0 3 * * * /opt/shop/scripts/backup.sh >> /var/log/shop-backup.log 2>&1
#
# 恢复（先建临时库演练，不要直接覆盖生产）：
#   gunzip -c /var/backups/shop/2026-12-18.sql.gz | mysql -u shop_app -p shop_restore
# =====================================================
set -euo pipefail

BACKUP_DIR="${BACKUP_DIR:-/var/backups/shop}"
UPLOAD_DIR="${UPLOAD_DIR:-/var/lib/shop/uploads}"
DB_NAME="${DB_NAME:-shop}"
DB_USER="${DB_USER:-shop_app}"
ENV_FILE="${ENV_FILE:-/etc/shop/shop.env}"
KEEP_DAYS="${KEEP_DAYS:-7}"

STAMP=$(date +%F_%H%M)
ok() { printf '\033[1;32m[OK]\033[0m %s\n' "$*"; }

mkdir -p "$BACKUP_DIR" 2>/dev/null || sudo mkdir -p "$BACKUP_DIR"

# 数据库密码优先取环境变量，其次从 shop.env 读，避免在命令行里出现明文
if [[ -z "${MYSQL_PWD:-}" && -r "$ENV_FILE" ]]; then
  MYSQL_PWD=$(grep -E '^SPRING_DATASOURCE_PASSWORD=' "$ENV_FILE" | cut -d= -f2-)
fi
export MYSQL_PWD

mysqldump -u "$DB_USER" \
  --single-transaction --routines --triggers \
  --default-character-set=utf8mb4 \
  "$DB_NAME" | gzip > "$BACKUP_DIR/${DB_NAME}_${STAMP}.sql.gz"
ok "数据库已备份：$BACKUP_DIR/${DB_NAME}_${STAMP}.sql.gz"

if [[ -d "$UPLOAD_DIR" ]]; then
  tar czf "$BACKUP_DIR/uploads_${STAMP}.tar.gz" -C "$(dirname "$UPLOAD_DIR")" "$(basename "$UPLOAD_DIR")"
  ok "上传目录已备份：$BACKUP_DIR/uploads_${STAMP}.tar.gz"
else
  echo "[WARN] 上传目录不存在，跳过：$UPLOAD_DIR"
fi

find "$BACKUP_DIR" -name "${DB_NAME}_*.sql.gz" -mtime +"$KEEP_DAYS" -delete
find "$BACKUP_DIR" -name 'uploads_*.tar.gz' -mtime +"$KEEP_DAYS" -delete
ok "已清理超过 ${KEEP_DAYS} 天的旧备份"

ls -lh "$BACKUP_DIR" | tail -n 5
