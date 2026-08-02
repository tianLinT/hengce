#!/usr/bin/env bash
set -euo pipefail

if [[ "${EUID}" -ne 0 ]]; then
  echo "Please run with sudo: sudo bash init-server.sh"
  exit 1
fi

export DEBIAN_FRONTEND=noninteractive
apt-get update
apt-get install -y ca-certificates curl gnupg ufw docker.io docker-compose-v2

mkdir -p /etc/docker
if [[ ! -s /etc/docker/daemon.json ]]; then
  cat > /etc/docker/daemon.json <<'EOF'
{
  "registry-mirrors": [
    "https://mirror.ccs.tencentyun.com",
    "https://docker.m.daocloud.io"
  ]
}
EOF
fi

systemctl daemon-reload
systemctl enable --now docker
systemctl restart docker
usermod -aG docker "${SUDO_USER:-ubuntu}"

if [[ "$(swapon --show --noheadings | wc -l)" -eq 0 ]]; then
  fallocate -l 4G /swapfile
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

ufw allow 22/tcp
ufw allow 80/tcp
ufw allow 443/tcp
ufw --force enable

mkdir -p /opt/hengce-quant
chown -R "${SUDO_USER:-ubuntu}:${SUDO_USER:-ubuntu}" /opt/hengce-quant

echo "Server initialization completed. Log out and reconnect once so the docker group takes effect."
