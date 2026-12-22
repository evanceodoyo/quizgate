#!/usr/bin/env python3
"""Writes feed/manifest.json from the decks in app/src/main/assets/questions.

Run it after changing a deck (and raising its deckVersion), then commit and push. Phones with
"Download new questions" on pick up any deck whose version is higher than theirs within a day.
A unit test fails if the manifest is out of date.
"""
import hashlib
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
DECKS = ROOT / "app/src/main/assets/questions"
MANIFEST = ROOT / "feed/manifest.json"


def build() -> str:
    decks = []
    for path in sorted(DECKS.glob("*.json")):
        data = path.read_bytes()
        deck = json.loads(data)
        decks.append({
            "id": deck["deckId"],
            "version": deck.get("deckVersion", 1),
            "path": path.relative_to(ROOT).as_posix(),
            "sha256": hashlib.sha256(data).hexdigest(),
        })
    return json.dumps({"formatVersion": 1, "decks": decks}, indent=2) + "\n"


if __name__ == "__main__":
    text = build()
    if "--check" in sys.argv:
        ok = MANIFEST.exists() and MANIFEST.read_text() == text
        print("feed/manifest.json is up to date" if ok else "feed/manifest.json is out of date: run scripts/build_feed.py")
        sys.exit(0 if ok else 1)
    MANIFEST.parent.mkdir(exist_ok=True)
    MANIFEST.write_text(text)
    print(f"Wrote {MANIFEST.relative_to(ROOT)} with {text.count('\"id\"')} decks")
