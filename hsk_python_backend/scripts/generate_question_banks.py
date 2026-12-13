"""
Checkpointed batch generator for CAT-QUEST Cloze Reading, Boss Listening Micro-Dialogues,
and Boss Speaking Prompts using the official Google GenAI SDK (`google-genai >= 3.5.0`).

Usage examples (run from repository root or hsk_python_backend/):
  python hsk_python_backend/scripts/generate_question_banks.py --levels 1 2 3 4
  python hsk_python_backend/scripts/generate_question_banks.py --tasks cleanup_high
"""
from __future__ import annotations

import argparse
import concurrent.futures
import json
import re
import sys
import time
from pathlib import Path
from typing import Any, Literal

from pydantic import BaseModel, Field

BACKEND_ROOT = Path(__file__).resolve().parent.parent
REPO_ROOT = BACKEND_ROOT.parent
HSK_DATA_DIR = REPO_ROOT / "hsk_android_app" / "app" / "src" / "main" / "assets" / "hsk_data"
CHECKPOINT_DIR = Path(__file__).resolve().parent / ".checkpoints"

if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from app.config import get_settings

_CJK_RE = re.compile(r"[\u4e00-\u9fff]")
SAFE_PROPER_SURNAMES = set("王李张刘陈赵林")

CLOZE_BLANK = "[ ___ ]"

HSK1_LEAKED_WORDS = (
    "词典", "价格", "风景", "图书馆", "流利", "交流", "按时到达", "日用品",
)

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

SCENE_KEYS = (
    "ic_scene_apple",
    "ic_scene_tea",
    "ic_scene_rain",
    "ic_scene_sun",
    "ic_scene_book",
    "ic_scene_cat",
    "ic_scene_train",
    "ic_scene_food",
    "ic_scene_shop",
    "ic_scene_clock",
    "ic_scene_home",
    "ic_scene_hospital",
    "ic_scene_phone",
    "ic_scene_park",
    "ic_scene_movie",
    "ic_scene_work",
    "ic_scene_sport",
    "ic_scene_travel",
)

VALID_SLOTS = {
    "DRINK", "FOOD", "VEHICLE", "PLACE", "PERSON", "TIME", "WEATHER", "LANGUAGE",
    "OBJECT_WEAR", "OBJECT_READ", "OBJECT_TECH", "ANIMAL", "MONEY", "COLOR", "MEASURE",
    "PRONOUN", "DEMONSTRATIVE", "CONJUNCTION", "PARTICLE", "ADVERB", "NUMBER",
    "VERB_CONSUMPTION", "VERB_MOTION", "VERB_STUDY_COMM", "VERB_MENTAL",
    "VERB_PURCHASE", "VERB_GENERAL", "ADJ_WEATHER_TEMP", "ADJ_EMOTION",
    "ADJ_APPEARANCE", "ADJ_GENERAL", "NOUN_GENERAL", "OTHER",
}

DEFAULT_MODEL_CASCADE = ["gemini-3.1-flash-lite", "gemini-3.5-flash-lite", "gemma-4-31b-it"]
DEFAULT_WF_IMPORT_DIR = Path(
    r"C:\Users\faldo\.gemini\antigravity\brain\f917a5a5-8aa4-4db2-b51d-4e75543a5418\scratch\wf_checkpoints"
)


class ClozeGeneratedEntry(BaseModel):
    target: str
    sentence: str
    pinyin: str
    slot: str = "OTHER"
    englishHint: str
    distractors: list[str]


class ClozeBatchResponse(BaseModel):
    entries: list[ClozeGeneratedEntry]


class ListeningLineSchema(BaseModel):
    speaker: Literal["A", "B", "N"]
    hanzi: str
    pinyin: str


class ListeningStorySchema(BaseModel):
    id: str
    level: int
    targetHanzi: str
    format: Literal["dialogue", "story"]
    lines: list[ListeningLineSchema]
    questionEnglish: str
    correctOption: str
    distractorPool: list[str]
    englishSummary: str


class ListeningBatchResponse(BaseModel):
    entries: list[ListeningStorySchema]


class SpeakingPromptSchema(BaseModel):
    id: str
    level: int
    sceneKey: str
    topicTitle: str
    promptInstruction: str
    requiredWord: str
    requiredPinyin: str
    requiredMeaning: str
    topicKeywords: list[str]
    minChars: int = Field(..., ge=4, le=12)
    sampleSentence: str
    samplePinyin: str
    sampleEnglish: str


class SpeakingBatchResponse(BaseModel):
    entries: list[SpeakingPromptSchema]


