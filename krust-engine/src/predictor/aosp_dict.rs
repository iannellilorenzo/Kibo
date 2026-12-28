//! Reader for AOSP LatinIME binary dictionaries, format versions 2/201/202: the single-file
//! `main_xx.dict` shipped by AOSP-derived keyboards. Layout follows LatinIME's `FormatSpec` and
//! `Ver2DictDecoder`: a header, then a Patricia trie of "PtNode arrays" whose terminal nodes
//! carry a log-scale probability class and, optionally, a list of likely next words.

const MAGIC: u32 = 0x9BC1_3AFE;
const CHAR_TERMINATOR: u32 = 0x1F;

const FLAG_CHILDREN_MASK: u8 = 0xC0;
const FLAG_MULTIPLE_CHARS: u8 = 0x20;
const FLAG_TERMINAL: u8 = 0x10;
const FLAG_SHORTCUTS: u8 = 0x08;
const FLAG_BIGRAMS: u8 = 0x04;
const FLAG_NOT_A_WORD: u8 = 0x02;

const ATTR_HAS_NEXT: u8 = 0x80;
const ATTR_OFFSET_NEGATIVE: u8 = 0x40;
const ATTR_ADDRESS_MASK: u8 = 0x30;
const ATTR_FREQ_MASK: u8 = 0x0F;

const MAX_CLASS: u8 = 255;
const MAX_BIGRAM_CLASS: f32 = 15.0;
const MAX_DEPTH: usize = 64;
// Real dictionaries have well under a million nodes; the cap bounds the work on corrupt files
// whose child pointers make several parents share a subtree.
const MAX_NODES: usize = 4_000_000;

pub struct AospDict {
    /// Words and their unigram probability class, 0..=255 on a log scale.
    pub words: Vec<(String, u8)>,
    /// (previous word, next word, classes the pair adds to the next word's unigram class).
    pub bigrams: Vec<(u32, u32, f32)>,
}

type Result<T> = std::result::Result<T, &'static str>;
const TRUNCATED: &str = "truncated AOSP dictionary";

struct Walker<'a> {
    buf: &'a [u8],
    pos: usize,
    word: String,
    /// Version 202 may remap one-byte characters 0x20.. to the dictionary's most used code points.
    code_point_table: Vec<u32>,
    nodes_seen: usize,
    words: Vec<(String, u8)>,
    word_at_node: std::collections::HashMap<usize, u32>,
    /// (previous word, address of the next word's PtNode, 4-bit bigram class).
    pending_bigrams: Vec<(u32, usize, u8)>,
}

impl<'a> Walker<'a> {
    fn new(buf: &'a [u8]) -> Self {
        Walker {
            buf,
            pos: 4,
            word: String::with_capacity(48),
            code_point_table: Vec::new(),
            nodes_seen: 0,
            words: Vec::new(),
            word_at_node: std::collections::HashMap::new(),
            pending_bigrams: Vec::new(),
        }
    }

    /// Checks the format version and reads the header's key/value attributes, up to where the
    /// node arrays start.
    fn header(&mut self) -> Result<(usize, Vec<(String, String)>)> {
        if !matches!(self.uint(2)?, 2 | 201 | 202) {
            return Err("unsupported AOSP dictionary version (only single-file v2 dictionaries)");
        }
        // Format option flags: nothing this reader depends on.
        self.uint(2)?;
        let header_size = self.uint(4)?;
        if header_size < 12 || header_size >= self.buf.len() {
            return Err("invalid AOSP dictionary header");
        }
        let mut attributes = Vec::new();
        while self.pos < header_size {
            let key = self.header_string()?;
            let value = self.header_string()?;
            attributes.push((key, value));
        }
        Ok((header_size, attributes))
    }

    fn byte(&mut self) -> Result<u8> {
        let b = *self.buf.get(self.pos).ok_or(TRUNCATED)?;
        self.pos += 1;
        Ok(b)
    }

    fn uint(&mut self, bytes: usize) -> Result<usize> {
        let mut v = 0usize;
        for _ in 0..bytes {
            v = (v << 8) | self.byte()? as usize;
        }
        Ok(v)
    }

