#!/usr/bin/env bash
# Один раз создаёт постоянный ключ подписи APK. Termux: pkg install openjdk-17
set -euo pipefail
OUT="${1:-$HOME/nikeboss.jks}"
[ -e "$OUT" ] && { echo "Файл уже есть: $OUT (не перезаписываю)"; exit 1; }
keytool -genkeypair -keystore "$OUT" -storetype PKCS12 -alias nikeboss \
  -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=NikeBoss, O=NikeBoss, C=RU"
base64 -w0 "$OUT" > "$OUT.b64" 2>/dev/null || base64 "$OUT" | tr -d '\n' > "$OUT.b64"
echo
echo "GitHub: репозиторий → Settings → Secrets and variables → Actions → New repository secret"
echo "  NIKEBOSS_KEYSTORE_B64  = всё содержимое файла $OUT.b64"
echo "  NIKEBOSS_KEYSTORE_PASS = пароль, который ты только что ввёл"
echo "Сохрани $OUT в надёжном месте и не добавляй в Git."