class RateLimitedGeminiClient:
    """Wrapper around google-genai Interactions API with pacing & quota cascade."""

    def __init__(self, api_key: str, model_cascade: list[str], rpm: int = 12):
        from google import genai  # type: ignore[import-untyped]

        self.client = genai.Client(
            api_key=api_key,
            http_options={"timeout": 25000, "retry_options": {"attempts": 1}},
        )
        self.model_cascade = list(model_cascade)
        self.min_interval = 60.0 / max(1, rpm)
        self.last_call_ts = 0.0
        self.request_count = 0

    def generate_json(
        self,
        system_instruction: str,
        prompt: str,
        response_model: type[BaseModel],
        timeout_sec: float = 30.0,
    ) -> BaseModel:
        last_err: Exception | None = None
        for model_name in self.model_cascade:
            for attempt in range(3):
                elapsed = time.monotonic() - self.last_call_ts
                if elapsed < self.min_interval:
                    time.sleep(self.min_interval - elapsed)
                self.last_call_ts = time.monotonic()
                self.request_count += 1
                try:
                    schema_dict = response_model.model_json_schema()

                    def _call():
                        if model_name.startswith("gemma"):
                            raw_prompt = (
                                f"{system_instruction}\n\n"
                                f"Return ONLY valid JSON matching this schema:\n{json.dumps(schema_dict)}\n\n"
                                f"{prompt}"
                            )
                            return self.client.interactions.create(
                                model=model_name,
                                input=raw_prompt,
                                store=False,
                            )
                        return self.client.interactions.create(
                            model=model_name,
                            system_instruction=system_instruction,
                            input=prompt,
                            store=False,
                            response_format={
                                "type": "text",
                                "mime_type": "application/json",
                                "schema": schema_dict,
                            },
                        )

                    executor = concurrent.futures.ThreadPoolExecutor(max_workers=1)
                    future = executor.submit(_call)
                    try:
                        interaction = future.result(timeout=timeout_sec)
                    finally:
                        executor.shutdown(wait=False, cancel_futures=True)

                    raw = (interaction.output_text or "").strip()
                    if raw.startswith("```"):
                        raw = re.sub(
                            r"^```(?:json)?\s*|\s*```$", "", raw, flags=re.IGNORECASE | re.DOTALL
                        ).strip()
                    return response_model.model_validate_json(raw)
                except Exception as exc:
                    last_err = exc
                    msg = f"{type(exc).__name__}: {exc!r}"
                    print(f"  [WARN] model={model_name} attempt={attempt + 1} error={msg[:300]}", flush=True)
                    low = msg.lower()
                    if any(code in low for code in ("429", "quota", "exhausted", "not_found", "invalid_argument", "unsupported")):
                        time.sleep(1.5)
                        break  # immediately rotate to next model in cascade
                    if any(code in low for code in ("503", "unavailable", "overloaded")):
                        time.sleep(2.5 * (attempt + 1))
                        continue
                    time.sleep(1.5 * (attempt + 1))
        raise RuntimeError(f"All Gemini models failed: {type(last_err).__name__}: {last_err!r}")


def _cloze_file_name(level: int) -> str:
    return "cloze_hsk_7_9.json" if level >= 7 else f"cloze_hsk_{level}.json"


def _vocab_file_name(level: int) -> str:
    return "hsk-7-9.json" if level >= 7 else f"hsk-{level}.json"


def _load_vocab(level: int) -> list[dict[str, Any]]:
    path = HSK_DATA_DIR / _vocab_file_name(level)
    with path.open("r", encoding="utf-8") as f:
        data = json.load(f)
    return data.get("terms", [])


def _load_level_vocab_bounds(level: int) -> tuple[list[str], set[str], set[str]]:
    """Returns ordered cumulative vocab, word set, and allowed CJK chars for HSK 1..level."""
    cumulative_vocab: list[str] = []
    cumulative_set: set[str] = set()
    allowed_chars: set[str] = set(SAFE_PROPER_SURNAMES)
    for lvl in range(1, min(level, 7) + 1):
        for t in _load_vocab(lvl):
            s = str(t.get("simplified", "")).strip()
            if s and s not in cumulative_set:
                cumulative_set.add(s)
                cumulative_vocab.append(s)
            for ch in _CJK_RE.findall(s):
                allowed_chars.add(ch)
    return cumulative_vocab, cumulative_set, allowed_chars


def _has_only_allowed_chars(text: str, allowed_chars: set[str] | None) -> bool:
    if allowed_chars is None:
        return True
    return all(ch in allowed_chars for ch in _CJK_RE.findall(text))


