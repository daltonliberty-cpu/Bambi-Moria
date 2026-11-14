import base64
import hashlib
import json
import os
import re
import sqlite3
import sys
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path
from datetime import datetime

REPO = "Maniac2017/Mipal2025"
API = f"https://api.github.com/repos/{REPO}"
STATE = Path(".moria-watch-state")
DB_OLD = STATE / "previous.sqlite"
DB_NEW = STATE / "current.sqlite"
HEADER = base64.b64decode(
    "UEsDBBQAAAAIAKJchVngR+RlsfTRAQBwSwUMAAAAc2V0dGluZ3MueG1s"
)
MAX_SNAPSHOT = 128 * 1024 * 1024
MAX_DATABASE = 512 * 1024 * 1024

def request(url, binary=False):
    req = urllib.request.Request(
        url,
        headers={
            "Accept": "application/vnd.github+json",
            "User-Agent": "Dplus-Moria-Watcher"
        }
    )
    with urllib.request.urlopen(req, timeout=60) as response:
        return response.read() if binary else json.loads(response.read())

def git_blob_sha(data):
    return hashlib.sha1(
        b"blob " + str(len(data)).encode() + b"\0" + data
    ).hexdigest()

def version_key(value):
    return tuple(int(x) for x in re.split(r"[._]", value))

def discover():
    files = request(f"{API}/contents")
    snapshots = []
    for item in files:
        match = re.fullmatch(r"moria_(\d+(?:[._]\d+)+)\.zm3", item["name"])
        if match:
            snapshots.append((version_key(match.group(1)), match.group(1), item))
    if not snapshots:
        raise RuntimeError("GitHub no publica ningún snapshot Moria")

    _, version, snapshot_item = max(snapshots, key=lambda x: x[0])
    prefix = re.compile(rf"moria_{re.escape(version)}\.up(\d+)$")

    patches = []
    for item in files:
        match = prefix.fullmatch(item["name"])
        if match:
            patches.append((int(match.group(1)), item))
    patches.sort(key=lambda x: x[0])

    def commit_date(name):
        encoded = urllib.parse.quote(name)
        commits = request(f"{API}/commits?path={encoded}&page=1&per_page=1")
        if not commits:
            raise RuntimeError(f"No se encuentra el commit de {name}")
        return commits[0]["commit"]["committer"]["date"]

    snapshot = {
        **snapshot_item,
        "modifiedAt": commit_date(snapshot_item["name"])
    }
    for _, item in patches:
        item["modifiedAt"] = commit_date(item["name"])

    return snapshot, patches


def remote_fingerprint():
    files = request(f"{API}/contents")
    snapshots = []

    for item in files:
        match = re.fullmatch(r"moria_(\d+(?:[._]\d+)+)\.zm3", item["name"])
        if match:
            snapshots.append((version_key(match.group(1)), match.group(1), item))

    if not snapshots:
        raise RuntimeError("GitHub no publica ning?n snapshot Moria")

    _, version, snapshot = max(snapshots, key=lambda x: x[0])
    prefix = re.compile(rf"moria_{re.escape(version)}\.up(\d+)$")
    patches = []

    for item in files:
        match = prefix.fullmatch(item["name"])
        if match:
            patches.append((int(match.group(1)), item))

    patches.sort(key=lambda x: x[0])
    raw = snapshot["sha"] + "|" + "|".join(item["sha"] for _, item in patches)
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()

def download_verified(item):
    data = request(item["download_url"], binary=True)
    if git_blob_sha(data) != item["sha"]:
        raise RuntimeError(f"SHA de GitHub incorrecto: {item['name']}")
    return data

def percent_decode(payload):
    output = bytearray()
    index = 0
    while index < len(payload):
        if payload[index] == 37 and index + 2 < len(payload):
            try:
                output.append(int(payload[index + 1:index + 3], 16))
                index += 3
                continue
            except ValueError:
                pass
        output.append(payload[index])
        index += 1
    return bytes(output)

