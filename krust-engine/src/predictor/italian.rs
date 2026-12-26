//! Italian words no dictionary lists but any reader knows: regular verb forms ("proverò",
//! "provavi"), pronouns joined to a verb ("aiutarvi", "portarglielo") and adverbs in "-mente".
//! The AOSP list is drawn from encyclopedic text, so the first and second persons people write
//! to each other are mostly missing from it. So are the words made from others: "tesorino",
//! "giornataccia", "minigonna", "replicatore". Each form is accepted only through a listed word.

use super::*;

/// Endings that follow the stem in each conjugation, infinitive first, nouns and adjectives of the verb last.
const ARE: &[&str] = &[
    "are", "o", "i", "a", "iamo", "ate", "ano", "avo", "avi", "ava", "avamo", "avate", "avano", "ai", "asti", "ò",
    "ammo", "aste", "arono", "erò", "erai", "erà", "eremo", "erete", "eranno", "erei", "eresti", "erebbe", "eremmo",
    "ereste", "erebbero", "ino", "iate", "assi", "asse", "assimo", "assero", "ando", "ato", "ata", "ati",
    "atore", "atori", "atrice", "atrici", "abile", "abili",
];
const ERE: &[&str] = &[
    "ere", "o", "i", "e", "iamo", "ete", "ono", "evo", "evi", "eva", "evamo", "evate", "evano", "erò", "erai", "erà",
    "eremo", "erete", "eranno", "erei", "eresti", "erebbe", "eremmo", "ereste", "erebbero", "a", "ano", "iate", "essi",
    "esse", "essimo", "essero", "este", "endo", "uto", "uta", "uti", "ute", "ei", "esti", "é", "emmo", "erono",
    "itore", "itori", "itrice", "itrici", "ibile", "ibili",
];
const IRE: &[&str] = &[
    "ire", "o", "i", "e", "iamo", "ite", "ono", "isco", "isci", "isce", "iscono", "isca", "iscano", "ivo", "ivi",
    "iva", "ivamo", "ivate", "ivano", "irò", "irai", "irà", "iremo", "irete", "iranno", "irei", "iresti", "irebbe",
    "iremmo", "ireste", "irebbero", "a", "ano", "iate", "issi", "isse", "issimo", "issero", "iste", "endo", "ito",
    "ita", "iti", "ii", "isti", "ì", "immo", "irono", "itore", "itori", "itrice", "itrici", "ibile", "ibili",
];
/// Each conjugation: the infinitive, the one of its reflexive verbs, and the endings.
const CONJUGATIONS: [(&str, &str, &[&str]); 3] = [("are", "arsi", ARE), ("ere", "ersi", ERE), ("ire", "irsi", IRE)];
/// Imperatives that take a pronoun and end like no regular one.
const IRREGULAR_IMPERATIVES: &[&str] = &["vieni", "tieni"];
/// Imperatives that double the first letter of the pronoun: "dammi", "fallo", "vattene".
const SHORT_IMPERATIVES: &[&str] = &["da", "di", "fa", "sta", "va"];
/// Futures and conditionals that drop the vowel of the infinitive, and what follows them.
const SHORT_FUTURES: &[&str] = &[
    "sar", "star", "dar", "far", "avr", "andr", "potr", "dovr", "sapr", "vedr", "vivr", "cadr", "verr", "terr", "vorr",
    "berr", "rimarr", "varr",
];
const FUTURE: &[&str] = &["ò", "ai", "à", "emo", "ete", "anno", "ei", "esti", "ebbe", "emmo", "este", "ebbero"];
/// Pronouns a verb takes at its end, longest first so "glielo" is not read as "lo".
const PRONOUNS: &[&str] = &[
    "gliela", "gliele", "glieli", "glielo", "gliene", "cela", "cele", "celi", "celo", "cene", "mela", "mele", "meli",
    "melo", "mene", "sela", "sele", "seli", "selo", "sene", "tela", "tele", "teli", "telo", "tene", "vela", "vele",
    "veli", "velo", "vene", "gli", "ci", "la", "le", "li", "lo", "mi", "ne", "si", "ti", "vi",
];
/// Endings that make a small, big, bad or very much so of a word: "tesorino", "librone", "bruttissimo".
const SHADES: &[&str] = &[
    "ino", "ina", "ini", "ine", "etto", "etta", "etti", "ette", "one", "ona", "oni", "accio", "accia", "acci", "acce",
    "uccio", "uccia", "ucci", "ucce", "issimo", "issima", "issimi", "issime",
];
/// What is written joined to the word after it, and is no word a forgotten space could leave there.
const PREFIXES: &[&str] = &[
    "mini", "maxi", "mega", "micro", "macro", "nano", "multi", "semi", "anti", "ultra", "iper", "inter", "vice", "neo",
    "pseudo", "tele", "bio", "psico", "elettro",
];
/// Words an apostrophe shortens before the next one: "dell'acqua", "quest'anno".
pub(super) const ELIDED: &[&str] = &[
    "l", "un", "dell", "all", "dall", "nell", "sull", "coll", "d", "c", "s", "m", "t", "v", "n", "quell", "quest",
    "nessun", "ciascun", "qualcun", "alcun", "bell", "sant", "tutt", "anch", "com", "dov", "cos", "quand", "quant",
    "qualcos", "nient", "mezz", "senz", "sott", "altr", "grand", "buon", "cent", "quattr", "pover", "degl",
    "agl", "dagl", "negl", "sugl", "gl", "ch", "quarant", "cinquant", "trent", "vent", "ottant", "sessant", "settant",
];