def _is_clean_cloze_entry(
    entry: dict[str, Any],
    allowed_vocab: set[str] | None = None,
    allowed_chars: set[str] | None = None,
    level: int | None = None,
) -> bool:
    target = str(entry.get("target", "")).strip()
    sentence = str(entry.get("sentence", "")).strip()
    pinyin = str(entry.get("pinyin", "")).strip()
    if not target or not sentence or not pinyin:
        return False
    if sentence.count(CLOZE_BLANK) != 1 or pinyin.count(CLOZE_BLANK) != 1:
        return False
    for bad in BANNED_CLOZE_FRAGMENTS:
        if bad in sentence:
            return False
    if target in sentence:
        return False
    if level is not None and level <= 4 and allowed_chars is not None and not _has_only_allowed_chars(sentence, allowed_chars):
        return False
    if level == 1:
        for leaked in HSK1_LEAKED_WORDS:
            if leaked in sentence:
                return False
        if target == "这" and "说话的人是" in sentence:
            return False
        if target == "对" and entry.get("slot") == "MEASURE":
            return False
    distractors = entry.get("distractors") or []
    clean_dist = []
    seen = {target}
    for d in distractors:
        ds = str(d).strip()
        if ds and ds not in seen:
            seen.add(ds)
            clean_dist.append(ds)
    if allowed_vocab is not None:
        clean_dist = [d for d in clean_dist if d in allowed_vocab]
        if len(clean_dist) < 4:
            return False
    elif len(clean_dist) < 5:
        return False
    entry["distractors"] = clean_dist[:6]
    if entry.get("slot") not in VALID_SLOTS:
        entry["slot"] = "OTHER"
    return True


def _load_checkpoint(name: str) -> dict[str, Any]:
    CHECKPOINT_DIR.mkdir(parents=True, exist_ok=True)
    path = CHECKPOINT_DIR / name
    if path.exists():
        with path.open("r", encoding="utf-8") as f:
            return json.load(f)
    return {}


def _save_checkpoint(name: str, payload: dict[str, Any]) -> None:
    CHECKPOINT_DIR.mkdir(parents=True, exist_ok=True)
    path = CHECKPOINT_DIR / name
    with path.open("w", encoding="utf-8") as f:
        json.dump(payload, f, ensure_ascii=False, indent=2)


