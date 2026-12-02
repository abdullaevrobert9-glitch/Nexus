import asyncio
import json
import os
import secrets
import aiosqlite
import bcrypt
from aiohttp import web, WSMsgType

import nova_bot

DB_PATH = "messenger.db"
UPLOAD_DIR = "uploads"
HOST = "0.0.0.0"
PORT = int(os.environ.get("SERVER_PORT", 25029))
MAX_FILE_SIZE = 25 * 1024 * 1024
VERSION = "5.5.0"
PUBLIC_URL = "https://nikeboss-messenger-2.duckdns.org"
MEDIA_TYPES = ("text", "image", "video", "file")
IMAGE_EXT = {".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp"}
VIDEO_EXT = {".mp4", ".webm", ".mov", ".mkv", ".3gp"}
BLOCKED_EXT = {".html", ".htm", ".svg", ".js", ".php", ".xml", ".xhtml"}
INLINE_EXT = IMAGE_EXT | VIDEO_EXT

os.makedirs(UPLOAD_DIR, exist_ok=True)

connected_clients = {}
private_connections = {}


async def init_db():
    async with aiosqlite.connect(DB_PATH) as db:
        await db.execute("""CREATE TABLE IF NOT EXISTS users (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            username TEXT UNIQUE NOT NULL,
            password_hash TEXT NOT NULL,
            nickname TEXT NOT NULL,
            avatar TEXT DEFAULT '👤',
            avatar_url TEXT DEFAULT '',
            is_bot INTEGER DEFAULT 0,
            last_seen DATETIME,
            created_at DATETIME DEFAULT CURRENT_TIMESTAMP
        )""")
        try: await db.execute("ALTER TABLE users ADD COLUMN last_seen DATETIME")
        except Exception: pass
        await db.execute("""CREATE TABLE IF NOT EXISTS sessions (
            token TEXT PRIMARY KEY,
            user_id INTEGER NOT NULL,
            created_at DATETIME DEFAULT CURRENT_TIMESTAMP
        )""")
        await db.execute("""CREATE TABLE IF NOT EXISTS channels (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL,
            description TEXT DEFAULT '',
            icon TEXT DEFAULT '◆',
            is_private INTEGER DEFAULT 0,
            owner_id INTEGER,
            invite_code TEXT UNIQUE,
            created_at DATETIME DEFAULT CURRENT_TIMESTAMP
        )""")
        await db.execute("""CREATE TABLE IF NOT EXISTS channel_members (
            channel_id INTEGER NOT NULL,
            user_id INTEGER NOT NULL,
            joined_at DATETIME DEFAULT CURRENT_TIMESTAMP,
            PRIMARY KEY (channel_id, user_id)
        )""")
        await db.execute("""CREATE TABLE IF NOT EXISTS messages (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            channel_id INTEGER NOT NULL,
            user_id INTEGER NOT NULL,
            text TEXT DEFAULT '',
            msg_type TEXT DEFAULT 'text',
            reply_to_id INTEGER DEFAULT NULL,
            created_at DATETIME DEFAULT CURRENT_TIMESTAMP
        )""")
        try: await db.execute("ALTER TABLE messages ADD COLUMN reply_to_id INTEGER DEFAULT NULL")
        except Exception: pass
        await db.execute("""CREATE TABLE IF NOT EXISTS dialogs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            user1_id INTEGER NOT NULL,
            user2_id INTEGER NOT NULL,
            created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
            UNIQUE(user1_id, user2_id)
        )""")
        await db.execute("""CREATE TABLE IF NOT EXISTS private_messages (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            dialog_id INTEGER NOT NULL,
            sender_id INTEGER NOT NULL,
            text TEXT,
            created_at DATETIME DEFAULT CURRENT_TIMESTAMP
        )""")
        await db.execute("""CREATE TABLE IF NOT EXISTS bots (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            user_id INTEGER NOT NULL,
            bot_token TEXT UNIQUE NOT NULL,
            description TEXT
        )""")
        for stmt in (
            "ALTER TABLE messages ADD COLUMN file_url TEXT DEFAULT ''",
            "ALTER TABLE messages ADD COLUMN file_name TEXT DEFAULT ''",
            "ALTER TABLE private_messages ADD COLUMN msg_type TEXT DEFAULT 'text'",
            "ALTER TABLE private_messages ADD COLUMN file_url TEXT DEFAULT ''",
            "ALTER TABLE private_messages ADD COLUMN file_name TEXT DEFAULT ''",
        ):
            try: await db.execute(stmt)
            except Exception: pass
        cursor = await db.execute("SELECT COUNT(*) FROM channels")
        row = await cursor.fetchone()
        if row[0] == 0:
            await db.execute("INSERT INTO channels (name, description, icon, is_private) VALUES (?, ?, ?, 0)", ("Общий", "Главный канал NikeBoss", "◆"))
        await db.commit()


