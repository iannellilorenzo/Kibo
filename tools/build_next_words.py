"""Builds the likeliest next words Kibo comes with, app/src/main/assets/next_<language>.tsv.

    python tools/build_next_words.py it ita_sentences.tsv.bz2 [output.tsv]

The sentences are those of build_pairs.py, whose pairs tell which words are drawn to each other:
"come" draws "interpretate", but is mostly followed by "si" and "un". Here is what follows most.

A line is a word, a tab, and the words that follow it most, each with tenths of -ln P(word | previous).
The word is empty at the start of a sentence, and "*" for any word that has no line, or too few words on it.
"""

import math
import sys
from collections import Counter, defaultdict
from pathlib import Path

from build_pairs import ASSETS, runs_of_words, sentences

WORDS_KEPT = 4
# Fewer sentences than these tell of themselves more than of the language.
MIN_CONTEXTS = 4
MIN_FOLLOWED = 12
# In these sentences a few people come up all the time, and open them in lowercase like any other word.
MIN_LOWERCASE = 5
MIN_LOWERCASE_SHARE = 0.02
ALWAYS_CAPITAL = {"i": "I", "i'm": "I'm", "i'll": "I'll", "i've": "I've", "i'd": "I'd"}

# Greetings and wishes: those sentences set them apart with commas, or have each one only once.
EVERYDAY = {
    "it": {
        "ciao": "come 15 a 18 sono 25 ragazzi 28",
        "buon": "compleanno 15 lavoro 20 viaggio 22 appetito 24",
        "buona": "giornata 15 serata 17 notte 18 fortuna 24",
    },
    "en": {
        "hi": "how 18 I 20 there 22 everyone 28",
        "hello": "how 18 I 20 there 22 everyone 25",
        "happy": "birthday 10 to 15 with 25 new 28",
    },
}


def ranked(counts, total):
    best = sorted(counts.items(), key=lambda entry: (-entry[1], entry[0]))[:WORDS_KEPT]
    return " ".join(f"{ALWAYS_CAPITAL.get(word, word)} {round(-10 * math.log(count / total))}" for word, count in best)


def pairs_in(runs):
    """How many different two words are around each pair, by its first word."""
    around = defaultdict(set)
    for run in runs:
        for before, prev, word, after in zip([""] + run, run, run[1:], run[2:] + [""]):
            if prev and word:
                around[prev, word].add((before, after))
    following = defaultdict(Counter)
    for (prev, word), different in around.items():
        following[prev][word] = len(different)
    return following


def usual_after(followed):
    """The words that follow one often enough, and how many follow it in all; None if they are too few to tell."""
    total = sum(followed.values())
    usual = {word: count for word, count in followed.items() if count >= MIN_CONTEXTS}
    return (usual, total) if usual and total >= MIN_FOLLOWED else None


def main():
    language, path = sys.argv[1:3]
    target = Path(sys.argv[3]) if len(sys.argv) > 3 else ASSETS / f"next_{language}.tsv"
    texts = set(sentences(path))
    split = [list(runs_of_words(text)) for text in texts]
    openings, lowercase = defaultdict(set), Counter()
    for runs in split:
        if runs[0] and runs[0][0]:
            openings[runs[0][0]].add(tuple(runs[0][1:3]))
        for run in runs:
            lowercase.update(word for word in run[1:] if word)
    is_word = {
        word for word, count in lowercase.items()
        if count >= max(MIN_LOWERCASE, len(openings[word]) * MIN_LOWERCASE_SHARE)
    }

    def words_in(runs):
        return ([word if word in is_word else None for word in run] for run in runs)

    following = pairs_in(words_in(run for runs in split for run in runs))
    # Who writes in a hurry leaves out the comma of "ciao, come stai".
    hurried = pairs_in(words_in(run for text in texts if "," in text for run in runs_of_words(text.replace(",", ""))))
    reached = Counter()
    for followed in following.values():
        reached.update(followed)
    lines = ["# The words that follow each other most, from the sentences of tatoeba.org (CC BY 2.0). Made by tools/build_next_words.py"]
    opened = {word: len(rest) for word, rest in openings.items() if word in is_word}
    lines.append("\t" + ranked(opened, sum(opened.values())))
    lines.append("*\t" + ranked(reached, reached.total()))
    everyday = EVERYDAY.get(language, {})
    for prev in sorted(is_word | everyday.keys()):
        found = usual_after(following[prev]) or usual_after(hurried[prev])
        if prev in everyday:
            lines.append(prev + "\t" + everyday[prev])
        elif found:
            lines.append(prev + "\t" + ranked(*found))
    target.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    print(f"{target.name}: {len(lines) - 1} words, {target.stat().st_size // 1024} KB")


if __name__ == "__main__":
    main()
