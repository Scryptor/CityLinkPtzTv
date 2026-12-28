#!/usr/bin/env python3
"""Клиент локального API списков CityLinkTV. Python 3.9+, без внешних библиотек."""

import argparse
import http.client
import ipaddress
import json
import os
import sys
from pathlib import Path
from urllib.parse import urlencode

SITES = ("video", "serial", "anime", "mult")
SUBNETS = tuple(map(ipaddress.ip_network, ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "127.0.0.0/8")))


def integer(value):
    number = int(value)
    if number <= 0:
        raise argparse.ArgumentTypeError("Укажите положительное число")
    return number


def options():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tv", default=os.getenv("CITYLINK_TV"), help="IPv4 телевизора или переменная CITYLINK_TV")
    parser.add_argument("--port", type=integer, default=18787)
    parser.add_argument("--etag", help="версия из show, если правки подготовлены заранее")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("info", help="версия и возможности API")
    commands.add_parser("lists", help="все списки")
    search = commands.add_parser("search", help="найти по названию")
    search.add_argument("query")
    search.add_argument("--site", choices=SITES)
    search.add_argument("--page", type=integer, default=1)
    info = commands.add_parser("catalog", help="сезоны и ID Кинопоиска")
    info.add_argument("site", choices=SITES)
    info.add_argument("source_id", type=integer)
    create = commands.add_parser("create", help="создать список, при желании с начальными пунктами")
    create.add_argument("name")
    create.add_argument("--file", help="файл JSON с массивом добавлений или - для stdin")
    for name, help_text in (
        ("show", "порядок, отметки и ID пунктов"), ("episodes", "серии и прогресс пункта"),
        ("rename", "переименовать список"), ("add", "добавить фильм, сериал или сезон"),
        ("move", "переместить пункт"), ("note", "записать заметку"),
        ("watched", "поставить или снять отметку"), ("remove", "убрать пункт"),
        ("apply", "выполнить несколько изменений за один запрос"), ("delete", "удалить список"),
    ):
        cmd = commands.add_parser(name, help=help_text)
        cmd.add_argument("list_id", type=integer)
        if name in ("episodes", "move", "note", "watched", "remove"):
            cmd.add_argument("entry_id", type=integer, help="ID пункта из show")
        if name == "rename":
            cmd.add_argument("name")
        elif name == "add":
            cmd.add_argument("site", choices=SITES)
            cmd.add_argument("source_id", type=integer)
            cmd.add_argument("--season", type=int)
            cmd.add_argument("--position", type=integer, help="место в списке, начиная с 1")
            cmd.add_argument("--note")
            cmd.add_argument("--kp", help="проверить ID Кинопоиска перед вставкой")
        elif name == "move":
            cmd.add_argument("position", type=integer)
        elif name == "note":
            cmd.add_argument("note")
        elif name == "watched":
            cmd.add_argument("value", choices=("yes", "no", "auto"))
        elif name == "apply":
            cmd.add_argument("file", help="объект JSON с name и/или changes или - для stdin")
    args = parser.parse_args()
    if not args.tv:
        parser.error("Укажите --tv или CITYLINK_TV. Адрес виден в «Моё» → «Списки» → «API списков»")
    ip = ipaddress.IPv4Address(args.tv)
    if not any(ip in net for net in SUBNETS) or args.port > 65535:
        parser.error("Нужен локальный IPv4 и порт от 1 до 65535")
    return args


def request(args, path, method="GET", payload=None, tag=None):
    # Прямое подключение к указанному устройству. Системные HTTP-прокси не участвуют.
    conn = http.client.HTTPConnection(args.tv, args.port, timeout=160)
    headers = {"X-CityLink": "lists", "Connection": "close"}
    if tag is not None:
        headers["If-Match"] = tag
    body = None
    if payload is not None:
        headers["Content-Type"] = "application/json"
        body = json.dumps(payload, ensure_ascii=False).encode()
    try:
        conn.request(method, "/api/v1/" + path, body=body, headers=headers)
        response = conn.getresponse()
        content = json.loads(response.read().decode())
        if response.status not in (200, 201):
            raise ValueError(f"HTTP {response.status} — {content.get('error', 'Ошибка запроса')}")
        tag = response.getheader("ETag")
        if tag:
            content["etag"] = tag.strip('"')
        return content
    finally:
        conn.close()


def read_json(filename):
    return json.load(sys.stdin) if filename == "-" else json.loads(Path(filename).read_text(encoding="utf-8-sig"))


def run(args):
    cmd = args.command
    if cmd == "info":
        return request(args, "")
    if cmd == "lists":
        return request(args, "lists")
    if cmd == "search":
        params = {"q": args.query, "page": args.page}
        if args.site:
            params["site"] = args.site
        return request(args, "search?" + urlencode(params))
    if cmd == "catalog":
        return request(args, f"catalog/{args.site}/{args.source_id}")
    if cmd == "create":
        return request(args, "lists", "POST", {"name": args.name, "changes": read_json(args.file) if args.file else []})

    path = f"lists/{args.list_id}"
    if cmd == "show":
        return request(args, path)
    if cmd == "episodes":
        return request(args, f"{path}/entries/{args.entry_id}/episodes")
    # Не повторяем запись вслепую при конфликте версий или обрыве связи.
    etag = args.etag if args.etag is not None else request(args, path)["etag"]
    tag = f'"{etag}"'
    if cmd == "delete":
        return request(args, path, "DELETE", tag=tag)
    if cmd == "rename":
        payload = {"name": args.name}
    elif cmd == "apply":
        payload = read_json(args.file)
    else:
        op = {"op": cmd}
        if cmd == "add":
            op.update(site=args.site, sourceId=args.source_id)
            for key in ("season", "position", "note", "kp"):
                if getattr(args, key) is not None:
                    op[key] = getattr(args, key)
        else:
            op["entryId"] = args.entry_id
            if cmd == "move":
                op["position"] = args.position
            elif cmd == "note":
                op["note"] = args.note
            elif cmd == "watched":
                op["watched"] = {"yes": True, "no": False, "auto": None}[args.value]
        payload = {"changes": [op]}
    return request(args, path, "PATCH", payload, tag)


if __name__ == "__main__":
    try:
        print(json.dumps(run(options()), ensure_ascii=False, indent=2))
    except (OSError, ValueError, http.client.HTTPException, KeyError) as error:
        sys.exit(f"CityLinkTV — {error}")