async def create_user(username, password, nickname):
    if len(username) < 3 or len(username) > 32: return None, "Логин: от 3 до 32 символов"
    if not all(c.isalnum() or c == '_' for c in username): return None, "Логин: только буквы, цифры и _"
    if username.lower() in nova_bot.RESERVED: return None, "Этот логин зарезервирован"
    if len(password) < 6: return None, "Пароль: минимум 6 символов"
    password_hash = bcrypt.hashpw(password.encode(), bcrypt.gensalt()).decode()
    async with aiosqlite.connect(DB_PATH) as db:
        try:
            cursor = await db.execute("INSERT INTO users (username, password_hash, nickname) VALUES (?, ?, ?)", (username.lower(), password_hash, nickname))
            await db.commit()
            return cursor.lastrowid, None
        except aiosqlite.IntegrityError:
            return None, "Этот логин уже занят"


async def check_user(username, password):
    async with aiosqlite.connect(DB_PATH) as db:
        cursor = await db.execute("SELECT id, username, password_hash, nickname FROM users WHERE username = ?", (username.lower(),))
        row = await cursor.fetchone()
    if not row: return None, "Пользователь не найден"
    user_id, uname, password_hash, nickname = row
    if not bcrypt.checkpw(password.encode(), password_hash.encode()): return None, "Неверный пароль"
    return {"id": user_id, "username": uname, "nickname": nickname}, None


async def create_session(user_id):
    token = secrets.token_urlsafe(32)
    async with aiosqlite.connect(DB_PATH) as db:
        await db.execute("INSERT INTO sessions (token, user_id) VALUES (?, ?)", (token, user_id))
        await db.commit()
    return token


async def get_user_by_token(token):
    if not token: return None
    async with aiosqlite.connect(DB_PATH) as db:
        cursor = await db.execute("SELECT u.id, u.username, u.nickname FROM users u JOIN sessions s ON s.user_id = u.id WHERE s.token = ?", (token,))
        row = await cursor.fetchone()
    return {"id": row[0], "username": row[1], "nickname": row[2]} if row else None


async def get_full_user(user_id):
    async with aiosqlite.connect(DB_PATH) as db:
        cursor = await db.execute("SELECT id, username, nickname, COALESCE(avatar, '👤'), COALESCE(avatar_url, ''), COALESCE(last_seen, CURRENT_TIMESTAMP) FROM users WHERE id = ?", (user_id,))
        row = await cursor.fetchone()
    return {"id": row[0], "username": row[1], "nickname": row[2], "avatar": row[3], "avatar_url": row[4], "last_seen": row[5]} if row else None


def clean_reply_id(value):
    try: return int(value) if value else None
    except (TypeError, ValueError): return None


def clean_attachment(data):
    msg_type = str(data.get("msg_type") or "text")
    file_url = str(data.get("file_url") or "")
    file_name = str(data.get("file_name") or "")[:120]
    if msg_type not in MEDIA_TYPES: msg_type = "text"
    if msg_type == "text" or not file_url.startswith(PUBLIC_URL + "/uploads/"):
        return "text", "", ""
    return msg_type, file_url, file_name


async def post_channel_message(user, channel_id, text, reply_to_id=None, msg_type="text", file_url="", file_name=""):
    async with aiosqlite.connect(DB_PATH) as db:
        cursor = await db.execute(
            "INSERT INTO messages (channel_id, user_id, text, msg_type, file_url, file_name, reply_to_id) VALUES (?, ?, ?, ?, ?, ?, ?)",
            (channel_id, user["id"], text, msg_type, file_url, file_name, reply_to_id))
        msg_id = cursor.lastrowid
        await db.execute("UPDATE users SET last_seen = CURRENT_TIMESTAMP WHERE id = ?", (user["id"],))
        await db.commit()
    full = await get_full_user(user["id"])
    await broadcast_to_channel(channel_id, {
        "type": "message", "id": msg_id, "channel_id": channel_id,
        "username": user["username"], "nickname": user["nickname"], "text": text,
        "msg_type": msg_type, "file_url": file_url, "file_name": file_name,
        "avatar": full["avatar"], "avatar_url": full["avatar_url"], "reply_to_id": reply_to_id
    })
    return msg_id