/// Words an apostrophe cuts short, where it stands for no accent: "po'", "fa'".
const CUT_SHORT: &[&str] = &["po", "di", "da", "fa", "va", "sta", "be", "to", "mo", "de", "ca"];

/// Words that are others without their accent, or the apostrophe of "po'", and what they never come
/// after unless they lack it.
/// Only where nobody who writes with accents would mean the bare word: "Marco arrivo" may well be
/// a message to Marco, and "non da" goes on with "solo".
const ACCENTED_AFTER: &[(&str, &str, &[&str])] = &[
    ("e", "è", &["non", "si", "mi", "ti", "ci", "vi", "gli", "che", "chi", "qual", "ma", "ed"]),
    ("da", "dà", &["mi", "ti", "ci", "vi", "gli", "le", "lo"]),
    ("li", "lì", &[
        "da", "di", "fin", "è", "era", "sono", "sei", "siamo", "ero", "eri", "erano", "sta", "stai", "resta", "rimani",
        "andare", "andato", "andata", "stare", "stato", "stata", "essere", "arrivare", "entrare",
    ]),
    ("la", "là", &["di", "fin"]),
    ("te", "tè", &["il", "un", "del"]),
    ("se", "sé", &["a", "di", "da", "in", "con", "per", "tra", "fra"]),
    ("si", "sì", &["di"]),
    ("po", "po'", &["un", "altro", "bel"]),
    ("meta", "metà", &["a"]),
];

/// Words people write to each other far less than the accented one on the same letters, and the words
/// before them that say they are meant all the same: "papa" is "papà", but "il papa" is not.
const ACCENTED_UNLESS_AFTER: &[(&str, &str, &[&str])] = &[
    ("papa", "papà", &["il", "del", "al", "dal", "un", "sul", "nel", "ex", "nuovo", "primo", "quel", "questo", "ogni"]),
    ("faro", "farò", &["il", "del", "al", "dal", "un", "sul", "nel", "vecchio", "nuovo", "quel", "questo", "ogni"]),
    ("massi", "massì", &[
        "i", "dei", "di", "ai", "sui", "nei", "coi", "con", "tra", "fra", "quei", "questi", "alcuni", "molti",
        "pochi", "altri", "due", "tre", "grandi", "grossi", "enormi", "caduta", "sassi",
    ]),
];

/// After these a verb in "-o" lacks the accent of the past: "si sveglio" is "si svegliò".
const THIRD_PERSONS: &[&str] = &["si", "lui", "lei"];
/// But for these: other words as well, or what follows "sì" or "da lui" without a comma ("si arrivo").
const NO_PAST: &[&str] = &[
    "addosso", "adoro", "amo", "arrivo", "ascolto", "aspetto", "attraverso", "capitano", "chiamo", "compro", "confermo",
    "controllo", "dato", "detto", "entro", "gioco", "guardo", "incontro", "lavoro", "mando", "mangio", "meno", "parlo",
    "penso", "perdono", "porto", "presto", "provo", "ricordo", "riguardo", "rischio", "sono", "spero", "studio",
    "torno", "uso", "verso",
];

/// About how many syllables a word has: its runs of vowels.
fn syllables(word: &str) -> usize {
    word.split(|c: char| !"aeiou".contains(base_char(c))).filter(|vowels| !vowels.is_empty()).count()
}

impl PredictorEngine {
    fn lists_italian(&self, parts: &[&str]) -> bool {
        let letters = parts.iter().flat_map(|part| part.chars());
        self.inner.freqs_spelled(letters).is_some_and(|f| f.listed && f.mask & LANG_IT != 0)
            || self.inner.rare_words[LANG_IT.trailing_zeros() as usize].binary_search(&parts_hash(parts)).is_ok()
    }

