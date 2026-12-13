"""
Deterministic QA validator for Cloze Reading, Boss Listening, and Boss Speaking JSON banks.
"""
from __future__ import annotations

import json
import re
import sys
from pathlib import Path

BACKEND_ROOT = Path(__file__).resolve().parent.parent
REPO_ROOT = BACKEND_ROOT.parent
ASSETS_DIR = REPO_ROOT / "hsk_android_app" / "app" / "src" / "main" / "assets" / "hsk_data"
DRAWABLE_DIR = REPO_ROOT / "hsk_android_app" / "app" / "src" / "main" / "res" / "drawable"

_CJK_RE = re.compile(r"[\u4e00-\u9fff]")
SAFE_PROPER_SURNAMES = set("王李张刘陈赵林")

CLOZE_BLANK = "[ ___ ]"
BANNED_CLOZE_FRAGMENTS = (
    "老师现在在说这个",
    "大家都在看那个",
    "每天早上大家都可以一起",
    "老师拿着桌上的那个",
    "爸爸在家里买了一个",
    "今天天气很 [ ___ ]，大家都想出门",
    "我很 [ ___ ] 今天在学校学的新字",
    "他在商店买了三 [ ___ ] 东西",
    "今天下午他想在家 [ ___ ]。",
    "爸爸和妈妈现都 [ ___ ] 家里",
)


def _load_vocab(level: int) -> list[dict]:
    fname = "hsk-7-9.json" if level >= 7 else f"hsk-{level}.json"
    with (ASSETS_DIR / fname).open("r", encoding="utf-8") as f:
        return json.load(f).get("terms", [])


def _load_level_vocab_bounds(level: int) -> tuple[set[str], set[str]]:
    cumulative_set: set[str] = set()
    allowed_chars: set[str] = set(SAFE_PROPER_SURNAMES)
    for lvl in range(1, min(level, 7) + 1):
        for term in _load_vocab(lvl):
            s = str(term.get("simplified", "")).strip()
            if s:
                cumulative_set.add(s)
                for ch in _CJK_RE.findall(s):
                    allowed_chars.add(ch)
    return cumulative_set, allowed_chars


def validate_cloze(errors: list[str]) -> None:
    print("=== Cloze Question Bank Audit ===")
    for lvl, fname in (
        (1, "cloze_hsk_1.json"),
        (2, "cloze_hsk_2.json"),
        (3, "cloze_hsk_3.json"),
        (4, "cloze_hsk_4.json"),
        (5, "cloze_hsk_5.json"),
        (6, "cloze_hsk_6.json"),
        (7, "cloze_hsk_7_9.json"),
    ):
        path = ASSETS_DIR / fname
        if not path.exists():
            errors.append(f"Missing {fname}")
            continue
        cumulative_set, allowed_chars = _load_level_vocab_bounds(lvl)
        with path.open("r", encoding="utf-8") as f:
            data = json.load(f)
        entries = data.get("entries", [])
        targets = set()
        bad_count = 0
        has_curated = 0
        for idx, e in enumerate(entries):
            target = str(e.get("target", "")).strip()
            sentence = str(e.get("sentence", "")).strip()
            pinyin = str(e.get("pinyin", "")).strip()
            distractors = e.get("distractors") or []
            targets.add(target)

            item_err = False
            if sentence.count(CLOZE_BLANK) != 1 or pinyin.count(CLOZE_BLANK) != 1:
                errors.append(f"{fname}[{idx}] ({target}): invalid blank count")
                item_err = True
            if target and target in sentence:
                errors.append(f"{fname}[{idx}] ({target}): target leaked in sentence")
                item_err = True
            for frag in BANNED_CLOZE_FRAGMENTS:
                if frag in sentence:
                    errors.append(f"{fname}[{idx}] ({target}): banned template fragment '{frag}'")
                    item_err = True
                    break
            if lvl <= 4:
                bad_chars = sorted({ch for ch in _CJK_RE.findall(sentence) if ch not in allowed_chars})
                if bad_chars:
                    errors.append(f"{fname}[{idx}] ({target}): out-of-level Hanzi chars {''.join(bad_chars)}")
                    item_err = True
            if distractors:
                has_curated += 1
                clean = {str(d).strip() for d in distractors if str(d).strip()}
                if target in clean:
                    errors.append(f"{fname}[{idx}] ({target}): target inside distractors")
                    item_err = True
                if len(clean) < 3:
                    errors.append(f"{fname}[{idx}] ({target}): fewer than 3 unique distractors")
                    item_err = True
                if lvl <= 4:
                    out_dist = sorted(d for d in clean if d not in cumulative_set)
                    if out_dist:
                        errors.append(f"{fname}[{idx}] ({target}): out-of-level distractors {out_dist}")
                        item_err = True
            elif lvl <= 4:
                errors.append(f"{fname}[{idx}] ({target}): HSK {lvl} missing curated distractors")
                item_err = True
            if lvl == 1:
                for leaked in ("词典", "价格", "风景", "图书馆", "流利", "交流", "按时到达", "日用品"):
                    if leaked in sentence:
                        errors.append(f"{fname}[{idx}] ({target}): leaked high-level word '{leaked}'")
                        item_err = True
                if target == "这" and "说话的人是" in sentence:
                    errors.append(f"{fname}[{idx}] (这): banned pronoun template")
                    item_err = True
                if target == "对" and e.get("slot") == "MEASURE":
                    errors.append(f"{fname}[{idx}] (对): invalid MEASURE slot")
                    item_err = True
            if item_err:
                bad_count += 1
        if lvl == 1:
            by_target = {}
            for e in entries:
                by_target.setdefault(str(e.get("target", "")).strip(), []).append(e)
            for must_multi in ("这", "对", "都", "还", "说"):
                if len(by_target.get(must_multi, [])) < 2:
                    errors.append(f"{fname}: expected >= 2 variants for '{must_multi}'")
        elif lvl == 2:
            if sum(1 for e in entries if e.get("target") == "因为") < 2:
                errors.append(f"{fname}: expected >= 2 variants for '因为'")
        print(f"  HSK {lvl}: entries={len(entries):4d} | unique_targets={len(targets):4d} | curated_distractors={has_curated:4d} | errors={bad_count}")