async def get_channel_messages(channel_id, limit=100):
    async with aiosqlite.connect(DB_PATH) as db:
        cursor = await db.execute("""SELECT m.id, m.text, m.created_at, u.username, u.nickname, u.avatar, u.avatar_url, m.reply_to_id,
                                            COALESCE(m.msg_type, 'text'), COALESCE(m.file_url, ''), COALESCE(m.file_name, '')
                                     FROM messages m JOIN users u ON u.id = m.user_id
                                     WHERE m.channel_id = ? ORDER BY m.id DESC LIMIT ?""", (channel_id, limit))
        rows = await cursor.fetchall()
    return web.json_response({"ok": True, "messages": [
        {"id": r[0], "text": r[1], "created_at": r[2], "username": r[3], "nickname": r[4], "avatar": r[5], "avatar_url": r[6],
         "reply_to_id": r[7], "msg_type": r[8], "file_url": r[9], "file_name": r[10]} for r in reversed(rows)
    ]})


async def broadcast_to_channel(channel_id, message: dict):
    clients = connected_clients.get(channel_id)
    if not clients: return
    dead = set()
    for ws in list(clients):
        try: await ws.send_json(message)
        except Exception: dead.add(ws)
    clients.difference_update(dead)


async def websocket_handler(request):
    ws = web.WebSocketResponse(max_msg_size=MAX_FILE_SIZE)
    await ws.prepare(request)
    try: first_msg = await asyncio.wait_for(ws.receive_json(), timeout=10)
    except Exception:
        await ws.close(); return ws
    if first_msg.get("type") != "auth":
        await ws.close(); return ws
    user = await get_user_by_token(first_msg.get("token", ""))
    if not user:
        await ws.close(); return ws

    async with aiosqlite.connect(DB_PATH) as db:
        await db.execute("UPDATE users SET last_seen = CURRENT_TIMESTAMP WHERE id = ?", (user["id"],))
        await db.commit()

    try: channel_id = int(first_msg.get("channel_id", 1))
    except (TypeError, ValueError): channel_id = 1

    if channel_id == 0:
        private_connections.setdefault(user["id"], set()).add(ws)
    else:
        connected_clients.setdefault(channel_id, set()).add(ws)

    try:
        async for msg in ws:
            if msg.type != WSMsgType.TEXT: continue
            try: data = json.loads(msg.data)
            except json.JSONDecodeError: continue
            kind = data.get("type")

            if kind == "message" and channel_id != 0:
                text = (data.get("text") or "").strip()[:2000]
                if not text: continue
                await post_channel_message(user, channel_id, text, clean_reply_id(data.get("reply_to_id")))

            elif kind == "dm":
                try: dialog_id = int(data.get("dialog_id"))
                except (TypeError, ValueError): continue
                text = (data.get("text") or "").strip()[:2000]
                msg_type, file_url, file_name = clean_attachment(data)
                if not text and not file_url: continue
                async with aiosqlite.connect(DB_PATH) as db:
                    cursor = await db.execute("SELECT user1_id, user2_id FROM dialogs WHERE id = ?", (dialog_id,))
                    row = await cursor.fetchone()
                    if not row or user["id"] not in row: continue
                    cursor = await db.execute("SELECT COUNT(*) FROM private_messages WHERE dialog_id = ?", (dialog_id,))
                    first_contact = (await cursor.fetchone())[0] == 0
                    await db.execute("INSERT INTO private_messages (dialog_id, sender_id, text, msg_type, file_url, file_name) VALUES (?, ?, ?, ?, ?, ?)",
                                     (dialog_id, user["id"], text, msg_type, file_url, file_name))
                    await db.commit()
                full = await get_full_user(user["id"])
                payload = {
                    "type": "private", "dialog_id": dialog_id, "text": text,
                    "msg_type": msg_type, "file_url": file_url, "file_name": file_name,
                    "username": user["username"], "nickname": user["nickname"],
                    "avatar": full["avatar"], "avatar_url": full["avatar_url"]
                }
                for uid in set(row):
                    for w in list(private_connections.get(uid, set())):
                        try: await w.send_json(payload)
                        except Exception: pass
                other_id = next((x for x in row if x != user["id"]), None)
                if other_id is not None:
                    if nova_bot.is_nova(other_id):
                        nova_bot.spawn(nova_bot.handle_dm(user, dialog_id, text))
                    elif first_contact:
                        nova_bot.spawn(nova_bot.guardian_check(user, other_id, text, bool(file_url)))
    finally:
        connected_clients.get(channel_id, set()).discard(ws)
        private_connections.get(user["id"], set()).discard(ws)
    return ws