    /// A regular form of a listed infinitive, whose stem is long enough not to be there by chance.
    fn conjugates(&self, word: &str) -> bool {
        self.conjugates_from(word, 3)
    }

    fn conjugates_from(&self, word: &str, min_stem: usize) -> bool {
        CONJUGATIONS.iter().any(|&(infinitive, reflexive, endings)| {
            endings.iter().any(|&ending| {
                let Some(stem) = word.strip_suffix(ending).filter(|stem| stem.chars().count() >= min_stem) else {
                    return false;
                };
                let of_verb = |stem: &str, vowel: &str| {
                    self.lists_italian(&[stem, vowel, infinitive]) || self.lists_italian(&[stem, vowel, reflexive])
                };
                // "mattiniere" is no verb.
                if !(infinitive == "ere" && stem.ends_with('i')) && of_verb(stem, "") {
                    return true;
                }
                // "giocare" hardens into "giocherò".
                if infinitive == "are"
                    && ending.starts_with(['e', 'i'])
                    && stem.strip_suffix('h').is_some_and(|hard| hard.ends_with(['c', 'g']) && of_verb(hard, ""))
                {
                    return true;
                }
                // "mangiare" loses its i in "mangerò", "negoziare" in "negoziamo".
                let may_lose_i = ending.starts_with('i') || (ending.starts_with('e') && stem.ends_with(['c', 'g']));
                infinitive != "ire" && may_lose_i && of_verb(stem, "i")
            })
        })
    }

    /// Whether no list holds `typed` but it is an Italian word with an ending of `SHADES`, or a listed one behind a prefix.
    pub(super) fn derives(&self, typed: &str) -> bool {
        let word = typed.to_lowercase();
        if self.inner.active_lang_mask & LANG_IT == 0 || self.lexicon_freqs(&word).is_some() {
            return false;
        }
        let shaded = SHADES.iter().any(|shade| {
            let Some(stem) = word.strip_suffix(shade).filter(|stem| stem.chars().count() >= 3) else { return false };
            // "fuoco" hardens into "fuochino".
            let stem = stem.strip_suffix('h').filter(|hard| hard.ends_with(['c', 'g'])).unwrap_or(stem);
            ["o", "a", "e", "i", "à"].iter().any(|vowel| self.lists_italian(&[stem, vowel]))
        });
        shaded
            || PREFIXES.iter().any(|prefix| {
                word.strip_prefix(prefix).is_some_and(|rest| rest.chars().count() >= 4 && self.lists_italian(&[rest]))
            })
    }

    fn takes_pronoun(&self, word: &str) -> bool {
        PRONOUNS.iter().any(|&pronoun| {
            let Some(verb) = word.strip_suffix(pronoun).filter(|verb| verb.chars().count() >= 3) else {
                return false;
            };
            if IRREGULAR_IMPERATIVES.contains(&verb)
                || verb.strip_suffix(&pronoun[..1]).is_some_and(|short| SHORT_IMPERATIVES.contains(&short))
            {
                return true;
            }
            if verb.ends_with('r') {
                // "portare" gives "portarmi", "porre" gives "porlo".
                return self.lists_italian(&[verb, "e"]) || self.lists_italian(&[verb, "re"]);
            }
            // "provandolo", "proviamolo", "provatelo", and the imperative "provalo".
            let takes_any = ["ando", "endo", "iamo", "ate", "ete", "ite"].iter().any(|end| verb.ends_with(end));
            let is_participle = ["ato", "uto", "ito"].iter().any(|end| verb.ends_with(end));
            (takes_any && self.lists_italian(&[verb]))
                || ((takes_any || is_participle || !verb.ends_with('o')) && self.conjugates_from(verb, 2))
        })
    }

    fn short_future(word: &str) -> bool {
        FUTURE.iter().any(|end| word.strip_suffix(end).is_some_and(|stem| SHORT_FUTURES.contains(&stem)))
    }

    /// How Italian writes letters no dictionary lists, with the case they were typed in: as they
    /// are when they spell a regular form, with the accent they lack in a future ("provero"), or
    /// with the one an apostrophe stands for ("perche'").
    pub(super) fn unlisted_italian(&self, typed: &str) -> Option<String> {
        if self.inner.active_lang_mask & LANG_IT == 0 {
            return None;
        }
        let lower = typed.to_lowercase();
        if let Some(bare) = lower.strip_suffix(['\'', '\u{2019}']) {
            if CUT_SHORT.contains(&bare) {
                return Some(typed.to_string());
            }
            return Some(with_case_of(typed, self.accented(bare)?));
        }
        if lower.chars().count() < 5 || !lower.chars().all(char::is_alphabetic) || self.lexicon_freqs(&lower).is_some() {
            return None;
        }
        let adverb = |stem: &str| self.lists_italian(&[stem]) || self.lists_italian(&[stem, "e"]);
        if self.conjugates(&lower)
            || Self::short_future(&lower)
            || self.takes_pronoun(&lower)
            || lower.strip_suffix("mente").is_some_and(adverb)
        {
            return Some(typed.to_string());
        }
        self.future_without_accent(&lower).map(|word| with_case_of(typed, word))
    }

