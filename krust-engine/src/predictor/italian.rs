//! Italian words no dictionary lists but any reader knows: regular verb forms ("proverò",
//! "provavi"), pronouns joined to a verb ("aiutarvi", "portarglielo") and adverbs in "-mente".
//! The AOSP list is drawn from encyclopedic text, so the first and second persons people write
//! to each other are mostly missing from it. Each form is accepted only through a listed word.

use super::*;

/// Endings that follow the stem in each conjugation, infinitive first.
const ARE: &[&str] = &[
    "are", "o", "i", "a", "iamo", "ate", "ano", "avo", "avi", "ava", "avamo", "avate", "avano", "ai", "asti", "ò",
    "ammo", "aste", "arono", "erò", "erai", "erà", "eremo", "erete", "eranno", "erei", "eresti", "erebbe", "eremmo",
    "ereste", "erebbero", "ino", "iate", "assi", "asse", "assimo", "assero", "ando", "ato", "ata", "ati",
];
const ERE: &[&str] = &[
    "ere", "o", "i", "e", "iamo", "ete", "ono", "evo", "evi", "eva", "evamo", "evate", "evano", "erò", "erai", "erà",
    "eremo", "erete", "eranno", "erei", "eresti", "erebbe", "eremmo", "ereste", "erebbero", "a", "ano", "iate", "essi",
    "esse", "essimo", "essero", "este", "endo", "uto", "uta", "uti", "ute", "ei", "esti", "é", "emmo", "erono",
];
const IRE: &[&str] = &[
    "ire", "o", "i", "e", "iamo", "ite", "ono", "isco", "isci", "isce", "iscono", "isca", "iscano", "ivo", "ivi",
    "iva", "ivamo", "ivate", "ivano", "irò", "irai", "irà", "iremo", "irete", "iranno", "irei", "iresti", "irebbe",
    "iremmo", "ireste", "irebbero", "a", "ano", "iate", "issi", "isse", "issimo", "issero", "iste", "endo", "ito",
    "ita", "iti", "ii", "isti", "ì", "immo", "irono",
];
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
    ("te", "tè", &["il", "un", "del"]),
    ("si", "sì", &["di"]),
    ("po", "po'", &["un", "altro", "bel"]),
    ("papa", "papà", &["mio", "tuo"]),
    ("meta", "metà", &["a"]),
    ("faro", "farò", &["io", "non", "lo", "la", "le", "mi", "ti", "ci", "vi", "gli"]),
];

impl PredictorEngine {
    fn lists_italian(&self, parts: &[&str]) -> bool {
        let s = &self.inner;
        let mut node = 0usize;
        for ch in parts.iter().flat_map(|part| part.chars()) {
            let Some(next) = s.nodes[node].find_child(ch) else { return false };
            node = next;
        }
        s.word_freqs_of(&s.nodes[node]).is_some_and(|f| f.listed && f.mask & LANG_IT != 0)
    }

    /// A regular form of a listed infinitive.
    fn conjugates(&self, word: &str) -> bool {
        [("are", ARE), ("ere", ERE), ("ire", IRE)].iter().any(|&(infinitive, endings)| {
            endings.iter().any(|&ending| {
                let Some(stem) = word.strip_suffix(ending).filter(|stem| stem.chars().count() >= 3) else {
                    return false;
                };
                if self.lists_italian(&[stem, infinitive]) {
                    return true;
                }
                // "giocare" hardens into "giocherò", "mangiare" loses its i in "mangerò".
                infinitive == "are"
                    && ending.starts_with(['e', 'i'])
                    && (stem.strip_suffix('h').is_some_and(|hard| hard.ends_with(['c', 'g']) && self.lists_italian(&[hard, infinitive]))
                        || (stem.ends_with(['c', 'g']) && self.lists_italian(&[stem, "i", infinitive])))
            })
        })
    }

    fn takes_pronoun(&self, word: &str) -> bool {
        PRONOUNS.iter().any(|&pronoun| {
            let Some(verb) = word.strip_suffix(pronoun).filter(|verb| verb.chars().count() >= 3) else {
                return false;
            };
            if verb.ends_with('r') {
                // "portare" gives "portarmi", "porre" gives "porlo".
                return self.lists_italian(&[verb, "e"]) || self.lists_italian(&[verb, "re"]);
            }
            // "provandolo", "proviamolo", "provatelo", and the imperative "provalo".
            let takes_any = ["ando", "endo", "iamo", "ate", "ete", "ite"].iter().any(|end| verb.ends_with(end));
            (takes_any && self.lists_italian(&[verb])) || ((takes_any || !verb.ends_with('o')) && self.conjugates(verb))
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
            return Some(Self::with_case_of(typed, self.accented(bare)?));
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
        self.future_without_accent(&lower).map(|word| Self::with_case_of(typed, word))
    }

    /// What `typed` stands for where the word before leaves no doubt that it lacks an accent.
    pub(super) fn accented_after(&self, typed: &str, prev_word: &str) -> Option<String> {
        if self.inner.active_lang_mask & LANG_IT == 0 {
            return None;
        }
        let &(_, accented, _) = ACCENTED_AFTER.iter().find(|(bare, _, before)| {
            bare.chars().eq(typed.chars().flat_map(char::to_lowercase)) && before.contains(&prev_word)
        })?;
        (!self.inner.blocked_words.contains(accented)).then(|| Self::with_case_of(typed, accented.to_string()))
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

    pub(super) fn with_case_of(typed: &str, word: String) -> String {
        let mut letters = typed.chars().filter(|c| c.is_alphabetic());
        match (letters.next().is_some_and(char::is_uppercase), letters.next().is_some_and(char::is_uppercase)) {
            (true, true) => word.to_uppercase(),
            (true, false) => {
                let mut chars = word.chars();
                chars.next().map_or_else(String::new, |first| first.to_uppercase().chain(chars).collect())
            }
            _ => word,
        }
    }
}