def decode_patch(payload):
    raw = percent_decode(payload)
    raw = raw.strip().replace(b"?", b"")
    plain = raw.decode("utf-8-sig").lstrip(" \t\r\n")
    if re.match(r"(?is)^(INSERT|UPDATE|DELETE|CREATE|ALTER|DROP|REPLACE|BEGIN|WITH)\s", plain):
        return plain

    padding = (4 - len(raw) % 4) % 4
    padded_length = len(raw) + padding
    split = padded_length // 4
    transformed = bytearray(padded_length)

    for index in range(split):
        transformed[index] = raw[split - 1 - index]
    for index in range(split, len(raw)):
        transformed[split + len(raw) - 1 - index] = raw[index]
    for index in range(padding):
        transformed[len(raw) + index] = ord("=")

    try:
        sql = base64.b64decode(bytes(transformed), validate=True).decode("utf-8")
    except Exception as error:
        raise RuntimeError("Parche p3b64 no válido") from error
    if len(sql.strip()) <= 10:
        raise RuntimeError("El parche no contiene SQL válido")
    return sql

def split_sql(sql):
    # Separación respetando literales, identificadores y comentarios SQL.
    result, current = [], []
    single = double = backtick = bracket = line_comment = block_comment = False
    i = 0
    while i < len(sql):
        c = sql[i]
        n = sql[i + 1] if i + 1 < len(sql) else ""

        if line_comment:
            current.append(c)
            if c == "\n":
                line_comment = False
            i += 1
            continue
        if block_comment:
            current.append(c)
            if c == "*" and n == "/":
                current.append("/")
                i += 2
                block_comment = False
            else:
                i += 1
            continue
        if not (single or double or backtick or bracket):
            if c == "-" and n == "-":
                current.extend("--")
                i += 2
                line_comment = True
                continue
            if c == "/" and n == "*":
                current.extend("/*")
                i += 2
                block_comment = True
                continue

        if single and c == "'" and n == "'":
            current.extend("''")
            i += 2
            continue
        if double and c == '"' and n == '"':
            current.extend('""')
            i += 2
            continue
        if backtick and c == "`" and n == "`":
            current.extend("``")
            i += 2
            continue

        if c == "'" and not (double or backtick or bracket):
            single = not single
        elif c == '"' and not (single or backtick or bracket):
            double = not double
        elif c == "`" and not (single or double or bracket):
            backtick = not backtick
        elif c == "[" and not (single or double or backtick):
            bracket = True
        elif c == "]" and bracket:
            bracket = False
        elif c == ";" and not (single or double or backtick or bracket):
            statement = "".join(current).strip()
            if statement:
                result.append(statement)
            current = []
            i += 1
            continue
        current.append(c)
        i += 1

    if single or double or backtick or bracket or block_comment:
        raise RuntimeError("Sentencia SQL incompleta en parche Moria")
    tail = "".join(current).strip()
    if tail:
        result.append(tail)
    return result

def validate_statement(statement):
    s = re.sub(r"\s+", " ", statement.strip())
    insert = re.match(
        r"""(?is)^INSERT\s+(?:OR\s+REPLACE\s+)?INTO\s+['"`]?(?:pelis|series|enlaces_pelis|enlaces_series|version)['"`]?\b""",
        s
    )
    version_delete = re.match(
        r"""(?is)^DELETE\s+FROM\s+[`"']?version[`"']?(?:\s|$)""", s
    )
    link_delete = re.fullmatch(
        r"""(?is)DELETE\s+FROM\s+[`"']?(?:enlaces_pelis|enlaces_series)[`"']?\s+WHERE\s+link\s*=\s*(?:'[^']*'|"[^"]*"|\?)""",
        s
    )
    if not (insert or version_delete or link_delete):
        raise RuntimeError(f"Operación SQL no permitida: {s[:100]}")

