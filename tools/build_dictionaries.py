"""Builds the dictionaries to download, dictionaries/kibo-<name>.kibodict, for the languages Kibo does not come with.

    python tools/build_dictionaries.py es es_wordlist.combined.gz spa_sentences.tsv.bz2

The words are those of the Android Open Source Project (see build_vocabulary.py), which come from an encyclopedia:
what people say to each other is rare there or missing, and initials are common. The sentences of tatoeba.org (see
build_pairs.py) set that right, and tell which words go together and which come next.

A file is a zip of LANGUAGE, its code, and of what the app has as assets for its own: words.tsv, pairs.tsv, next.tsv.
"""

import math
import re
import sys
import zipfile
from collections import Counter
from pathlib import Path

from build_next_words import ALWAYS_CAPITAL, next_lines
from build_pairs import ASSETS, pair_lines, sentences
from build_vocabulary import NATS_PER_CLASS, common_words

ROOT = ASSETS.parents[3]
NAMES = {"es": "spanish", "de": "german", "fr": "french"}

# Fewer times than this in the sentences, and a word the list lacks may be a slip. The German list lacks every word
# that begins with "ä", "ö" or "ü": there two are enough.
MIN_COUNT, MIN_COUNT_ACCENT = 5, 2
# The people and places of those sentences are the same few: a name has to be in another language's list too.
MIN_NAME_COUNT, NAME_FREQ = 50, 1_000
CAPITAL_SHARE = 0.8
# Up to this many letters, a word the sentences hardly have is initials or a foreign one.
SHORT_WORD = 3
# How far the list may be from the sentences: they are few, and tell of a rare word by chance.
MOST_OVER, LEAST_UNDER = 4, 0.5

# Not the pieces of a hyphenated one, nor what an apostrophe leaves open.
WHOLE_WORD = re.compile(r"(?<![\w'-])[^\W\d_]+(?:'[^\W\d_]+)*(?![\w'-])")
# Frequent there because of what some write about.
NOT_WORDS = "ee ia kseur pona pragma toki uu".split()
SPANISH_PLACES = "Argelia Atenas Berlín Egipto Finlandia Grecia Hawái Moscú Sevilla Suecia Tokio".split()
FRENCH_ELIDED = "c d j l m n s t qu jusqu lorsqu puisqu".split()

# A German noun comes after one of these far more often than a name does.
DETERMINERS = set(
    """
    der die das den dem des ein eine einen einem einer eines im am zum zur vom beim ins ans mein meine meinen meinem
    meiner dein deine deinen deinem deiner sein seine seinen seinem seiner ihr ihre ihren ihrem ihrer unser unsere
    unseren unserem unserer kein keine keinen keinem keiner diese dieser dieses diesen diesem jede jeder jedes jeden
    jedem viel viele
    """.split()
)
MIN_DETERMINED = 0.12
# Those that come without, and the polite pronouns.
BARE_NOUNS = set(
    """
    Bescheid Dank Deutsch Deutschland Dollar Europa Mittag Ordnung Recht Weihnachten Ihnen Ihr Ihre Ihrem Ihren Ihrer
    Ihres Sie
    """.split()
)
NOUN_ENDINGS = ("n", "en", "e", "s", "es")


class Usage:
    """How often the sentences have each word, and with which case where the start of one does not decide it."""

    def __init__(self, texts):
        self.counts, self.capital, self.lower, self.determined = Counter(), Counter(), Counter(), Counter()
        for text in texts:
            words = WHOLE_WORD.findall(text)
            self.counts.update(word.lower() for word in words)
            for before, word in zip(words, words[1:]):
                if word[0].isupper():
                    self.capital[word] += 1
                    self.determined[word] += before.lower() in DETERMINERS
                else:
                    self.lower[word] += 1
        self.total = self.counts.total()

    def is_capital(self, word):
        """Whether [word], in lowercase, is mostly written with a capital."""
        capital = self.capital[word.capitalize()]
        return capital > 0 and capital >= CAPITAL_SHARE * (capital + self.lower[word])

    def german_nouns(self):
        nouns = {w for w, n in self.capital.items() if n >= 3 and self.determined[w] >= MIN_DETERMINED * n}
        inflected = {
            w for w in self.capital
            if any(w.endswith(end) and w[:-len(end)] in nouns or w + end in nouns for end in NOUN_ENDINGS)
        }
        return nouns | inflected | BARE_NOUNS