async def push_private(user_ids, payload):
    for uid in set(user_ids):
        for w in list(private_connections.get(uid, set())):
            try: await w.send_json(payload)
            except Exception: pass


def get_token(request): return request.headers.get("Authorization", "").replace("Bearer ", "").strip()


def json_error(message, status=400): return web.json_response({"ok": False, "error": message}, status=status)


async def api_register(request):
    try: data = await request.json()
    except Exception: return json_error("Неверный формат данных")
    username = str(data.get("username", "")).strip()
    password = str(data.get("password", ""))
    nickname = str(data.get("nickname", username)).strip()[:32] or username
    user_id, error = await create_user(username, password, nickname)
    if error: return json_error(error, 400)
    token = await create_session(user_id)
    return web.json_response({"ok": True, "token": token, "user": {"id": user_id, "username": username.lower(), "nickname": nickname}})


async def api_login(request):
    try: data = await request.json()
    except Exception: return json_error("Неверный формат данных")
    username = str(data.get("username", "")).strip()
    password = str(data.get("password", ""))
    if not username or not password: return json_error("Пустые поля")
    user, error = await check_user(username, password)
    if error: return json_error(error, 400)
    token = await create_session(user["id"])
    return web.json_response({"ok": True, "token": token, "user": user})


async def api_me(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    return web.json_response({"ok": True, "user": await get_full_user(user["id"])})


async def api_profile(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    try: data = await request.json()
    except Exception: return json_error("Неверный запрос")
    nickname = str(data.get("nickname") or user["nickname"]).strip()[:32] or user["nickname"]
    username = str(data.get("username") or user["username"]).strip().lower()
    avatar = str(data.get("avatar") or "").strip()[:8]
    if len(username) < 3 or len(username) > 32 or not all(c.isalnum() or c == '_' for c in username):
        return json_error("Логин: 3–32 символа, только буквы, цифры и _")
    if username in nova_bot.RESERVED and username != user["username"]:
        return json_error("Этот логин зарезервирован")
    async with aiosqlite.connect(DB_PATH) as db:
        try:
            await db.execute("UPDATE users SET username = ?, nickname = ?, avatar = ? WHERE id = ?", (username, nickname, avatar, user["id"]))
            await db.commit()
        except aiosqlite.IntegrityError:
            return json_error("Этот логин уже занят")
    return web.json_response({"ok": True, "user": await get_full_user(user["id"])})


async def api_password(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    try: data = await request.json()
    except Exception: return json_error("Неверный запрос")
    old = str(data.get("old_password", ""))
    new = str(data.get("new_password", ""))
    if len(new) < 6: return json_error("Пароль: минимум 6 символов")
    async with aiosqlite.connect(DB_PATH) as db:
        cursor = await db.execute("SELECT password_hash FROM users WHERE id = ?", (user["id"],))
        row = await cursor.fetchone()
        if not row or not bcrypt.checkpw(old.encode(), row[0].encode()):
            return json_error("Неверный текущий пароль", 403)
        new_hash = bcrypt.hashpw(new.encode(), bcrypt.gensalt()).decode()
        await db.execute("UPDATE users SET password_hash = ? WHERE id = ?", (new_hash, user["id"]))
        await db.execute("DELETE FROM sessions WHERE user_id = ? AND token != ?", (user["id"], get_token(request)))
        await db.commit()
    return web.json_response({"ok": True})


async def api_upload_avatar(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    reader = await request.multipart()
    field = await reader.next()
    if field is None or field.name != 'file': return json_error("Файл не найден")
    filename = f"avatar_{user['id']}_{secrets.token_hex(4)}.jpg"
    filepath = os.path.join(UPLOAD_DIR, filename)
    with open(filepath, 'wb') as f:
        while True:
            chunk = await field.read_chunk()
            if not chunk: break
            f.write(chunk)
    avatar_url = f"{PUBLIC_URL}/uploads/{filename}"
    async with aiosqlite.connect(DB_PATH) as db:
        await db.execute("UPDATE users SET avatar_url = ? WHERE id = ?", (avatar_url, user["id"]))
        await db.commit()
    return web.json_response({"ok": True, "avatar_url": avatar_url})


async def api_find(request):
    q = request.query.get("id", "").strip().lstrip("#@").lower()
    async with aiosqlite.connect(DB_PATH) as db:
        if q.isdigit():
            cursor = await db.execute("SELECT id, username, nickname, COALESCE(avatar, '👤'), COALESCE(avatar_url, '') FROM users WHERE id = ?", (int(q),))
        else:
            cursor = await db.execute("SELECT id, username, nickname, COALESCE(avatar, '👤'), COALESCE(avatar_url, '') FROM users WHERE username = ?", (q,))
        row = await cursor.fetchone()
    if not row: return json_error("Пользователь не найден", 404)
    return web.json_response({"ok": True, "user": {"id": row[0], "username": row[1], "nickname": row[2], "avatar": row[3], "avatar_url": row[4]}})


async def api_find_channels(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    q = request.query.get("q", "").strip().lower()
    code = request.query.get("code", "").strip()
    async with aiosqlite.connect(DB_PATH) as db:
        if code:
            cursor = await db.execute("SELECT id, name, description, icon, is_private, invite_code, owner_id FROM channels WHERE invite_code = ?", (code,))
        elif q:
            cursor = await db.execute("SELECT id, name, description, icon, is_private, invite_code, owner_id FROM channels WHERE is_private = 0 AND name LIKE ?", (f"%{q}%",))
        else:
            cursor = await db.execute("SELECT id, name, description, icon, is_private, invite_code, owner_id FROM channels WHERE is_private = 0 LIMIT 20")
        rows = await cursor.fetchall()
    result = []
    for r in rows:
        if r[4] == 1 and code != r[5]: continue
        result.append({"id": r[0], "name": r[1], "description": r[2], "icon": r[3], "is_private": r[4], "invite_code": r[5] if (r[6] == user["id"] or code == r[5]) else None, "owner_id": r[6]})
    return web.json_response({"ok": True, "channels": result})


async def api_find_messages(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    q = request.query.get("q", "").strip()
    if not q: return web.json_response({"ok": True, "messages": []})
    async with aiosqlite.connect(DB_PATH) as db:
        cursor = await db.execute("""SELECT m.id, m.text, u.username, u.nickname, m.channel_id, c.name
                                     FROM messages m
                                     JOIN users u ON u.id = m.user_id
                                     JOIN channels c ON c.id = m.channel_id
                                     WHERE m.text LIKE ?
                                       AND (c.is_private = 0 OR c.id IN (SELECT channel_id FROM channel_members WHERE user_id = ?))
                                     ORDER BY m.id DESC LIMIT 30""", (f"%{q}%", user["id"]))
        rows = await cursor.fetchall()
    return web.json_response({"ok": True, "messages": [
        {"id": r[0], "text": r[1], "username": r[2], "nickname": r[3], "channel_id": r[4], "channel_name": r[5]} for r in rows
    ]})


async def api_join_channel(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    try: data = await request.json()
    except Exception: return json_error("Неверный запрос")
    code = str(data.get("code", "")).strip()
    channel_id = data.get("channel_id")
    async with aiosqlite.connect(DB_PATH) as db:
        row = None
        if code:
            cursor = await db.execute("SELECT id FROM channels WHERE invite_code = ?", (code,))
            row = await cursor.fetchone()
        if row:
            channel_id = row[0]
        elif channel_id:
            cursor = await db.execute("SELECT id, is_private, owner_id FROM channels WHERE id = ?", (channel_id,))
            ch = await cursor.fetchone()
            if not ch: return json_error("Канал не найден", 404)
            if ch[1] == 1 and ch[2] != user["id"]: return json_error("Приватный канал: нужен код", 403)
        else:
            return json_error("Неверный код канала", 404)
        await db.execute("INSERT OR IGNORE INTO channel_members (channel_id, user_id) VALUES (?, ?)", (channel_id, user["id"]))
        await db.commit()
    return web.json_response({"ok": True, "channel_id": channel_id})


async def api_create_channel(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    try: data = await request.json()
    except Exception: return json_error("Неверный запрос")
    name = str(data.get("name", "")).strip()[:32]
    desc = str(data.get("description", "")).strip()[:100]
    icon = str(data.get("icon", "◆")).strip()[:4]
    try: is_private = 1 if int(data.get("is_private", 0)) else 0
    except (TypeError, ValueError): is_private = 0
    if not name: return json_error("Введи название канала")
    invite_code = str(secrets.randbelow(900000) + 100000) if is_private else None
    async with aiosqlite.connect(DB_PATH) as db:
        cursor = await db.execute("INSERT INTO channels (name, description, icon, owner_id, is_private, invite_code) VALUES (?, ?, ?, ?, ?, ?)", (name, desc, icon, user["id"], is_private, invite_code))
        channel_id = cursor.lastrowid
        await db.execute("INSERT INTO channel_members (channel_id, user_id) VALUES (?, ?)", (channel_id, user["id"]))
        await db.commit()
    return web.json_response({"ok": True, "channel": {"id": channel_id, "name": name, "description": desc, "icon": icon, "invite_code": invite_code, "is_private": is_private}})


async def api_add_channel_admin(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    try: channel_id = int(request.match_info["channel_id"])
    except (KeyError, ValueError): return json_error("Неверный канал")
    try: data = await request.json()
    except Exception: return json_error("Неверный запрос")
    async with aiosqlite.connect(DB_PATH) as db:
        cursor = await db.execute("SELECT owner_id FROM channels WHERE id = ?", (channel_id,))
        row = await cursor.fetchone()
        if not row or row[0] != user["id"]: return json_error("Только владелец может назначать админов", 403)
        target_username = str(data.get("username", "")).strip().lstrip("@").lower()
        cursor = await db.execute("SELECT id FROM users WHERE username = ?", (target_username,))
        target = await cursor.fetchone()
        if not target: return json_error("Пользователь не найден", 404)
        await db.execute("INSERT OR IGNORE INTO channel_members (channel_id, user_id) VALUES (?, ?)", (channel_id, target[0]))
        await db.commit()
    return web.json_response({"ok": True, "message": f"@{target_username} назначен админом"})


async def api_channel_messages(request):
    try: channel_id = int(request.match_info["channel_id"])
    except (KeyError, ValueError): return json_error("Неверный канал")
    return await get_channel_messages(channel_id)


async def api_send_channel_message(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    try: channel_id = int(request.match_info["channel_id"])
    except (KeyError, ValueError): return json_error("Неверный канал")
    try: data = await request.json()
    except Exception: return json_error("Неверный запрос")
    text = str(data.get("text") or "").strip()[:2000]
    msg_type, file_url, file_name = clean_attachment(data)
    if not text and not file_url: return json_error("Пустое сообщение")
    async with aiosqlite.connect(DB_PATH) as db:
        cursor = await db.execute("SELECT is_private FROM channels WHERE id = ?", (channel_id,))
        ch = await cursor.fetchone()
        if not ch: return json_error("Канал не найден", 404)
        if ch[0] == 1:
            cursor = await db.execute("SELECT 1 FROM channel_members WHERE channel_id = ? AND user_id = ?", (channel_id, user["id"]))
            if not await cursor.fetchone(): return json_error("Нет доступа", 403)
    msg_id = await post_channel_message(user, channel_id, text, clean_reply_id(data.get("reply_to_id")), msg_type, file_url, file_name)
    return web.json_response({"ok": True, "id": msg_id})


async def api_channel_info(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    try: channel_id = int(request.match_info["channel_id"])
    except (KeyError, ValueError): return json_error("Неверный канал")
    async with aiosqlite.connect(DB_PATH) as db:
        cursor = await db.execute("SELECT id, name, description, icon, owner_id, invite_code, is_private FROM channels WHERE id = ?", (channel_id,))
        ch = await cursor.fetchone()
        if not ch: return json_error("Канал не найден", 404)
        cursor = await db.execute("SELECT id, username, nickname FROM users WHERE id = ?", (ch[4],))
        owner = await cursor.fetchone()
        cursor = await db.execute("SELECT COUNT(*) FROM channel_members WHERE channel_id = ?", (channel_id,))
        members_count = (await cursor.fetchone())[0]
    return web.json_response({"ok": True, "channel": {
        "id": ch[0], "name": ch[1], "description": ch[2], "icon": ch[3],
        "owner_id": ch[4], "invite_code": ch[5] if ch[4] == user["id"] else None, "is_private": ch[6],
        "members_count": members_count,
        "owner": {"id": owner[0], "username": owner[1], "nickname": owner[2]} if owner else None
    }})


async def api_update_channel(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    try: channel_id = int(request.match_info["channel_id"])
    except (KeyError, ValueError): return json_error("Неверный канал")
    try: data = await request.json()
    except Exception: return json_error("Неверный запрос")
    async with aiosqlite.connect(DB_PATH) as db:
        cursor = await db.execute("SELECT owner_id FROM channels WHERE id = ?", (channel_id,))
        row = await cursor.fetchone()
        if not row or row[0] != user["id"]: return json_error("Только владелец может менять канал", 403)
        name = str(data.get("name", "")).strip()[:32]
        desc = str(data.get("description", "")).strip()[:100]
        if name:
            await db.execute("UPDATE channels SET name = ?, description = ? WHERE id = ?", (name, desc, channel_id))
            await db.commit()
    return web.json_response({"ok": True, "message": "Канал обновлён"})


async def api_delete_channel(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    try: channel_id = int(request.match_info["channel_id"])
    except (KeyError, ValueError): return json_error("Неверный канал")
    async with aiosqlite.connect(DB_PATH) as db:
        cursor = await db.execute("SELECT owner_id FROM channels WHERE id = ?", (channel_id,))
        row = await cursor.fetchone()
        if not row or row[0] != user["id"]: return json_error("Только владелец может удалить канал", 403)
        await db.execute("DELETE FROM messages WHERE channel_id = ?", (channel_id,))
        await db.execute("DELETE FROM channel_members WHERE channel_id = ?", (channel_id,))
        await db.execute("DELETE FROM channels WHERE id = ?", (channel_id,))
        await db.commit()
    return web.json_response({"ok": True, "message": "Канал удалён"})


async def get_or_create_dialog(user_id, other_id):
    a, b = sorted((int(user_id), int(other_id)))
    async with aiosqlite.connect(DB_PATH) as db:
        cursor = await db.execute("SELECT id FROM dialogs WHERE user1_id = ? AND user2_id = ?", (a, b))
        row = await cursor.fetchone()
        if row: return row[0]
        cursor = await db.execute("INSERT INTO dialogs (user1_id, user2_id) VALUES (?, ?)", (a, b))
        await db.commit()
        return cursor.lastrowid


async def api_open_dialog(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    try: data = await request.json()
    except Exception: return json_error("Неверный запрос")
    try: other_id = int(data.get("user_id"))
    except (TypeError, ValueError): return json_error("Неверный ID")
    if other_id == user["id"]: return json_error("Нельзя открыть диалог с собой")
    other = await get_full_user(other_id)
    if not other: return json_error("Пользователь не найден", 404)
    dialog_id = await get_or_create_dialog(user["id"], other_id)
    return web.json_response({"ok": True, "dialog_id": dialog_id, "dialog": {"id": dialog_id, "user": other, "last_text": ""}})


async def api_dialogs(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    await nova_bot.ensure_dialog(user["id"])
    items = []
    async with aiosqlite.connect(DB_PATH) as db:
        cursor = await db.execute("SELECT id, user1_id, user2_id FROM dialogs WHERE user1_id = ? OR user2_id = ?", (user["id"], user["id"]))
        rows = await cursor.fetchall()
        for did, u1, u2 in rows:
            partner_id = u2 if u1 == user["id"] else u1
            cursor = await db.execute("SELECT id, username, nickname, COALESCE(avatar, '👤'), COALESCE(avatar_url, '') FROM users WHERE id = ?", (partner_id,))
            p = await cursor.fetchone()
            if not p: continue
            cursor = await db.execute("SELECT id, text, COALESCE(msg_type, 'text') FROM private_messages WHERE dialog_id = ? ORDER BY id DESC LIMIT 1", (did,))
            last = await cursor.fetchone()
            if last:
                last_text = (last[1] or "")[:80]
                if not last_text and last[2] != "text": last_text = "📎 Вложение"
            else:
                last_text = ""
            items.append(((1 if nova_bot.is_nova(partner_id) else 0, last[0] if last else 0, did), {"id": did, "user": {"id": p[0], "username": p[1], "nickname": p[2], "avatar": p[3], "avatar_url": p[4]}, "last_text": last_text}))
    items.sort(key=lambda x: x[0], reverse=True)
    return web.json_response({"ok": True, "dialogs": [d for _, d in items]})


async def api_dialog_messages(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    try: dialog_id = int(request.match_info["dialog_id"])
    except (KeyError, ValueError): return json_error("Неверный диалог")
    async with aiosqlite.connect(DB_PATH) as db:
        cursor = await db.execute("SELECT user1_id, user2_id FROM dialogs WHERE id = ?", (dialog_id,))
        row = await cursor.fetchone()
        if not row or user["id"] not in row: return json_error("Нет доступа", 403)
        cursor = await db.execute("""SELECT m.id, m.text, m.created_at, u.username, u.nickname, u.avatar, u.avatar_url,
                                            COALESCE(m.msg_type, 'text'), COALESCE(m.file_url, ''), COALESCE(m.file_name, '')
                                     FROM private_messages m JOIN users u ON u.id = m.sender_id
                                     WHERE m.dialog_id = ? ORDER BY m.id DESC LIMIT 100""", (dialog_id,))
        rows = await cursor.fetchall()
    return web.json_response({"ok": True, "messages": [
        {"id": r[0], "text": r[1] or "", "created_at": r[2], "username": r[3], "nickname": r[4], "avatar": r[5], "avatar_url": r[6],
         "msg_type": r[7], "file_url": r[8], "file_name": r[9]} for r in reversed(rows)
    ]})


async def api_upload(request):
    user = await get_user_by_token(get_token(request))
    if not user: return json_error("Не авторизован", 401)
    reader = await request.multipart()
    field = await reader.next()
    if field is None or field.name != "file": return json_error("Файл не найден")
    orig = os.path.basename(field.filename or "file")[:120]
    ext = os.path.splitext(orig)[1].lower()
    if len(ext) > 10 or not ext[1:].isalnum(): ext = ""
    if ext in BLOCKED_EXT: ext = ".bin"
    filename = f"f{user['id']}_{secrets.token_hex(8)}{ext}"
    filepath = os.path.join(UPLOAD_DIR, filename)
    size = 0
    too_big = False
    with open(filepath, "wb") as f:
        while True:
            chunk = await field.read_chunk()
            if not chunk: break
            size += len(chunk)
            if size > MAX_FILE_SIZE:
                too_big = True
                break
            f.write(chunk)
    if too_big:
        os.remove(filepath)
        return json_error("Файл больше 25 МБ", 413)
    kind = "image" if ext in IMAGE_EXT else "video" if ext in VIDEO_EXT else "file"
    return web.json_response({"ok": True, "url": f"{PUBLIC_URL}/uploads/{filename}", "name": orig, "type": kind})


async def upload_handler(request):
    name = os.path.basename(request.match_info["filename"])
    path = os.path.join(UPLOAD_DIR, name)
    if not os.path.isfile(path): return web.Response(status=404)
    ext = os.path.splitext(name)[1].lower()
    headers = {"X-Content-Type-Options": "nosniff"}
    if ext not in INLINE_EXT:
        headers["Content-Disposition"] = "attachment"
    return web.FileResponse(path, headers=headers)


async def index_handler(request):
    return web.Response(text=f"NikeBoss Messenger v{VERSION} running")


async def health_handler(request):
    return web.json_response({"status": "ok", "version": VERSION})


async def main():
    await init_db()
    nova_bot.setup(DB_PATH, push_private, VERSION)
    await nova_bot.init()
    app = web.Application(client_max_size=MAX_FILE_SIZE + 1024 * 1024)

    app.router.add_get("/", index_handler)
    app.router.add_get("/health", health_handler)
    app.router.add_get("/uploads/{filename}", upload_handler)
    app.router.add_get("/ws", websocket_handler)

    app.router.add_post("/api/register", api_register)
    app.router.add_post("/api/login", api_login)
    app.router.add_get("/api/me", api_me)
    app.router.add_post("/api/profile", api_profile)
    app.router.add_post("/api/password", api_password)
    app.router.add_post("/api/upload_avatar", api_upload_avatar)
    app.router.add_post("/api/upload", api_upload)
    app.router.add_get("/api/find", api_find)
    app.router.add_get("/api/find/channels", api_find_channels)
    app.router.add_get("/api/find/messages", api_find_messages)
    app.router.add_post("/api/channels/join", api_join_channel)
    app.router.add_post("/api/channels/create", api_create_channel)
    app.router.add_post("/api/channels/{channel_id}/admins", api_add_channel_admin)
    app.router.add_get("/api/channels/{channel_id}/messages", api_channel_messages)
    app.router.add_post("/api/channels/{channel_id}/messages", api_send_channel_message)
    app.router.add_get("/api/channels/{channel_id}/info", api_channel_info)
    app.router.add_post("/api/channels/{channel_id}/update", api_update_channel)
    app.router.add_post("/api/channels/{channel_id}/delete", api_delete_channel)
    app.router.add_post("/api/dialogs", api_open_dialog)
    app.router.add_get("/api/dialogs", api_dialogs)
    app.router.add_get("/api/dialogs/{dialog_id}/messages", api_dialog_messages)

    runner = web.AppRunner(app)
    await runner.setup()
    site = web.TCPSite(runner, HOST, PORT)
    await site.start()
    print(f"=== NikeBoss Messenger v{VERSION} ===")
    print("Сервер запущен на https://nikeboss-messenger-2.duckdns.org")
    while True:
        await asyncio.sleep(3600)


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        print("\nОстановлено.")