def build_database(snapshot, patches):
    archive = download_verified(snapshot)
    if len(archive) > MAX_SNAPSHOT:
        raise RuntimeError("Snapshot supera el límite de 128 MB")

    temp_zip = STATE / "snapshot.zip"
    temp_zip.write_bytes(HEADER + archive)
    with zipfile.ZipFile(temp_zip) as z:
        names = z.namelist()
        if names != ["settings.xml"]:
            raise RuntimeError(f"Contenido inesperado en snapshot: {names}")
        data = z.read("settings.xml")

    if len(data) > MAX_DATABASE or not data.startswith(b"SQLite format 3\0"):
        raise RuntimeError("El snapshot no contiene una base SQLite válida")
    DB_NEW.write_bytes(data)
    temp_zip.unlink(missing_ok=True)

    applicable = [
        p for _, p in patches
        if p["modifiedAt"] > snapshot["modifiedAt"]
    ]
    numbers = [int(re.search(r"\.up(\d+)$", p["name"]).group(1)) for p in applicable]
    if len(numbers) != len(set(numbers)):
        raise RuntimeError("Hay números de parche duplicados")
    for a, b in zip(numbers, numbers[1:]):
        if b != a + 1:
            raise RuntimeError(f"Falta un parche entre up{a} y up{b}")

    db = sqlite3.connect(DB_NEW)
    try:
        for patch in applicable:
            sql = decode_patch(download_verified(patch))
            statements = split_sql(sql)
            if not statements:
                raise RuntimeError(f"Parche vacío: {patch['name']}")
            for statement in statements:
                validate_statement(statement)
            db.execute("BEGIN")
            try:
                for statement in statements:
                    db.execute(statement)
                db.commit()
            except Exception:
                db.rollback()
                raise

        if db.execute("PRAGMA quick_check").fetchone()[0] != "ok":
            raise RuntimeError("SQLite quick_check ha fallado")

        required = {
            "pelis": {
                "tmdb", "titulo", "plot", "poster", "fondo", "categoria",
                "genero", "duration", "updated", "mpaa", "fecha", "trailer",
                "clearlogo", "rating"
            },
            "series": {
                "tmdb", "titulo", "plot", "poster", "fondo", "categoria",
                "genero", "updated", "mpaa", "fecha", "trailer",
                "clearlogo", "rating"
            },
            "enlaces_pelis": {
                "link", "tmdb", "calidad", "audio", "info", "updated"
            },
            "enlaces_series": {
                "link", "tmdb", "temporada", "episodio", "calidad",
                "audio", "info", "updated"
            },
        }
        for table, columns in required.items():
            actual = {row[1] for row in db.execute(f"PRAGMA table_info({table})")}
            if not columns.issubset(actual):
                raise RuntimeError(f"Faltan columnas en {table}: {columns - actual}")
    finally:
        db.close()

    return len(applicable)

def rows(db, table, order):
    connection = sqlite3.connect(db)
    connection.row_factory = sqlite3.Row
    try:
        return {
            str(row[order]): dict(row)
            for row in connection.execute(f"SELECT * FROM {table}")
        }
    finally:
        connection.close()