def generate_cloze_for_level(
    client: RateLimitedGeminiClient,
    level: int,
    variants_per_word: int,
    batch_size: int,
    limit_words: int | None = None,
) -> list[dict[str, Any]]:
    terms = _load_vocab(level)
    if limit_words is not None:
        terms = terms[:limit_words]

    cumulative_vocab, cumulative_set, allowed_chars = _load_level_vocab_bounds(level)

    ckpt_name = f"cloze_hsk_{level}.json"
    ckpt = _load_checkpoint(ckpt_name)
    raw_by_target: dict[str, list[dict[str, Any]]] = ckpt.get("by_target", {})
    by_target: dict[str, list[dict[str, Any]]] = {}
    pruned_count = 0
    kept_count = 0
    for target_key, cached_items in raw_by_target.items():
        clean_list: list[dict[str, Any]] = []
        seen_sents: set[str] = set()
        for entry in cached_items:
            copied = dict(entry)
            if _is_clean_cloze_entry(copied, cumulative_set, allowed_chars=allowed_chars, level=level):
                sent_key = copied["sentence"].strip()
                if sent_key not in seen_sents:
                    seen_sents.add(sent_key)
                    clean_list.append(copied)
                    kept_count += 1
            else:
                pruned_count += 1
        if clean_list:
            by_target[target_key] = clean_list
    if pruned_count > 0:
        _save_checkpoint(ckpt_name, {"by_target": by_target})
        print(f"[Cloze HSK {level}] Pruned {pruned_count} out-of-level/dirty cached entries (kept {kept_count}).")

    pending_terms = [t for t in terms if len(by_target.get(t["simplified"], [])) < variants_per_word]
    print(f"[Cloze HSK {level}] Total words={len(terms)}, pending={len(pending_terms)}, variants={variants_per_word}")

    hsk1_extra_rule = (
        "6. STRICT HSK 1 VOCABULARY LOCK: Every surrounding Hanzi character and distractor MUST come strictly from HSK 1 vocabulary. "
        "NEVER use HSK 2+ grammar/words like 着, 过, 把, 被, 就, 已经, 因为, 所以, 房间, 风景, 词典, 图书馆, 决定.\n"
        if level == 1
        else f"6. STRICT HSK {level} LEVEL LOCK: Every word in `sentence` and 100% of `distractors` MUST belong strictly to HSK 1-{level} vocabulary. Never leak higher-level vocabulary.\n"
    )
    system_msg = (
        "You are an expert HSK Mandarin curriculum writer. Create natural, unambiguous "
        "fill-in-the-blank (Cloze) sentences with strictly safe multiple-choice distractors.\n"
        "Rules for EVERY entry:\n"
        "1. `sentence` MUST contain exactly one `[ ___ ]` where `target` belongs, using natural context clues so ONLY `target` fits smoothly.\n"
        "2. `pinyin` MUST match `sentence` with tone marks and exact `[ ___ ]`.\n"
        "3. `englishHint` MUST be a concise English translation of the complete sentence (without spoiling Hanzi).\n"
        "4. `distractors` MUST list 6 different HSK words from the allowed vocabulary list provided that are grammatically/semantically WRONG in `[ ___ ]` (never synonyms or valid alternatives!).\n"
        "5. Never use generic filler templates like '老师现在在说这个 [ ___ ]' or '每天早上大家都可以一起 [ ___ ] 一下'.\n"
        f"{hsk1_extra_rule}"
    )

    sample_distractor_vocab = ", ".join(cumulative_vocab if level <= 2 else cumulative_vocab[:300])
    for start in range(0, len(pending_terms), batch_size):
        batch = pending_terms[start : start + batch_size]
        word_lines = [
            f"- {t['simplified']} ({t['pinyin']}) | POS={t.get('partOfSpeech', '')} | {t['english'][:70]}"
            for t in batch
        ]
        prompt = (
            f"HSK Level: {level}\n"
            f"Generate {variants_per_word} DISTINCT contextual Cloze entries for each target word below "
            f"(using different daily-life scenarios per variant).\n"
            f"Allowed HSK 1-{level} vocabulary for sentences and 100% of distractors: {sample_distractor_vocab}\n\n"
            f"Target words:\n" + "\n".join(word_lines)
        )
        res = client.generate_json(system_msg, prompt, ClozeBatchResponse)
        for item in res.entries:
            item_dict = item.model_dump()
            if _is_clean_cloze_entry(item_dict, cumulative_set, allowed_chars=allowed_chars, level=level):
                lst = by_target.setdefault(item.target, [])
                if not any(existing["sentence"] == item_dict["sentence"] for existing in lst):
                    lst.append(item_dict)

        _save_checkpoint(ckpt_name, {"by_target": by_target})
        done_words = sum(1 for t in terms if len(by_target.get(t["simplified"], [])) >= 1)
        print(f"  Batch {start // batch_size + 1}: covered {done_words}/{len(terms)} words (reqs={client.request_count})")

    min_needed = 2 if level <= 3 else 1
    for _retry_round in range(2):
        retry_terms = [t for t in terms if len(by_target.get(t["simplified"], [])) < min_needed]
        if not retry_terms:
            break
        print(f"[Cloze HSK {level}] Targeted retry round {_retry_round + 1} for {len(retry_terms)} under-covered words...")
        for start in range(0, len(retry_terms), batch_size):
            batch = retry_terms[start : start + batch_size]
            word_lines = [
                f"- {t['simplified']} ({t['pinyin']}) | POS={t.get('partOfSpeech', '')} | {t['english'][:70]}"
                for t in batch
            ]
            prompt = (
                f"HSK Level: {level}\n"
                f"Generate {min_needed} DISTINCT contextual Cloze entries for each missing target word below.\n"
                f"Allowed HSK 1-{level} vocabulary for sentences and 100% of distractors: {sample_distractor_vocab}\n\n"
                f"Target words:\n" + "\n".join(word_lines)
            )
            res = client.generate_json(system_msg, prompt, ClozeBatchResponse)
            for item in res.entries:
                item_dict = item.model_dump()
                if _is_clean_cloze_entry(item_dict, cumulative_set, allowed_chars=allowed_chars, level=level):
                    lst = by_target.setdefault(item.target, [])
                    if not any(existing["sentence"] == item_dict["sentence"] for existing in lst):
                        lst.append(item_dict)
            _save_checkpoint(ckpt_name, {"by_target": by_target})

    seen_level_sentences: set[str] = set()
    out_entries: list[dict[str, Any]] = []
    for t in terms:
        kept_for_word = 0
        for entry in by_target.get(t["simplified"], []):
            if kept_for_word >= variants_per_word:
                break
            sent_key = entry["sentence"].strip()
            if sent_key in seen_level_sentences:
                continue
            seen_level_sentences.add(sent_key)
            out_entries.append(entry)
            kept_for_word += 1

    out_path = HSK_DATA_DIR / _cloze_file_name(level)
    with out_path.open("w", encoding="utf-8") as f:
        json.dump(
            {"level": level, "totalEntries": len(out_entries), "entries": out_entries},
            f,
            ensure_ascii=False,
            indent=2,
        )
    print(f"[Cloze HSK {level}] Wrote {len(out_entries)} clean entries to {out_path.name}")
    return out_entries


