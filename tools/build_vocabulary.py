"""Builds the common words Kibo comes with, app/src/main/assets/common_<language>.tsv.

    python tools/build_vocabulary.py it_wordlist.combined.gz en_US_wordlist.combined.gz en_GB_wordlist.combined.gz

They are the words of the Android Open Source Project's own lists (Apache License 2.0). Lists of the
same language are joined. All their words are kept, however rare: autocorrect and the spell checker
take a word they do not know for a slip.
https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/refs/heads/main/dictionaries
"""

import gzip
import math
import re
import sys
from pathlib import Path

ASSETS = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "assets"
# As the engine turns a binary dictionary's classes into counts: AOSP_NATS_PER_CLASS in predictor.rs.
NATS_PER_CLASS = 16.118 / 255
# Foreign words, symbols and pieces of names, frequent in the encyclopedia the lists come from: in a text
# they are slips of short words people write all the time. Counted as rare, they are kept only when no
# such word is near.
FRAGMENTS = {
    "it": """
        ab air aka an ar ars at au aut ba bad bay bey bi big bob bon bow bye cap cat cha cin cit co com cos
        cu cut dan day dee dl dot dry ei el end es eta evo exe fig fil fr ft ga gen go hi hip hit hp ibn ice
        ife ing int ip job jr jus key lat les lit log los las lu lux may men mir mo mol mr new op or par pi
        pin por pot pt ra rad ras ray rei rem rex ro rue sen sex sh sir spp st sum tam tap tau ted tel ten
        tip ton une vis vol von vu
    """.split(),
    "en": """
        ala bel che cit dal dei dit ene esp eta hui id ius las lat leu ma mai mal mar mia mir moi ng pa pia
        qui rei ta tam tet una uno yom
    """.split(),
}
ENTRY = re.compile(r"^ word=([^,]+),f=(\d+),flags=([^,]*)")


def common_words(path):
    """The language of the list and its words' classes."""
    lines = gzip.open(path, "rt", encoding="utf-8").read().splitlines()
    language = re.search(r"locale=([a-z]+)", lines[0])[1]
    words = {}
    for line in lines:
        entry = ENTRY.match(line)
        if not entry or "not_a_word=true" in line or entry[3] in ("offensive", "nonword"):
            continue
        word = entry[1]
        # Digits, dots and lone letters teach the engine nothing; one-letter words are in kibo_<language>.tsv.
        if re.fullmatch(r"[^\W\d_]+(?:['’-][^\W\d_]+)*['’]?", word):
            words[word] = int(entry[2])
    return language, words


def main():
    languages = {}
    for path in sys.argv[1:]:
        language, words = common_words(path)
        joined = languages.setdefault(language, {})
        for word, cls in words.items():
            joined[word] = max(cls, joined.get(word, 0))
    for language, words in languages.items():
        for word in FRAGMENTS.get(language, ()):
            if word in words:
                words[word] = 0
        best_first = sorted(words.items(), key=lambda entry: -entry[1])
        lines = [f"{word}\t{max(1, round(math.exp(cls * NATS_PER_CLASS)))}" for word, cls in best_first]
        header = "# Words of the AOSP dictionary, Apache License 2.0. Made by tools/build_vocabulary.py"
        target = ASSETS / f"common_{language}.tsv"
        target.write_text("\n".join([header, *lines]) + "\n", encoding="utf-8", newline="\n")
        print(f"{target.name}: {len(words)} words, {target.stat().st_size // 1024} KB")


if __name__ == "__main__":
    main()