    /// Bytes 0x20..=0xFF are one-byte characters; anything else is a 0x00..0x1E byte plus two
    /// more bytes of code point.
    fn code_point(&mut self) -> Result<u32> {
        let b = self.byte()? as u32;
        if b == CHAR_TERMINATOR {
            return Ok(b);
        }
        if b >= 0x20 {
            return Ok(self.code_point_table.get(b as usize - 0x20).copied().unwrap_or(b));
        }
        Ok((b << 16) | self.uint(2)? as u32)
    }

    fn header_string(&mut self) -> Result<String> {
        let mut out = String::new();
        loop {
            let cp = self.code_point()?;
            if cp == CHAR_TERMINATOR {
                return Ok(out);
            }
            out.push(char::from_u32(cp).ok_or("invalid character in AOSP dictionary header")?);
        }
    }

    fn push_char(&mut self, cp: u32) -> Result<()> {
        self.word.push(char::from_u32(cp).ok_or("invalid character in AOSP dictionary")?);
        Ok(())
    }

    fn walk_array(&mut self, pos: usize, depth: usize) -> Result<()> {
        if depth > MAX_DEPTH {
            return Err("AOSP dictionary trie is too deep");
        }
        self.pos = pos;
        let first = self.byte()? as usize;
        let count = if first & 0x80 == 0 { first } else { ((first & 0x7F) << 8) | self.byte()? as usize };
        for _ in 0..count {
            self.nodes_seen += 1;
            if self.nodes_seen > MAX_NODES {
                return Err("AOSP dictionary has too many nodes");
            }
            let prefix_len = self.word.len();
            let children = self.node()?;
            let next_node = self.pos;
            if let Some(children) = children {
                self.walk_array(children, depth + 1)?;
                self.pos = next_node;
            }
            self.word.truncate(prefix_len);
        }
        Ok(())
    }

    /// Reads a node, whose characters go after those of `word`. Returns where its children are, if any.
    fn node(&mut self) -> Result<Option<usize>> {
        let node_pos = self.pos;
        let flags = self.byte()?;
        self.characters(flags)?;
        let word_idx = if flags & FLAG_TERMINAL != 0 { self.word_ending(node_pos, flags)? } else { None };

        // Children addresses are unsigned offsets from the address field itself, so every
        // jump moves forward and the walk always terminates.
        let address_field = self.pos;
        let child_offset = match flags & FLAG_CHILDREN_MASK {
            0x00 => 0,
            0x40 => self.uint(1)?,
            0x80 => self.uint(2)?,
            _ => self.uint(3)?,
        };
        if flags & FLAG_SHORTCUTS != 0 {
            let list_start = self.pos;
            let size = self.uint(2)?;
            self.pos = list_start + size.max(2);
        }
        if flags & FLAG_BIGRAMS != 0 {
            self.next_words(word_idx)?;
        }
        Ok((child_offset != 0).then_some(address_field + child_offset))
    }

    fn characters(&mut self, flags: u8) -> Result<()> {
        let first = self.code_point()?;
        self.push_char(first)?;
        if flags & FLAG_MULTIPLE_CHARS == 0 {
            return Ok(());
        }
        loop {
            let cp = self.code_point()?;
            if cp == CHAR_TERMINATOR {
                return Ok(());
            }
            self.push_char(cp)?;
        }
    }

    /// Keeps `word`, which ends at the node at `node_pos`: its index, unless it is marked as no word.
    fn word_ending(&mut self, node_pos: usize, flags: u8) -> Result<Option<u32>> {
        let class = self.byte()?;
        if flags & FLAG_NOT_A_WORD != 0 {
            return Ok(None);
        }
        let idx = self.words.len() as u32;
        self.words.push((self.word.clone(), class));
        self.word_at_node.insert(node_pos, idx);
        Ok(Some(idx))
    }

    /// The words likely after the one at `word_idx`, by the address of their nodes.
    fn next_words(&mut self, word_idx: Option<u32>) -> Result<()> {
        loop {
            let attr = self.byte()?;
            let base = self.pos;
            let offset = match attr & ATTR_ADDRESS_MASK {
                0x10 => self.uint(1)?,
                0x20 => self.uint(2)?,
                0x30 => self.uint(3)?,
                _ => return Err("bigram without address in AOSP dictionary"),
            };
            let target = if attr & ATTR_OFFSET_NEGATIVE != 0 { base.checked_sub(offset) } else { Some(base + offset) };
            if let (Some(prev), Some(target)) = (word_idx, target) {
                self.pending_bigrams.push((prev, target, attr & ATTR_FREQ_MASK));
            }
            if attr & ATTR_HAS_NEXT == 0 {
                return Ok(());
            }
        }
    }
}