def cleanup_high_level_cloze(client: RateLimitedGeminiClient | None) -> None:
    """Purges broken template rows from HSK 5-9 Cloze and ensures a clean starter set."""
    for level in (5, 6, 7):
        out_path = HSK_DATA_DIR / _cloze_file_name(level)
        if not out_path.exists():
            continue
        with out_path.open("r", encoding="utf-8") as f:
            raw_data = json.load(f)
        raw_entries = raw_data.get("entries", [])
        clean_entries = [e for e in raw_entries if _is_clean_cloze_entry(e)]
        print(f"[Cleanup HSK {level}] Kept {len(clean_entries)}/{len(raw_entries)} existing clean entries.")
        if len(clean_entries) < 30 and client is not None:
            generate_cloze_for_level(
                client=client,
                level=level,
                variants_per_word=2,
                batch_size=5,
                limit_words=15,
            )
        else:
            with out_path.open("w", encoding="utf-8") as f:
                json.dump(
                    {"level": level, "totalEntries": len(clean_entries), "entries": clean_entries},
                    f,
                    ensure_ascii=False,
                    indent=2,
                )


def generate_boss_listening(client: RateLimitedGeminiClient) -> None:
    counts_by_level = {1: 60, 2: 60, 3: 60, 4: 60, 5: 25, 6: 25, 7: 25}
    ckpt = _load_checkpoint("boss_listening_stories.json")
    entries_by_level: dict[str, list[dict[str, Any]]] = ckpt.get("entries_by_level", {})

    system_msg = (
        "You create HSK-style Listening Comprehension micro-dialogues (~70%, Speaker A & B) "
        "and 2-sentence mini-stories (~30%, Narrator N).\n"
        "Rules:\n"
        "1. Keep each line natural spoken Mandarin using ONLY words within the requested HSK 1-N level boundary (especially for HSK 1 and HSK 2).\n"
        "2. `questionEnglish` asks a crisp comprehension question (where, why, who, what happened, when).\n"
        "3. `correctOption` MUST be unambiguously answered by the audio; `distractorPool` MUST contain 5 plausible WRONG answers.\n"
        "4. `targetHanzi` MUST be an exact simplified word from the HSK vocabulary list provided."
    )

    for level, target_count in counts_by_level.items():
        lvl_key = str(level)
        cumulative_vocab, cumulative_set, allowed_chars = _load_level_vocab_bounds(level)
        raw_existing = entries_by_level.get(lvl_key, [])
        existing = [
            item
            for item in raw_existing
            if len(item.get("lines") or []) >= 2
            and (level > 4 or item.get("targetHanzi") in cumulative_set)
            and (level > 4 or all(_has_only_allowed_chars(str(line.get("hanzi", "")), allowed_chars) for line in (item.get("lines") or [])))
        ]
        if len(existing) != len(raw_existing):
            entries_by_level[lvl_key] = existing
            _save_checkpoint("boss_listening_stories.json", {"entries_by_level": entries_by_level})
            print(f"[Listening HSK {level}] Pruned {len(raw_existing) - len(existing)} out-of-level cached stories.")

        if len(existing) >= target_count:
            print(f"[Listening HSK {level}] Already have {len(existing)}/{target_count} in checkpoint.")
            continue

        vocab = _load_vocab(level)
        allowed_context_note = (
            f"Allowed HSK 1-only words: {', '.join(cumulative_vocab)}\n"
            if level == 1
            else (f"Allowed HSK 1-2 words: {', '.join(cumulative_vocab[:280])}\n" if level == 2 else "")
        )
        batch_idx = 0
        while len(existing) < target_count and batch_idx < 15:
            need = min(10, target_count - len(existing))
            start_offset = (batch_idx * 25) % max(1, len(vocab))
            sample_terms = [t["simplified"] for t in vocab[start_offset : start_offset + 45]]
            if len(sample_terms) < 20:
                sample_terms = [t["simplified"] for t in vocab[:45]]
            prompt = (
                f"HSK Level: {level}\n"
                f"Generate {need} unique Boss Listening comprehension items (ID prefix `bl_{level}_{batch_idx + 1}_`).\n"
                f"Mix ~70% 2-turn dialogues (speaker 'A' then 'B') and ~30% 2-sentence stories (speaker 'N').\n"
                f"{allowed_context_note}"
                f"Anchor each item's `targetHanzi` on one of these HSK {level} words: {', '.join(sample_terms)}"
            )
            res = client.generate_json(system_msg, prompt, ListeningBatchResponse)
            for s in res.entries:
                d = s.model_dump()
                pool = [x.strip() for x in d["distractorPool"] if x.strip() and x.strip() != d["correctOption"].strip()]
                level_ok = level > 4 or d["targetHanzi"] in cumulative_set
                chars_ok = level > 4 or all(
                    _has_only_allowed_chars(line["hanzi"], allowed_chars) for line in d["lines"]
                )
                if len(d["lines"]) >= 2 and len(pool) >= 3 and level_ok and chars_ok:
                    d["level"] = level
                    d["distractorPool"] = list(dict.fromkeys(pool))[:5]
                    existing.append(d)
            entries_by_level[lvl_key] = existing[:target_count]
            _save_checkpoint("boss_listening_stories.json", {"entries_by_level": entries_by_level})
            print(f"[Listening HSK {level}] Progress {len(entries_by_level[lvl_key])}/{target_count} (reqs={client.request_count})")
            batch_idx += 1

    all_entries: list[dict[str, Any]] = []
    for lvl in sorted(counts_by_level):
        all_entries.extend(entries_by_level.get(str(lvl), []))

    out_path = HSK_DATA_DIR / "boss_listening_stories.json"
    with out_path.open("w", encoding="utf-8") as f:
        json.dump({"version": 1, "totalEntries": len(all_entries), "entries": all_entries}, f, ensure_ascii=False, indent=2)
    print(f"[Listening] Wrote {len(all_entries)} items to {out_path.name}")