def validate_boss_listening(errors: list[str]) -> None:
    print("\n=== Boss Listening Stories Audit ===")
    path = ASSETS_DIR / "boss_listening_stories.json"
    if not path.exists():
        errors.append("Missing boss_listening_stories.json")
        return
    with path.open("r", encoding="utf-8") as f:
        data = json.load(f)
    entries = data.get("entries", [])
    by_level: dict[int, int] = {}
    bounds_cache = {lvl: _load_level_vocab_bounds(lvl) for lvl in range(1, 8)}
    for idx, item in enumerate(entries):
        lvl = int(item.get("level", 1))
        by_level[lvl] = by_level.get(lvl, 0) + 1
        lines = item.get("lines") or []
        correct = str(item.get("correctOption", "")).strip()
        target_hanzi = str(item.get("targetHanzi", "")).strip()
        pool = [str(x).strip() for x in (item.get("distractorPool") or []) if str(x).strip()]
        if len(lines) < 2:
            errors.append(f"boss_listening[{idx}]: fewer than 2 lines")
        if not correct:
            errors.append(f"boss_listening[{idx}]: empty correctOption")
        unique_wrong = {x for x in pool if x != correct}
        if len(unique_wrong) < 3:
            errors.append(f"boss_listening[{idx}]: fewer than 3 unique wrong options")
        cumulative_set, allowed_chars = bounds_cache.get(min(lvl, 7), bounds_cache[7])
        if lvl <= 4 and target_hanzi not in cumulative_set:
            errors.append(f"boss_listening[{idx}]: out-of-level targetHanzi '{target_hanzi}' for HSK {lvl}")
        if lvl <= 4:
            line_text = "".join(str(line.get("hanzi", "")) for line in lines)
            bad_chars = sorted({ch for ch in _CJK_RE.findall(line_text) if ch not in allowed_chars})
            if bad_chars:
                errors.append(f"boss_listening[{idx}]: out-of-level Hanzi chars {''.join(bad_chars)} for HSK {lvl}")
    print(f"  Total={len(entries)} | by_level={dict(sorted(by_level.items()))}")


def validate_boss_speaking(errors: list[str]) -> None:
    print("\n=== Boss Speaking Prompts Audit ===")
    path = ASSETS_DIR / "boss_speaking_prompts.json"
    if not path.exists():
        errors.append("Missing boss_speaking_prompts.json")
        return
    with path.open("r", encoding="utf-8") as f:
        data = json.load(f)
    entries = data.get("entries", [])
    by_level: dict[int, int] = {}
    bounds_cache = {lvl: _load_level_vocab_bounds(lvl) for lvl in range(1, 8)}
    for idx, item in enumerate(entries):
        lvl = int(item.get("level", 1))
        by_level[lvl] = by_level.get(lvl, 0) + 1
        scene = str(item.get("sceneKey", "")).strip()
        req_word = str(item.get("requiredWord", "")).strip()
        sample = str(item.get("sampleSentence", "")).strip()
        if not (DRAWABLE_DIR / f"{scene}.xml").exists():
            errors.append(f"boss_speaking[{idx}]: missing vector drawable {scene}.xml")
        if not req_word or req_word not in sample:
            errors.append(f"boss_speaking[{idx}]: sampleSentence does not contain requiredWord '{req_word}'")
        cumulative_set, allowed_chars = bounds_cache.get(min(lvl, 7), bounds_cache[7])
        if lvl <= 4 and req_word not in cumulative_set:
            errors.append(f"boss_speaking[{idx}]: out-of-level requiredWord '{req_word}' for HSK {lvl}")
        if lvl <= 4:
            bad_chars = sorted({ch for ch in _CJK_RE.findall(sample) if ch not in allowed_chars})
            if bad_chars:
                errors.append(f"boss_speaking[{idx}]: out-of-level Hanzi chars {''.join(bad_chars)} for HSK {lvl}")
    print(f"  Total={len(entries)} | by_level={dict(sorted(by_level.items()))}")


def main() -> None:
    errors: list[str] = []
    validate_cloze(errors)
    validate_boss_listening(errors)
    validate_boss_speaking(errors)
    if errors:
        print(f"\nFAILED with {len(errors)} error(s):")
        for err in errors[:30]:
            print(f"  - {err}")
        sys.exit(1)
    print("\nALL QUESTION BANK CHECKS PASSED.")


if __name__ == "__main__":
    main()
