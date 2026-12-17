#!/usr/bin/env python3
"""Build compact offline EN-RU SQLite dictionary asset from FreeDict eng-rus TEI XML."""

import gzip
import os
import re
import sqlite3
import sys
import unicodedata
import xml.etree.ElementTree as ET
from collections import Counter, defaultdict

NS = {"t": "http://www.tei-c.org/ns/1.0"}

POS_MAP = {
    "n": "сущ.",
    "pn": "имя собств.",
    "v": "гл.",
    "adj": "прил.",
    "adv": "нареч.",
    "prep": "предл.",
    "conj": "союз",
    "pron": "мест.",
    "interj": "межд.",
    "num": "числ.",
    "art": "арт.",
    "part": "част.",
}

# Curated high-frequency irregular / phrasal boosts to ensure top meanings always appear first
PRIORITY_OVERRIDES = {
    ("run", "гл."): ["бежать", "бегать", "управлять", "работать", "запускать"],
    ("get", "гл."): ["получать", "становиться", "добираться", "понимать"],
    ("take", "гл."): ["брать", "взять", "принимать", "занимать (время)"],
    ("make", "гл."): ["делать", "создавать", "заставлять"],
    ("go", "гл."): ["идти", "ехать", "уходить", "становиться"],
    ("come", "гл."): ["приходить", "приезжать", "наступать"],
    ("give", "гл."): ["давать", "отдавать", "дарить"],
    ("give up", "гл."): ["сдаваться", "бросить", "отказаться"],
    ("look", "гл."): ["смотреть", "выглядеть", "искать"],
    ("turn", "гл."): ["поворачивать", "превращаться", "становиться"],
    ("set", "гл."): ["устанавливать", "ставить", "задавать"],
    ("keep", "гл."): ["держать", "хранить", "продолжать"],
    ("put", "гл."): ["класть", "ставить", "помещать"],
    ("hold", "гл."): ["держать", "удерживать", "проводить"],
    ("bring", "гл."): ["приносить", "приводить", "вызывать"],
    ("find", "гл."): ["находить", "обнаруживать", "считать"],
    ("leave", "гл."): ["уходить", "оставлять", "покидать"],
    ("stand", "гл."): ["стоять", "выдерживать", "терпеть"],
    ("break", "гл."): ["ломать", "разбивать", "нарушать", "прерывать"],
    ("fall", "гл."): ["падать", "опускаться", "попадать"],
    ("mean", "гл."): ["означать", "иметь в виду", "подразумевать"],
    ("seem", "гл."): ["казаться", "представляться"],
    ("might", "гл."): ["может быть", "мог бы", "вероятно"],
    ("would", "гл."): ["бы (сослаг.)", "раньше (привычка)"],
    ("should", "гл."): ["следует", "должен", "стоило бы"],
    ("could", "гл."): ["мог", "смог бы"],
    ("though", "союз"): ["хотя", "несмотря на то что", "однако"],
    ("although", "союз"): ["хотя", "несмотря на то что"],
    ("yet", "нареч."): ["ещё", "уже", "однако", "тем не менее"],
    ("still", "нареч."): ["всё ещё", "до сих пор", "неподвижно", "тем не менее"],
    ("rather", "нареч."): ["довольно", "скорее", "предпочтительнее"],
    ("quite", "нареч."): ["довольно", "вполне", "совсем"],
    ("barely", "нареч."): ["едва", "еле-еле", "почти не"],
    ("merely", "нареч."): ["просто", "лишь", "всего лишь"],
    ("utterly", "нареч."): ["совершенно", "абсолютно", "полностью"],
    ("figure out", "гл."): ["понять", "разобраться", "выяснить"],
    ("turn out", "гл."): ["оказываться", "получаться", "выключать"],
    ("run out of", "гл."): ["иссякнуть", "закончиться (о запасах)"],
    ("carry on", "гл."): ["продолжать", "вести себя"],
    ("come across", "гл."): ["наткнуться", "случайно встретить", "производить впечатление"],
    ("put off", "гл."): ["откладывать", "отталкивать", "отбивать желание"],
    ("end up", "гл."): ["в итоге оказаться", "закончить тем, что"],
    ("point out", "гл."): ["указать", "отметить", "обратить внимание"],
    ("break down", "гл."): ["сломаться", "расстроиться", "разбить на части"],
    ("bring up", "гл."): ["поднять тему", "воспитывать"],
    ("pick up", "гл."): ["поднять", "подобрать", "подхватить", "научиться"],
    ("make up", "гл."): ["придумывать", "составлять", "мириться"],
    ("show up", "гл."): ["появиться", "прийти", "объявиться"],
    ("work out", "гл."): ["разобраться", "получиться", "тренироваться"],
    ("take off", "гл."): ["взлетать", "снимать (одежду)", "резко пойти вверх"],
    ("go on", "гл."): ["продолжать", "происходить"],
    ("hold on", "гл."): ["подождать", "держаться"],
    ("look up", "гл."): ["искать (в словаре)", "поднять взгляд", "улучшаться"],
    ("set off", "гл."): ["отправляться в путь", "вызывать", "запускать"],
    ("pass out", "гл."): ["потерять сознание", "раздавать"],
    ("fade away", "гл."): ["угасать", "постепенно исчезать"],
}