    /// What `typed` stands for where the word before leaves no doubt that it lacks an accent.
    pub(super) fn accented_after(&self, typed: &str, prev_word: &str) -> Option<String> {
        if self.inner.active_lang_mask & LANG_IT == 0 {
            return None;
        }
        let is_typed = |bare: &str| bare.chars().eq(typed.chars().flat_map(char::to_lowercase));
        let is_known = |accented| self.lexicon_freqs(accented).is_some_and(|f| f.mask & LANG_IT != 0);
        // A capital within a sentence is typed on purpose: "con Papa Francesco".
        let is_name = !matches!(prev_word, "" | ",") && typed.starts_with(char::is_uppercase);
        let by_heart = ACCENTED_AFTER
            .iter()
            .find(|(bare, _, before)| is_typed(bare) && before.contains(&prev_word))
            .or_else(|| {
                ACCENTED_UNLESS_AFTER.iter().find(|&&(bare, accented, before)| {
                    is_typed(bare) && !is_name && !before.contains(&prev_word) && is_known(accented)
                })
            });
        let accented = match by_heart {
            Some(&(_, accented, _)) => accented.to_string(),
            None if THIRD_PERSONS.contains(&prev_word) => self.past_without_accent(typed)?,
            None => return None,
        };
        (!self.inner.blocked_words.contains(accented.as_str())).then(|| with_case_of(typed, accented))
    }

    /// The past of a third person that `typed` spells but for its accent: "sveglio" is "svegliò".
    fn past_without_accent(&self, typed: &str) -> Option<String> {
        let lower = typed.to_lowercase();
        let stem = lower.strip_suffix('o')?;
        let has_past = !NO_PAST.contains(&lower.as_str())
            && self.lists_italian(&[stem, "are"])
            && self.lists_italian(&[stem, "ò"]);
        has_past.then(|| format!("{stem}ò"))
    }

    /// Whether the accents of `typed` are to stay, where `best` would be written instead. They take a long
    /// press, so nobody types one by accident: a word that has it is the one meant ("sì", however much
    /// commoner "si" is), and an unknown one keeps it at its end unless it is short ("quì", "stà").
    pub(super) fn accent_is_meant(&self, typed: &str, best: Option<&String>) -> bool {
        let Some(best) = best.filter(|_| has_accent(typed)) else { return false };
        let lower: String = typed.chars().map(normalize_apostrophe).flat_map(char::to_lowercase).collect();
        let same_letters = skeleton(best).eq(skeleton(&lower));
        if same_letters && has_accent(best) {
            return false;
        }
        let mask = self.inner.active_lang_mask;
        self.lexicon_freqs(&lower).is_some_and(|f| f.mask & mask != 0)
            || self.is_rare_word(&lower, mask)
            || (mask & LANG_IT != 0 && self.conjugates(&lower))
            || (same_letters && lower.ends_with(|c: char| !c.is_ascii()) && syllables(&lower) > 1)
    }

    /// Only futures: a past such as "pensò" without its accent is the present "penso".
    fn future_without_accent(&self, word: &str) -> Option<String> {
        let stem = word.strip_suffix(['o', 'a']).filter(|stem| stem.ends_with("er") || stem.ends_with("ir"))?;
        let accented = format!("{stem}{}", if word.ends_with('o') { 'ò' } else { 'à' });
        self.conjugates(&accented).then_some(accented)
    }

    /// The word `bare` becomes with an accent on its last vowel.
    fn accented(&self, bare: &str) -> Option<String> {
        let vowel = bare.chars().next_back()?;
        let accents: &[char] = match vowel {
            'a' => &['à'],
            'e' => &['è', 'é'],
            'i' => &['ì'],
            'o' => &['ò'],
            'u' => &['ù'],
            _ => return None,
        };
        let stem = bare.strip_suffix(vowel)?;
        accents
            .iter()
            .map(|accent| format!("{stem}{accent}"))
            .filter_map(|word| Some((self.lexicon_freqs(&word)?.max_in(LANG_IT), word)))
            .filter(|&(freq, _)| freq > 0)
            .max()
            .map(|(_, word)| word)
            .or_else(|| self.future_without_accent(bare))
    }
}
