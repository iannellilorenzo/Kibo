"""Builds the word pairs Kibo comes with, app/src/main/assets/pairs_<language>.tsv.

    python tools/build_pairs.py it ita_sentences.tsv.bz2 [output.tsv]

The sentences are those of https://tatoeba.org (CC BY 2.0), one per line, the text in the last column:
https://downloads.tatoeba.org/exports/per_language/

A line is a word, a tab, and the words that follow it more often than anywhere else, each with how
much more: tenths of ln P(word | previous) - ln P(word).
"""

import bz2
import math
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path

ASSETS = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "assets"
WORD = re.compile(r"[^\W\d_]+(?:'[^\W\d_]+)*'?")
PAIRS_KEPT = 50_000
# Many sentences there are one with a word changed: a pair counts once for every different two words around it.
MIN_CONTEXTS = 4
MIN_LIFT = 0.7
# What those sentences lack: "massì", which a swipe tells from "mai" only by where it comes. It nearly always
# opens a sentence ("" before it, or a comma), but "mai" is common enough to open more of them: a stronger lift
# there takes swipes from it.
EVERYDAY_PAIRS = {
    "it": {
        **dict.fromkeys(["", ",", "e", "ma"], ("massì", 8)),
        **dict.fromkeys(["ah", "beh", "dai", "eh", "mah", "no", "oh", "sì", "vabbè"], ("massì", 14)),
        **dict.fromkeys(["caduta", "dei", "di", "i"], ("massi", 40)),
    },
}


def sentences(path):
    opened = bz2.open(path, "rt", encoding="utf-8") if path.endswith(".bz2") else open(path, encoding="utf-8")
    with opened as lines:
        for line in lines:
            yield line.rstrip("\n").split("\t")[-1].replace("’", "'")


def runs_of_words(sentence, nouns=()):
    """The words with nothing but spaces between them, in lowercase; names, all with a capital but the [nouns], are None."""
    run, end, first = [], None, True
    for match in WORD.finditer(sentence):
        if end is not None and sentence[end:match.start()].strip(" "):
            yield run
            run = []
        word = match[0]
        run.append(word.lower() if first or word.islower() or word in nouns or word == "I" or word.startswith("I'") else None)
        end, first = match.end(), False
    yield run


def elisions_apart(run):
    """The same words with what Italian and French shorten before a vowel on its own: "dell'acqua" is "dell'" and "acqua"."""
    apart = []
    for word in run:
        apart += re.findall(r"[^']+'?", word) if word else [word]
    return apart


def pair_lines(language, texts, nouns=()):
    """The file for those sentences, line by line."""
    contexts = defaultdict(set)
    for sentence in texts:
        runs = list(runs_of_words(sentence, nouns))
        if language in ("it", "fr"):
            runs += [elisions_apart(run) for run in runs]
        for run in runs:
            for before, prev, word, after in zip([""] + run, run, run[1:], run[2:] + [""]):
                if prev and word:
                    contexts[prev, word].add((before, after))
    counts = {pair: len(around) for pair, around in contexts.items()}
    # Counted as the pairs are, or a word in many sentences alike would seem to follow none.
    followed, reached = Counter(), Counter()
    for (prev, word), count in counts.items():
        followed[prev] += count
        reached[word] += count
    total = sum(reached.values())
    kept = []
    for (prev, word), count in counts.items():
        if count < MIN_CONTEXTS:
            continue
        lift = math.log((count - 0.5) / (followed[prev] + 5) * total / reached[word])
        if lift >= MIN_LIFT:
            kept.append((count * lift, prev, word, round(lift * 10)))
    kept.sort(reverse=True)
    lists = defaultdict(list)
    for _, prev, word, lift in kept[:PAIRS_KEPT]:
        lists[prev].append((lift, word))
    for prev, (word, lift) in EVERYDAY_PAIRS.get(language, {}).items():
        lists[prev].append((lift, word))
    lines = ["# Words that go together, from the sentences of tatoeba.org (CC BY 2.0). Made by tools/build_pairs.py"]
    for prev in sorted(lists):
        lines.append(prev + "\t" + " ".join(f"{word} {lift}" for lift, word in sorted(lists[prev], reverse=True)))
    return lines


def main():
    language, path = sys.argv[1:3]
    target = Path(sys.argv[3]) if len(sys.argv) > 3 else ASSETS / f"pairs_{language}.tsv"
    lines = pair_lines(language, set(sentences(path)))
    target.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    print(f"{target.name}: {len(lines) - 1} words, {target.stat().st_size // 1024} KB")


if __name__ == "__main__":
    main()