def strip_stress(text: str) -> str:
    # Remove Russian combining acute accent U+0301 while keeping й/ё intact
    cleaned = text.replace("\u0301", "").replace("\u0300", "")
    cleaned = re.sub(r"\s+", " ", cleaned).strip()
    return cleaned


def pick_best_ipa(prons: list[str]) -> str:
    if not prons:
        return ""
    for p in prons:
        p = p.strip()
        if p and len(p) <= 32:
            return p
    return prons[0].strip()[:32]


def build(tei_path: str, out_gz_path: str) -> None:
    grouped: dict[tuple[str, str], dict] = {}

    for _, elem in ET.iterparse(tei_path, events=("end",)):
        if not elem.tag.endswith("entry"):
            continue

        orth_el = elem.find(".//t:form/t:orth", namespaces=NS)
        if orth_el is None or not orth_el.text:
            elem.clear()
            continue

        display = re.sub(r"\s+", " ", orth_el.text).strip()
        word_key = display.lower()
        word_count = len(word_key.split())
        if not word_key or word_count > 4 or len(word_key) > 48:
            elem.clear()
            continue

        prons = [p.text for p in elem.findall(".//t:form/t:pron", namespaces=NS) if p.text]
        ipa = pick_best_ipa(prons)

        pos_raw = elem.findtext(".//t:gramGrp/t:pos", namespaces=NS) or ""
        pos = POS_MAP.get(pos_raw.strip().lower(), pos_raw.strip().lower())

        quotes = []
        for q in elem.findall(".//t:cit[@type='trans']/t:quote", namespaces=NS):
            if q.text:
                cleaned = strip_stress(q.text)
                if cleaned and len(cleaned) <= 64:
                    quotes.append(cleaned)

        if quotes:
            bucket_key = (word_key, pos)
            bucket = grouped.get(bucket_key)
            if bucket is None:
                bucket = {
                    "display": display,
                    "ipa": ipa,
                    "counts": Counter(),
                    "order": [],
                    "word_count": word_count,
                }
                grouped[bucket_key] = bucket
            if not bucket["ipa"] and ipa:
                bucket["ipa"] = ipa
            for q in quotes:
                if q not in bucket["counts"]:
                    bucket["order"].append(q)
                bucket["counts"][q] += 1

        elem.clear()

    # Apply curated priority overrides for the most common words & phrasal verbs
    for (w, pos), top_list in PRIORITY_OVERRIDES.items():
        bucket = grouped.get((w, pos))
        if bucket is None:
            grouped[(w, pos)] = {
                "display": w,
                "ipa": "",
                "counts": Counter({t: 100 - i for i, t in enumerate(top_list)}),
                "order": list(top_list),
                "word_count": len(w.split()),
            }
        else:
            for i, t in enumerate(top_list):
                bucket["counts"][t] = max(bucket["counts"][t], 1000 - i)
                if t not in bucket["order"]:
                    bucket["order"].insert(i, t)

    os.makedirs(os.path.dirname(out_gz_path), exist_ok=True)
    tmp_db = out_gz_path.removesuffix(".gz")
    if os.path.exists(tmp_db):
        os.remove(tmp_db)

    conn = sqlite3.connect(tmp_db)
    cur = conn.cursor()
    cur.execute("PRAGMA page_size = 4096;")
    cur.execute("PRAGMA journal_mode = OFF;")
    cur.execute("PRAGMA synchronous = OFF;")
    cur.execute(
        """
        CREATE TABLE entries (
            word TEXT NOT NULL,
            display TEXT NOT NULL,
            ipa TEXT NOT NULL,
            pos TEXT NOT NULL,
            translations TEXT NOT NULL,
            word_count INTEGER NOT NULL
        );
        """
    )

    rows = []
    for (word_key, pos), bucket in grouped.items():
        counts: Counter = bucket["counts"]
        order: list[str] = bucket["order"]
        order_idx = {t: i for i, t in enumerate(order)}
        # Prefer translations appearing in more senses, then shorter natural words, then original order
        ranked = sorted(
            order,
            key=lambda t: (-counts[t], 1 if len(t) > 28 else 0, order_idx[t]),
        )
        # Deduplicate near-identical case variants and keep up to 6 concise meanings
        deduped = []
        seen_lower = set()
        for t in ranked:
            tl = t.lower()
            if tl not in seen_lower:
                seen_lower.add(tl)
                deduped.append(t)
                if len(deduped) >= 6:
                    break
        rows.append((word_key, bucket["display"], bucket["ipa"], pos, ", ".join(deduped), bucket["word_count"]))

    cur.executemany(
        "INSERT INTO entries(word, display, ipa, pos, translations, word_count) VALUES (?, ?, ?, ?, ?, ?);",
        rows,
    )
    cur.execute("CREATE INDEX idx_entries_word ON entries(word);")
    conn.commit()
    cur.execute("VACUUM;")
    conn.close()

    with open(tmp_db, "rb") as src, gzip.open(out_gz_path, "wb", compresslevel=9) as dst:
        while chunk := src.read(65536):
            dst.write(chunk)
    os.remove(tmp_db)

    gz_mb = os.path.getsize(out_gz_path) / (1024 * 1024)
    print(f"Built {out_gz_path}: {len(rows)} entries ({gz_mb:.2f} MB gzipped)")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        print("Usage: build_dictionary_db.py <eng-rus.tei> <out.db.gz>")
        sys.exit(1)
    build(sys.argv[1], sys.argv[2])
