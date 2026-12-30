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

# What people say to each other every day: those sentences set it apart with commas, or have each phrase only once.
# It comes before what they tell, likeliest first.
EVERYDAY = {
    "it": {
        "a": "domani dopo",
        "buon": "compleanno lavoro viaggio appetito",
        "buona": "giornata serata notte fortuna",
        "che": "ne fai",
        "ci": "vediamo sentiamo",
        "ciao": "come a sono ragazzi",
        "come": "stai va",
        "cosa": "fai ne",
        "fammi": "sapere",
        "grazie": "mille a per",
        "non": "lo è ho",
        "tutto": "bene ok",
        "va": "bene",
    },
    "en": {
        "good": "morning night luck",
        "happy": "birthday new",
        "hello": "how I there everyone",
        "hi": "how I there everyone",
        "how": "are is",
        "see": "you",
        "sounds": "good great",
        "talk": "to later",
        "what": "are do",
    },
    "es": {
        "buenas": "noches tardes",
        "buenos": "días",
        "cómo": "estás está te",
        "feliz": "cumpleaños año navidad",
        "gracias": "por a",
        "hasta": "mañana luego pronto",
        "hola": "cómo qué a",
        "nos": "vemos",
        "qué": "tal haces",
        "todo": "bien el",
    },
    "de": {
        "alles": "Gute klar",
        "bis": "morgen später bald dann",
        "danke": "für dir",
        "gute": "Nacht Besserung",
        "guten": "Morgen Tag Abend",
        "hallo": "wie ich",
        "herzlichen": "Glückwunsch",
        "schönen": "Tag Abend",
        "schönes": "Wochenende",
        "viel": "Spaß Glück Erfolg",
        "vielen": "Dank",
        "wie": "geht geht's",
    },
    "fr": {
        "à": "demain bientôt",
        "bon": "anniversaire courage appétit",
        "bonjour": "à je comment",
        "bonne": "journée soirée nuit année",
        "comment": "ça vas",
        "joyeux": "anniversaire noël",
        "merci": "beaucoup pour à",
        "salut": "ça tu",
        "ça": "va",
    },
}
# Tenths of -ln P of the first of them, and how much more each one after it has: about a word in five, then fewer.
EVERYDAY_FIRST, EVERYDAY_STEP = 16, 3


def ranked(counts, total, capital, first=()):
    """The likeliest words, each with its score, after those that come [first] whatever the sentences tell."""
    scores = {word: EVERYDAY_FIRST + EVERYDAY_STEP * at for at, word in enumerate(first)}
    floor = max(scores.values(), default=0)
    for word, count in sorted(counts.items(), key=lambda entry: (-entry[1], entry[0])):
        if len(scores) >= WORDS_KEPT:
            break
        scores.setdefault(capital.get(word, word), max(round(-10 * math.log(count / total)), floor))
    return " ".join(f"{word} {score}" for word, score in scores.items())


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


def next_lines(language, texts, nouns=(), capital=ALWAYS_CAPITAL):
    """The file for those sentences, line by line. [capital] has the spelling of the words that always take one."""
    split = [list(runs_of_words(text, nouns)) for text in texts]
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
    hurried = pairs_in(words_in(run for text in texts if "," in text for run in runs_of_words(text.replace(",", ""), nouns)))
    reached = Counter()
    for followed in following.values():
        reached.update(followed)
    lines = ["# The words that follow each other most, from the sentences of tatoeba.org (CC BY 2.0). Made by tools/build_next_words.py"]
    opened = {word: len(rest) for word, rest in openings.items() if word in is_word}
    lines.append("\t" + ranked(opened, sum(opened.values()), capital))
    lines.append("*\t" + ranked(reached, reached.total(), capital))
    everyday = EVERYDAY.get(language, {})
    for prev in sorted(is_word | everyday.keys()):
        usual, total = usual_after(following[prev]) or usual_after(hurried[prev]) or ({}, 1)
        if usual or prev in everyday:
            lines.append(prev + "\t" + ranked(usual, total, capital, everyday.get(prev, "").split()))
    return lines


def main():
    language, path = sys.argv[1:3]
    target = Path(sys.argv[3]) if len(sys.argv) > 3 else ASSETS / f"next_{language}.tsv"
    lines = next_lines(language, set(sentences(path)))
    target.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    print(f"{target.name}: {len(lines) - 1} words, {target.stat().st_size // 1024} KB")


if __name__ == "__main__":
    main()
