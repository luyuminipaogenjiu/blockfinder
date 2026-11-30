"""Rebuild both lang files from the Tr.get() literals in the Java sources.

Usage (from the project root, Python 3.9+):

    python tools/sync-lang.py

What it does:
  1. repairs mojibake inside Tr.get("...") literals (GBK bytes read as UTF-8);
  2. collects every Tr.get() key from src/main/java/**/*.java;
  3. rewrites en_us.json / zh_cn.json in src/main/resources/assets/blockfinder/lang.

The project root is derived from this file's location, so the script works from
any checkout directory.
"""

import json
import pathlib
import re

ROOT = pathlib.Path(__file__).resolve().parents[1]
LANG_DIR = ROOT / "src/main/resources/assets/blockfinder/lang"
JAVA_DIR = ROOT / "src/main/java"


def repair(text: str) -> str:
    """Undo the GBK-as-UTF-8 mojibake that some editors introduce."""
    try:
        return text.encode("gbk").decode("utf-8")
    except Exception:
        return text


def main() -> None:
    # 1. Repair mojibake Tr.get() literals inside Java sources.
    for path in JAVA_DIR.rglob("*.java"):
        text = path.read_text(encoding="utf-8", errors="ignore")
        original = text

        def fix(match: re.Match) -> str:
            literal = match.group(1)
            fixed = repair(literal)
            if fixed != literal and re.search(r"[\u4e00-\u9fff]", fixed):
                return 'Tr.get("' + fixed + '")'
            return match.group(0)

        text = re.sub(r'Tr\.get\("([^"]+)"\)', fix, text)
        if text != original:
            path.write_text(text, encoding="utf-8")
            print("repaired source:", path.name)

    # 2. Collect keys and regenerate both lang files.
    en_old = json.loads((LANG_DIR / "en_us.json").read_text(encoding="utf-8"))
    repaired_values = {}
    for key, value in en_old.items():
        repaired_values[repair(key)] = value

    keys = set()
    for path in JAVA_DIR.rglob("*.java"):
        text = path.read_text(encoding="utf-8", errors="ignore")
        for match in re.finditer(r'Tr\.get\("([^"]+)"\)', text):
            keys.add(match.group(1))

    en = {k: v for k, v in en_old.items() if k.startswith("key.")}
    zh = {k: v for k, v in en_old.items() if k.startswith("key.")}
    missing = []
    for literal in sorted(keys):
        if not re.search(r"[\u4e00-\u9fff]", literal):
            continue
        zh[literal] = literal
        value = repaired_values.get(literal)
        if value is None:
            missing.append(literal)
            value = literal
        en[literal] = value

    (LANG_DIR / "en_us.json").write_text(
        json.dumps(en, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    (LANG_DIR / "zh_cn.json").write_text(
        json.dumps(zh, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"keys={len(keys)} en={len(en)} zh={len(zh)} missing_en={len(missing)}")
    print("missing sample:", missing[:12])


if __name__ == "__main__":
    main()