def compare_databases():
    changes = []

    old_movies = rows(DB_OLD, "pelis", "tmdb")
    new_movies = rows(DB_NEW, "pelis", "tmdb")
    old_series = rows(DB_OLD, "series", "tmdb")
    new_series = rows(DB_NEW, "series", "tmdb")

    for label, old, new in [
        ("Pel?cula", old_movies, new_movies),
        ("Serie", old_series, new_series),
    ]:
        for ident in new.keys() - old.keys():
            changes.append(f"? {label} nueva: {new[ident].get('titulo') or ident}")
        for ident in old.keys() - new.keys():
            changes.append(f"? {label} retirada: {old[ident].get('titulo') or ident}")
        for ident in new.keys() & old.keys():
            if new[ident] != old[ident]:
                changes.append(f"?? {label} modificada: {new[ident].get('titulo') or ident}")

    def link_description(item, kind, catalogue):
        tmdb = str(item.get("tmdb", ""))
        title = catalogue.get(tmdb, {}).get("titulo") or f"TMDB {tmdb}"

        if kind == "series":
            season = item.get("temporada")
            episode = item.get("episodio")
            location = ""
            if season is not None or episode is not None:
                location = f" ? T{season if season is not None else '?'} E{episode if episode is not None else '?'}"
            label = f"Serie: {title}{location}"
        else:
            label = f"Pel?cula: {title}"

        details = []
        quality = item.get("calidad")
        audio = item.get("audio")
        if quality:
            details.append(str(quality))
        if audio:
            details.append(str(audio))
        if details:
            label += f" ({' / '.join(details)})"
        return label

    for table, kind, label, catalogue_old, catalogue_new in [
        ("enlaces_pelis", "pelicula", "Enlace de pel?cula", old_movies, new_movies),
        ("enlaces_series", "series", "Enlace de serie", old_series, new_series),
    ]:
        old = rows(DB_OLD, table, "link")
        new = rows(DB_NEW, table, "link")

        for ident in new.keys() - old.keys():
            description = link_description(new[ident], kind, catalogue_new)
            changes.append(f"?? {label} a?adido: {description}")

        for ident in old.keys() - new.keys():
            description = link_description(old[ident], kind, catalogue_old)
            changes.append(f"? {label} eliminado: {description}")

        for ident in new.keys() & old.keys():
            if new[ident] != old[ident]:
                description = link_description(new[ident], kind, catalogue_new)
                changes.append(f"?? {label} modificado: {description}")

    return changes

def send_telegram(messages):
    token = os.environ.get("TELEGRAM_BOT_TOKEN", "")
    chat = os.environ.get("TELEGRAM_CHAT_ID", "")
    if not token or not chat:
        raise RuntimeError("Faltan los secretos TELEGRAM_BOT_TOKEN o TELEGRAM_CHAT_ID")
    text = "📡 Novedades detectadas en Moria:\n\n" + "\n".join(messages[:60])
    if len(messages) > 60:
        text += f"\n… y {len(messages) - 60} cambios más."
    if len(text) > 3900:
        text = text[:3850] + "\n… (lista abreviada)"
    payload = urllib.parse.urlencode({"chat_id": chat, "text": text}).encode()
    req = urllib.request.Request(
        f"https://api.telegram.org/bot{token}/sendMessage",
        data=payload
    )
    response = request_telegram(req)
    if not response.get("ok"):
        raise RuntimeError("Telegram no confirmó el envío")

def request_telegram(req):
    with urllib.request.urlopen(req, timeout=30) as response:
        return json.loads(response.read())

def main():
    STATE.mkdir(exist_ok=True)

    snapshot, patches = discover()
    fingerprint_raw = snapshot["sha"] + "|" + "|".join(
        p["sha"] for _, p in patches
    )
    fingerprint = fingerprint_raw

    fingerprint_file = STATE / "fingerprint.txt"
    old_fingerprint = (
        fingerprint_file.read_text(encoding="utf-8").strip()
        if fingerprint_file.exists() else ""
    )

    if DB_OLD.exists() and fingerprint == old_fingerprint:
        print("Moria no ha cambiado. No se descarga ni reconstruye el cat?logo.")
        return

    patch_count = build_database(snapshot, patches)

    if not DB_OLD.exists():
        DB_NEW.replace(DB_OLD)
        fingerprint_file.write_text(fingerprint, encoding="utf-8")
        print("Primera ejecuci?n: cat?logo base guardado. No se env?an avisos.")
        return

    changes = compare_databases()
    if changes:
        send_telegram(changes)
        print(f"Telegram: aviso enviado con {len(changes)} cambios.")
    else:
        print("Cambi? la revisi?n, pero no hay cambios visibles en las tablas del cat?logo.")

    DB_OLD.unlink(missing_ok=True)
    DB_NEW.replace(DB_OLD)
    fingerprint_file.write_text(fingerprint, encoding="utf-8")
    print(f"Revisi?n procesada. Parches aplicados: {patch_count}")

if __name__ == "__main__":
    try:
        if len(sys.argv) > 1 and sys.argv[1] == "--fingerprint":
            print(remote_fingerprint())
        else:
            main()
    except Exception as error:
        print(f"ERROR: {error}", file=sys.stderr)
        sys.exit(1)
