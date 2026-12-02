# Nexus Messenger
Android-мессенджер (Kotlin, Jetpack Compose) + сервер (aiohttp) с ИИ-ассистентом Nova и терминалом KNOX.
- `app/` — приложение; `app/.../knox/` — терминал Nexus KNOX
- `server/` — сервер: `main.py`, `nova_bot.py`, `nova.env.example` (ключи в Git не кладутся)
- `.github/workflows/build.yml` — сборка APK при каждом push в main (Actions → Artifacts → Nexus-Release-APK)
- `tools/make_keystore.sh` — постоянный ключ подписи (секреты NIKEBOSS_KEYSTORE_B64 и NIKEBOSS_KEYSTORE_PASS)