def generate_boss_speaking(client: RateLimitedGeminiClient) -> None:
    counts_by_level = {1: 24, 2: 24, 3: 24, 4: 24, 5: 10, 6: 10, 7: 10}
    ckpt = _load_checkpoint("boss_speaking_prompts.json")
    entries_by_level: dict[str, list[dict[str, Any]]] = ckpt.get("entries_by_level", {})

    system_msg = (
        "You create full-sentence Mandarin speaking challenges for Boss battles.\n"
        "Every challenge pairs a visual `sceneKey` from the allowed list with ONE mandatory `requiredWord`.\n"
        "Multiple prompts may share a `sceneKey` with DIFFERENT required words (e.g. apple + 红 vs apple + 甜).\n"
        "Keep prompts inspiring, strictly within the requested HSK 1-N vocabulary for `requiredWord` and `sampleSentence`, "
        "and include realistic `topicKeywords`."
    )

    for level, target_count in counts_by_level.items():
        lvl_key = str(level)
        cumulative_vocab, cumulative_set, allowed_chars = _load_level_vocab_bounds(level)
        raw_existing = entries_by_level.get(lvl_key, [])
        existing = [
            item
            for item in raw_existing
            if item.get("requiredWord")
            and item.get("requiredWord") in str(item.get("sampleSentence", ""))
            and (level > 4 or item.get("requiredWord") in cumulative_set)
            and (level > 4 or _has_only_allowed_chars(str(item.get("sampleSentence", "")), allowed_chars))
        ]
        if len(existing) != len(raw_existing):
            entries_by_level[lvl_key] = existing
            _save_checkpoint("boss_speaking_prompts.json", {"entries_by_level": entries_by_level})
            print(f"[Speaking HSK {level}] Pruned {len(raw_existing) - len(existing)} out-of-level cached speaking prompts.")

        if len(existing) >= target_count:
            print(f"[Speaking HSK {level}] Already have {len(existing)}/{target_count} in checkpoint.")
            continue

        vocab = _load_vocab(level)
        sample_terms = [f"{t['simplified']}({t['pinyin']})" for t in (vocab if level == 1 else vocab[:80])]
        allowed_context_note = (
            f"Allowed HSK 1 context words for sampleSentence: {', '.join(cumulative_vocab)}\n"
            if level == 1
            else ""
        )
        min_chars = 4 if level <= 2 else (6 if level <= 4 else 7)
        batch_idx = 0
        while len(existing) < target_count and batch_idx < 10:
            need = min(10, target_count - len(existing))
            prompt = (
                f"HSK Level: {level} (minChars={min_chars})\n"
                f"Generate {need} unique Boss Speaking prompts (ID prefix `bs_{level}_{batch_idx + 1}_`).\n"
                f"Allowed `sceneKey` values: {', '.join(SCENE_KEYS)}\n"
                f"{allowed_context_note}"
                f"Pick varied `requiredWord` values (adjectives, verbs, nouns, conjunctions) from: {', '.join(sample_terms[:100])}"
            )
            res = client.generate_json(system_msg, prompt, SpeakingBatchResponse)
            for p in res.entries:
                d = p.model_dump()
                if d["sceneKey"] not in SCENE_KEYS:
                    d["sceneKey"] = "ic_scene_book"
                req_word = d["requiredWord"]
                level_ok = level > 4 or req_word in cumulative_set
                chars_ok = level > 4 or _has_only_allowed_chars(d["sampleSentence"], allowed_chars)
                if req_word and req_word in d["sampleSentence"] and level_ok and chars_ok:
                    d["level"] = level
                    d["minChars"] = max(min_chars, d["minChars"])
                    existing.append(d)
            entries_by_level[lvl_key] = existing[:target_count]
            _save_checkpoint("boss_speaking_prompts.json", {"entries_by_level": entries_by_level})
            print(f"[Speaking HSK {level}] Progress {len(entries_by_level[lvl_key])}/{target_count} (reqs={client.request_count})")
            batch_idx += 1

    all_entries: list[dict[str, Any]] = []
    for lvl in sorted(counts_by_level):
        all_entries.extend(entries_by_level.get(str(lvl), []))

    out_path = HSK_DATA_DIR / "boss_speaking_prompts.json"
    with out_path.open("w", encoding="utf-8") as f:
        json.dump({"version": 1, "totalEntries": len(all_entries), "entries": all_entries}, f, ensure_ascii=False, indent=2)
    print(f"[Speaking] Wrote {len(all_entries)} items to {out_path.name}")