pub fn is_aosp_dict(bytes: &[u8]) -> bool {
    bytes.len() >= 4 && u32::from_be_bytes([bytes[0], bytes[1], bytes[2], bytes[3]]) == MAGIC
}

/// The dictionary's `locale` header attribute ("it", "en_US"), read without walking the words.
pub fn locale(bytes: &[u8]) -> Option<String> {
    if !is_aosp_dict(bytes) {
        return None;
    }
    let (_, attributes) = Walker::new(bytes).header().ok()?;
    attributes.into_iter().find(|(key, _)| key == "locale").map(|(_, value)| value)
}

pub fn parse(bytes: &[u8]) -> Result<AospDict> {
    if !is_aosp_dict(bytes) {
        return Err("not an AOSP dictionary");
    }
    let mut w = Walker::new(bytes);
    let (header_size, attributes) = w.header()?;
    if let Some((_, table)) = attributes.iter().find(|(key, _)| key == "codePointTable") {
        w.code_point_table = table.chars().map(|c| c as u32).collect();
    }
    w.walk_array(header_size, 0)?;

    // LatinIME's reconstructBigramFrequency: the 4-bit class splits the distance between the
    // next word's unigram class and the maximum into 16.5 steps.
    let bigrams = w
        .pending_bigrams
        .iter()
        .filter_map(|&(prev, target, class)| {
            let next = *w.word_at_node.get(&target)?;
            let unigram = w.words[next as usize].1 as f32;
            let lift = (MAX_CLASS as f32 - unigram) * (class as f32 + 1.0) / (MAX_BIGRAM_CLASS + 1.5);
            Some((prev, next, lift))
        })
        .collect();
    Ok(AospDict { words: w.words, bigrams })
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;
    use std::collections::BTreeMap;

    #[test]
    fn locale_comes_from_the_header_attributes() {
        let attributes = b"version\x1F1\x1Flocale\x1Fit\x1F";
        let header_size = 12 + attributes.len();
        let mut bytes = MAGIC.to_be_bytes().to_vec();
        bytes.extend_from_slice(&2u16.to_be_bytes());
        bytes.extend_from_slice(&0u16.to_be_bytes());
        bytes.extend_from_slice(&(header_size as u32).to_be_bytes());
        bytes.extend_from_slice(attributes);
        bytes.push(0);
        assert_eq!(locale(&bytes).as_deref(), Some("it"));
        assert_eq!(locale(&encode(&[("ciao", 200)], &[])), None);
        assert_eq!(locale(b"word 12"), None);
    }

    #[derive(Default)]
    struct Node {
        class: Option<u8>,
        next_words: Vec<(String, u8)>,
        children: BTreeMap<char, Node>,
    }

    /// Minimal v2 writer for tests: one Latin-1 character per PtNode, 3-byte addresses.
    pub(crate) fn encode(words: &[(&str, u8)], bigrams: &[(&str, &str, u8)]) -> Vec<u8> {
        let mut root = Node::default();
        for &(word, class) in words {
            let mut node = &mut root;
            for ch in word.chars() {
                node = node.children.entry(ch).or_default();
            }
            node.class = Some(class);
        }
        for &(prev, next, class) in bigrams {
            let mut node = &mut root;
            for ch in prev.chars() {
                node = node.children.get_mut(&ch).expect("bigram source must be a word");
            }
            node.next_words.push((next.to_string(), class));
        }

        fn node_size(n: &Node) -> usize {
            2 + n.class.map_or(0, |_| 1) + if n.children.is_empty() { 0 } else { 3 } + 4 * n.next_words.len()
        }
        // Lays out arrays depth-first: an array, then each child's subtree in order.
        fn layout(n: &Node, pos: usize, word: &mut String, at: &mut BTreeMap<String, usize>, arrays: &mut Vec<usize>) -> usize {
            arrays.push(pos);
            let mut p = pos + 1;
            for (&ch, child) in &n.children {
                word.push(ch);
                at.insert(word.clone(), p);
                word.pop();
                p += node_size(child);
            }
            for (&ch, child) in &n.children {
                if !child.children.is_empty() {
                    word.push(ch);
                    p = layout(child, p, word, at, arrays);
                    word.pop();
                }
            }
            p
        }
        const HEADER: usize = 12;
        let mut at = BTreeMap::new();
        let mut arrays = Vec::new();
        let end = layout(&root, HEADER, &mut String::new(), &mut at, &mut arrays);

        let mut out = vec![0u8; end];
        out[..4].copy_from_slice(&MAGIC.to_be_bytes());
        out[4..6].copy_from_slice(&2u16.to_be_bytes());
        out[8..12].copy_from_slice(&(HEADER as u32).to_be_bytes());

        fn put24(out: &mut [u8], at: usize, v: usize) {
            out[at..at + 3].copy_from_slice(&(v as u32).to_be_bytes()[1..]);
        }
        fn write(n: &Node, word: &mut String, at: &BTreeMap<String, usize>, arrays: &mut std::slice::Iter<usize>, out: &mut [u8]) {
            let start = *arrays.next().expect("array position");
            out[start] = n.children.len() as u8;
            let mut child_arrays = Vec::new();
            for (&ch, child) in &n.children {
                word.push(ch);
                let mut p = at[word.as_str()];
                let mut flags = 0u8;
                if !child.children.is_empty() { flags |= FLAG_CHILDREN_MASK; }
                if child.class.is_some() { flags |= FLAG_TERMINAL; }
                if !child.next_words.is_empty() { flags |= FLAG_BIGRAMS; }
                out[p] = flags;
                out[p + 1] = ch as u8;
                p += 2;
                if let Some(c) = child.class { out[p] = c; p += 1; }
                let address_field = p;
                if !child.children.is_empty() { p += 3; }
                for (i, (next, class)) in child.next_words.iter().enumerate() {
                    let has_next = if i + 1 < child.next_words.len() { ATTR_HAS_NEXT } else { 0 };
                    let base = p + 1;
                    let target = at[next.as_str()];
                    let (sign, off) = if target >= base { (0, target - base) } else { (ATTR_OFFSET_NEGATIVE, base - target) };
                    out[p] = has_next | sign | 0x30 | class;
                    put24(out, base, off);
                    p += 4;
                }
                if !child.children.is_empty() {
                    child_arrays.push((ch, address_field));
                }
                word.pop();
            }
            for (ch, address_field) in child_arrays {
                let child = &n.children[&ch];
                let child_start = *arrays.clone().next().expect("child array");
                put24(out, address_field, child_start - address_field);
                word.push(ch);
                write(child, word, at, arrays, out);
                word.pop();
            }
        }
        write(&root, &mut String::new(), &at, &mut arrays.iter(), &mut out);
        out
    }

    #[test]
    fn reads_words_and_bigrams_from_a_v2_dictionary() {
        let bytes = encode(
            &[("ci", 200), ("ciao", 150), ("come", 180), ("stai", 120)],
            &[("come", "stai", 15), ("ciao", "come", 3)],
        );
        let dict = parse(&bytes).expect("valid dictionary");
        let mut words: Vec<_> = dict.words.iter().map(|(w, c)| (w.as_str(), *c)).collect();
        words.sort();
        assert_eq!(words, vec![("ci", 200), ("ciao", 150), ("come", 180), ("stai", 120)]);

        let name = |i: u32| dict.words[i as usize].0.as_str();
        let mut pairs: Vec<_> = dict.bigrams.iter().map(|&(p, n, lift)| (name(p), name(n), lift)).collect();
        pairs.sort_by(|a, b| a.0.cmp(b.0));
        assert_eq!((pairs[0].0, pairs[0].1), ("ciao", "come"));
        assert_eq!((pairs[1].0, pairs[1].1), ("come", "stai"));
        // The strongest class lifts "stai" almost to the maximum class.
        assert!((120.0 + pairs[1].2) > 245.0 && (120.0 + pairs[1].2) < 255.0);
        assert!(pairs[0].2 < pairs[1].2);
    }

    #[test]
    fn rejects_corrupt_and_foreign_files_without_panicking() {
        let bytes = encode(&[("ciao", 150), ("come", 180)], &[]);
        for cut in 0..bytes.len() {
            let _ = parse(&bytes[..cut]);
        }
        let mut wrong_version = bytes.clone();
        wrong_version[4..6].copy_from_slice(&402u16.to_be_bytes());
        assert!(parse(&wrong_version).is_err());
        assert!(parse(b"ciao\t100\n").is_err());
    }
}