def known_elsewhere(language):
    """The names in the lists the app comes with."""
    lines = (line for path in ASSETS.glob("common_*.tsv") for line in path.read_text(encoding="utf-8").splitlines())
    names = {line.split("\t")[0] for line in lines}
    return names | set(SPANISH_PLACES) if language == "es" else names


def is_wanted(language, word, count, known):
    """Whether a [word] the list lacks is one."""
    accent = language == "de" and word[0] in "äöü"
    if len(word) < 2 or word in NOT_WORDS or count < (MIN_COUNT_ACCENT if accent else MIN_COUNT):
        return False
    # "daß", as it was written until 1996.
    if language == "de" and "ß" in word and word.replace("ß", "ss") in known:
        return False
    # The engine reads what is on each side of a French apostrophe.
    return language != "fr" or word.split("'")[0] not in FRENCH_ELIDED


def weighed_words(language, words, usage):
    """Each word as it is spelled, with its count in the measure of the app's own lists."""
    counts = {word: math.exp(cls * NATS_PER_CLASS) for word, cls in words.items()}
    listed = {word.lower() for word in words}
    # What one use in the sentences is worth in that measure.
    unit = sum(counts.values()) / usage.total
    nouns = usage.german_nouns() if language == "de" else set()
    for word, count in counts.items():
        said = usage.counts[word.lower()]
        if word.lower() != word and word.lower() in words:
            continue
        if len(word) <= SHORT_WORD:
            count = min(count, max(said, 0.5) * unit * MOST_OVER)
        is_name = usage.is_capital(word.lower()) and word.capitalize() not in nouns
        counts[word] = count if is_name or said < MIN_COUNT else max(count, said * unit * LEAST_UNDER)
    elsewhere = known_elsewhere(language)
    known = listed | usage.counts.keys()
    for word, count in usage.counts.items():
        if word in listed or not is_wanted(language, word, count, known):
            continue
        weight = count * unit * LEAST_UNDER
        if not usage.is_capital(word):
            counts[word] = weight
        elif (name := word.capitalize()) in nouns:
            counts[name] = weight
        elif count >= MIN_NAME_COUNT and name in elsewhere:
            counts[name] = min(weight, NAME_FREQ)
    return counts


def main():
    language, words_path, sentences_path = sys.argv[1:4]
    _, words = common_words(words_path)
    texts = set(sentences(sentences_path))
    usage = Usage(texts)
    counts = weighed_words(language, words, usage)
    word_lines = ["# Words of the AOSP dictionary (Apache License 2.0), weighed and completed with the sentences of"
                  " tatoeba.org (CC BY 2.0). Made by tools/build_dictionaries.py"]
    word_lines += [f"{word}\t{max(1, round(count))}" for word, count in sorted(counts.items(), key=lambda e: (-e[1], e[0]))]

    nouns = usage.german_nouns() if language == "de" else set()
    capital = {noun.lower(): noun for noun in nouns if usage.is_capital(noun.lower())} if nouns else ALWAYS_CAPITAL
    credits = (
        "A dictionary for Kibo, https://github.com/iannellilorenzo/Kibo\n\n"
        "The words come from the word lists of the Android Open Source Project, under the Apache License 2.0 below,\n"
        "with other weights and more words. Those, the pairs and the next words were estimated from the sentences of\n"
        "https://tatoeba.org, under CC BY 2.0: https://creativecommons.org/licenses/by/2.0/\n\n"
    )
    files = {
        "LANGUAGE": language + "\n",
        "words.tsv": "\n".join(word_lines) + "\n",
        "pairs.tsv": "\n".join(pair_lines(language, texts, nouns)) + "\n",
        "next.tsv": "\n".join(next_lines(language, texts, nouns, capital)) + "\n",
        "LICENSE.txt": credits + (ROOT / "LICENSES" / "Apache-2.0.txt").read_text(encoding="utf-8"),
    }
    target = ROOT / "dictionaries" / f"kibo-{NAMES[language]}.kibodict"
    target.parent.mkdir(exist_ok=True)
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name, text in files.items():
            # Without the date, or the same words would make another file each time.
            archive.writestr(zipfile.ZipInfo(name), text, zipfile.ZIP_DEFLATED)
    print(f"{target.name}: {len(counts)} words, {len(counts) - len(words)} added, {target.stat().st_size // 1024} KB")


if __name__ == "__main__":
    main()