def run_smoke_test(api_key: str, models: list[str] | None = None) -> None:
    """Runs fast latency & transport probes against Gemini Interactions API."""
    from google import genai  # type: ignore[import-untyped]
    import requests

    probe_models = list(models) if models else list(DEFAULT_MODEL_CASCADE)
    print(f"[SmokeTest] Probe A: genai.Client(timeout=12000, attempts=1) across {probe_models}...", flush=True)
    healthy_model: str | None = None
    sdk_client = genai.Client(
        api_key=api_key,
        http_options={"timeout": 12000, "retry_options": {"attempts": 1}},
    )
    for model_name in probe_models:
        t0 = time.monotonic()
        try:
            inter = sdk_client.interactions.create(
                model=model_name,
                input="Reply with OK",
                store=False,
            )
            print(
                f"  [Probe A OK] model={model_name} {time.monotonic() - t0:.2f}s -> {(inter.output_text or '').strip()[:80]}",
                flush=True,
            )
            if healthy_model is None:
                healthy_model = model_name
        except Exception as exc:
            print(
                f"  [Probe A FAIL] model={model_name} {time.monotonic() - t0:.2f}s -> {type(exc).__name__}: {exc!r}",
                flush=True,
            )

    probe_b_url = None
    if healthy_model is None:
        for url in (
            "https://generativelanguage.googleapis.com/v1/interactions",
            "https://generativelanguage.googleapis.com/v1beta/interactions",
        ):
            print(f"[SmokeTest] Probe B: requests.post {url}...", flush=True)
            tb = time.monotonic()
            try:
                resp = requests.post(
                    url,
                    headers={"x-goog-api-key": api_key, "Content-Type": "application/json"},
                    json={"model": probe_models[0], "input": "Reply with OK", "store": False},
                    timeout=12,
                )
                print(f"  [Probe B] status={resp.status_code} time={time.monotonic() - tb:.2f}s body={resp.text[:220]}", flush=True)
                if resp.ok:
                    probe_b_url = url
                    break
            except Exception as exc:
                print(f"  [Probe B FAIL] {time.monotonic() - tb:.2f}s -> {type(exc).__name__}: {exc!r}", flush=True)

    if healthy_model is not None:
        print(f"[SmokeTest] Probe C: 2-word HSK 1 Cloze structured JSON via SDK ({healthy_model})...", flush=True)
        tc = time.monotonic()
        try:
            rl = RateLimitedGeminiClient(api_key=api_key, model_cascade=[healthy_model], rpm=15)
            res = rl.generate_json(
                "Create 1 natural HSK 1 Cloze entry per word with exact single [ ___ ] in sentence and pinyin, concise englishHint, and 6 safe HSK 1 distractors.",
                "Words: 苹果 (píngguǒ, apple), 茶 (chá, tea)",
                ClozeBatchResponse,
                timeout_sec=25.0,
            )
            print(f"  [Probe C OK] model={healthy_model} {time.monotonic() - tc:.2f}s -> {len(res.entries)} entries", flush=True)
        except Exception as exc:
            print(f"  [Probe C FAIL] model={healthy_model} {time.monotonic() - tc:.2f}s -> {type(exc).__name__}: {exc!r}", flush=True)
    elif probe_b_url:
        print(f"[SmokeTest] Probe C: 2-word Cloze structured JSON via REST {probe_b_url}...", flush=True)
        tc = time.monotonic()
        try:
            resp = requests.post(
                probe_b_url,
                headers={"x-goog-api-key": api_key, "Content-Type": "application/json"},
                json={
                    "model": probe_models[0],
                    "system_instruction": "Create 1 natural HSK 1 Cloze entry per word with exact single [ ___ ] in sentence and pinyin, concise englishHint, and 6 safe distractors.",
                    "input": "Words: 苹果 (píngguǒ, apple), 茶 (chá, tea)",
                    "store": False,
                    "response_format": {
                        "type": "text",
                        "mime_type": "application/json",
                        "schema": ClozeBatchResponse.model_json_schema(),
                    },
                },
                timeout=25,
            )
            print(f"  [Probe C REST] status={resp.status_code} time={time.monotonic() - tc:.2f}s body={resp.text[:350]}", flush=True)
        except Exception as exc:
            print(f"  [Probe C REST FAIL] {time.monotonic() - tc:.2f}s -> {type(exc).__name__}: {exc!r}", flush=True)


