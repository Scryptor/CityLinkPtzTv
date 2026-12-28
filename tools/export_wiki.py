#!/usr/bin/env python3
"""Подготовить страницы GitHub Wiki из docs/wiki без сетевых операций."""

import argparse
import re
import unicodedata
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
GUIDE = ROOT / "docs" / "wiki"
PROJECT = "https://github.com/Scryptor/CityLinkPtzTv"
WIKI = PROJECT + "/wiki"
RAW = "https://raw.githubusercontent.com/Scryptor/CityLinkPtzTv/main"
LOCAL_LINK = re.compile(r"\]\(((?:\.\./|\./|[\w-]+\.md\b)[^()\s]*)\)")


def page_name(path):
    return "Home" if path.name == "README.md" else unicodedata.normalize("NFC", path.stem)


def wiki_link(match):
    target, _, anchor = match[1].partition("#")
    path = (GUIDE / target).resolve(strict=True)
    relative = path.relative_to(ROOT).as_posix()
    if path.parent == GUIDE and path.suffix == ".md":
        url = f"{WIKI}/{page_name(path)}"
    elif path.is_dir():
        url = f"{PROJECT}/tree/main/{relative}"
    elif path.suffix.lower() in {".jpg", ".png", ".txt"}:
        url = f"{RAW}/{relative}"
    else:
        url = f"{PROJECT}/blob/main/{relative}"
    return "](" + url + ("#" + anchor if anchor else "") + ")"


def render():
    pages = {}
    for path in sorted(GUIDE.glob("*.md")):
        name = page_name(path)
        source = path.read_text(encoding="utf-8")
        # GitHub сам показывает имя страницы над текстом.
        if name not in ("Home", "CityLinkTV") and source.startswith("# "):
            source = source.partition("\n")[2].lstrip()
        pages[name] = LOCAL_LINK.sub(wiki_link, source)

    sidebar = [f"**[CityLinkTV Local]({WIKI})**"]
    for line in pages["Home"].splitlines():
        if line.startswith("## "):
            sidebar.extend(["", f"**{line[3:]}**", ""])
        elif line.startswith("- ["):
            sidebar.append(line.partition(" — ")[0])
    pages["_Sidebar"] = "\n".join(sidebar)
    pages["_Footer"] = (
        f"[Оглавление]({WIKI}) · [Скачать APK]({PROJECT}/releases/latest/download/app-standalone-release.apk) · "
        f"[Все релизы]({PROJECT}/releases) · [Сообщить о проблеме]({PROJECT}/issues)"
    )
    return pages


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", type=Path, help="Пустая папка или локальная копия CityLinkPtzTv.wiki")
    args = parser.parse_args()
    target = args.target.resolve()
    if target == ROOT or ROOT in target.parents:
        parser.error("Укажите отдельную папку вне основного репозитория")
    if target.exists() and (
        not target.is_dir() or (any(target.iterdir()) and not (target / "Home.md").is_file())
    ):
        parser.error("Нужна пустая папка или копия Wiki со страницей Home.md")
    pages = render()
    target.mkdir(exist_ok=True, parents=True)
    for name, content in pages.items():
        (target / f"{name}.md").write_text(content.rstrip() + "\n", encoding="utf-8")
    print(f"В {target} подготовлены страницы ({len(pages) - 2}), боковое меню и нижняя панель")


if __name__ == "__main__":
    main()