def main() -> None:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(line_buffering=True)
    if hasattr(sys.stderr, "reconfigure"):
        sys.stderr.reconfigure(line_buffering=True)
    parser = argparse.ArgumentParser(description="Generate & clean CAT-QUEST HSK question banks.")
    parser.add_argument("--levels", nargs="+", type=int, default=[1, 2, 3, 4], help="HSK levels for Cloze")
    parser.add_argument(
        "--tasks",
        nargs="+",
        choices=["cloze", "cleanup_high", "listening", "speaking"],
        default=["cloze", "cleanup_high", "listening", "speaking"],
    )
    parser.add_argument("--rpm", type=int, default=12, help="Requests per minute limit (default 12)")
    parser.add_argument("--models", nargs="+", default=None, help="Explicit model cascade order")
    parser.add_argument("--import-wf-dir", type=str, default=str(DEFAULT_WF_IMPORT_DIR), help="Optional directory to import prior wf_cloze_hsk_*.json checkpoints")
    parser.add_argument("--reset-checkpoints", action="store_true", help="Delete cached batch checkpoints first")
    parser.add_argument("--smoke-test", action="store_true", help="Run fast transport & JSON probes then exit")
    args = parser.parse_args()

    if args.reset_checkpoints and CHECKPOINT_DIR.exists():
        for file in CHECKPOINT_DIR.glob("*.json"):
            file.unlink()

    # Auto-import prior workflow checkpoints only if the target checkpoint does not exist yet.
    wf_dir = Path(args.import_wf_dir) if args.import_wf_dir else None
    if wf_dir and wf_dir.exists():
        for wf_file in wf_dir.glob("wf_cloze_hsk_*.json"):
            target_ckpt = wf_file.name.replace("wf_", "", 1)
            if (CHECKPOINT_DIR / target_ckpt).exists():
                continue
            existing_ckpt = _load_checkpoint(target_ckpt).get("by_target", {})
            wf_data = json.loads(wf_file.read_text(encoding="utf-8")).get("by_target", {})
            merged = 0
            for k, items in wf_data.items():
                dst = existing_ckpt.setdefault(k, [])
                for it in items:
                    if not any(x.get("sentence") == it.get("sentence") for x in dst):
                        dst.append(it)
                        merged += 1
            if merged > 0:
                _save_checkpoint(target_ckpt, {"by_target": existing_ckpt})
                print(f"[Import] Merged {merged} entries from {wf_file.name} -> {target_ckpt}")

    settings = get_settings()
    api_key = (settings.GEMINI_API_KEY or "").strip()
    if not api_key:
        raise SystemExit("GEMINI_API_KEY is missing in hsk_python_backend/.env")

    cascade = list(args.models) if args.models else list(DEFAULT_MODEL_CASCADE)
    if args.smoke_test:
        run_smoke_test(api_key, cascade)
        return

    client = RateLimitedGeminiClient(api_key=api_key, model_cascade=cascade, rpm=args.rpm)

    if "cloze" in args.tasks:
        for lvl in args.levels:
            variants = 3 if lvl <= 2 else (2 if lvl == 3 else 1)
            batch = 5 if lvl <= 2 else (6 if lvl == 3 else 10)
            generate_cloze_for_level(client, level=lvl, variants_per_word=variants, batch_size=batch)

    if "cleanup_high" in args.tasks:
        cleanup_high_level_cloze(client)

    if "listening" in args.tasks:
        generate_boss_listening(client)

    if "speaking" in args.tasks:
        generate_boss_speaking(client)

    print(f"Done! Total API requests issued: {client.request_count}")


if __name__ == "__main__":
    main()
