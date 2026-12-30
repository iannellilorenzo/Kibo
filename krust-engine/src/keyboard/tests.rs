use super::*;

const DENSITY: f32 = 1.0;

fn action(cmd: i64) -> u64 {
    ((cmd as u64) >> 32) & 0xFF
}

fn payload(cmd: i64) -> u32 {
    cmd as u64 as u32
}

fn has(cmd: i64, flag: u64) -> bool {
    cmd as u64 & flag != 0
}

/// One row of 40-px keys, those of the letters and of the symbols together.
const KEYS: [i32; 10] = [
    'a' as i32, 'b' as i32, '.' as i32, ' ' as i32, KEY_SHIFT, KEY_BACKSPACE, KEY_TO_SYMBOLS, KEY_ENTER, '\'' as i32, KEY_TO_LETTERS,
];

fn keyboard() -> KeyboardState {
    let ids: Vec<i32> = (0..KEYS.len() as i32).collect();
    let bounds: Vec<f32> = (0..KEYS.len()).flat_map(|i| [i as f32 * 40.0, 0.0, i as f32 * 40.0 + 40.0, 40.0]).collect();
    let mut kb = KeyboardState::default();
    kb.configure(true, SWIPE_DELETES_WORDS, DENSITY);
    kb.set_keys(&ids, &KEYS, &bounds);
    kb.start_editing("", 1, 0);
    kb
}

fn key_x(code: i32) -> f32 {
    let at = KEYS.iter().position(|&c| c == code).unwrap();
    at as f32 * 40.0 + 20.0
}

/// A quick tap with pointer 0; the command that types or does something, down's or up's.
fn tap(kb: &mut KeyboardState, code: i32, time: i64) -> i64 {
    let down = kb.pointer_down(0, key_x(code), 20.0, time);
    let up = kb.pointer_up(0);
    if action(up) != ACTION_NONE { up } else { down }
}

#[test]
fn a_letter_types_when_the_finger_lifts() {
    let mut kb = keyboard();
    kb.shift_state = SHIFT_OFF;
    let down = kb.pointer_down(0, key_x('a' as i32), 20.0, 0);
    assert_eq!(action(down), ACTION_NONE);
    let up = kb.pointer_up(0);
    assert_eq!((action(up), payload(up)), (ACTION_COMMIT_CHAR, 'a' as u32));
}

#[test]
fn a_new_field_starts_with_a_capital_when_auto_caps_is_on() {
    let mut kb = keyboard();
    assert_eq!(kb.shift_state, SHIFT_ONCE);
    let typed = tap(&mut kb, 'a' as i32, 0);
    assert_eq!(payload(typed), 'A' as u32);
    assert!(has(typed, FLAG_REFRESH_SHIFT));
    assert_eq!(kb.shift_state, SHIFT_OFF);
}

#[test]
fn shift_tapped_twice_quickly_locks_caps_and_once_more_turns_it_off() {
    let mut kb = keyboard();
    kb.shift_state = SHIFT_OFF;
    tap(&mut kb, KEY_SHIFT, 1_000);
    tap(&mut kb, KEY_SHIFT, 1_000 + DOUBLE_TAP_SHIFT_WINDOW_MS);
    assert_eq!(kb.shift_state, SHIFT_CAPS);
    assert_eq!(payload(tap(&mut kb, 'a' as i32, 2_000)), 'A' as u32);
    assert_eq!(payload(tap(&mut kb, 'b' as i32, 2_100)), 'B' as u32);
    tap(&mut kb, KEY_SHIFT, 3_000);
    assert_eq!(kb.shift_state, SHIFT_OFF);
}

#[test]
fn shift_tapped_twice_slowly_turns_off_again() {
    let mut kb = keyboard();
    kb.shift_state = SHIFT_OFF;
    tap(&mut kb, KEY_SHIFT, 1_000);
    tap(&mut kb, KEY_SHIFT, 1_001 + DOUBLE_TAP_SHIFT_WINDOW_MS);
    assert_eq!(kb.shift_state, SHIFT_OFF);
}

#[test]
fn a_space_after_a_full_stop_capitalizes_the_next_word() {
    let mut kb = keyboard();
    tap(&mut kb, 'a' as i32, 0);
    tap(&mut kb, '.' as i32, 100);
    let space = tap(&mut kb, ' ' as i32, 200);
    assert!(has(space, FLAG_REFRESH_SHIFT));
    assert_eq!(kb.shift_state, SHIFT_ONCE);
}

#[test]
fn password_fields_never_capitalize_on_their_own() {
    let mut kb = keyboard();
    kb.start_editing("", 0x81, 0);
    assert_eq!(kb.shift_state, SHIFT_OFF);
    tap(&mut kb, '.' as i32, 0);
    tap(&mut kb, ' ' as i32, 100);
    assert_eq!(kb.shift_state, SHIFT_OFF);
    assert!(!kb.set_auto_shift(true));
}

#[test]
fn auto_shift_never_overrides_caps_lock() {
    let mut kb = keyboard();
    kb.shift_state = SHIFT_CAPS;
    assert!(!kb.set_auto_shift(false));
    assert_eq!(kb.shift_state, SHIFT_CAPS);
}

#[test]
fn caps_lock_outlasts_the_symbols_the_end_of_a_sentence_and_enter() {
    let mut kb = keyboard();
    for keys in [vec![KEY_TO_SYMBOLS, '\'' as i32], vec![KEY_TO_SYMBOLS, KEY_TO_LETTERS], vec!['.' as i32, ' ' as i32], vec![KEY_ENTER]] {
        kb.shift_state = SHIFT_CAPS;
        for (i, &code) in keys.iter().enumerate() {
            tap(&mut kb, code, i as i64 * 1_000);
        }
        assert_eq!((kb.layout_mode, kb.shift_state), (LAYOUT_LETTERS, SHIFT_CAPS), "{keys:?}");
    }
}

#[test]
fn a_capital_meant_for_the_next_letter_does_not_outlast_the_symbols() {
    let mut kb = keyboard();
    kb.shift_state = SHIFT_ONCE;
    tap(&mut kb, KEY_TO_SYMBOLS, 0);
    tap(&mut kb, KEY_TO_LETTERS, 1_000);
    assert_eq!(kb.shift_state, SHIFT_OFF);
}

#[test]
fn a_capital_is_taken_back_even_without_auto_caps() {
    let mut kb = keyboard();
    kb.configure(false, 0, DENSITY);
    tap(&mut kb, KEY_SHIFT, 1_000);
    assert_eq!(kb.shift_state, SHIFT_ONCE);
    assert!(kb.set_auto_shift(false));
    assert_eq!(kb.shift_state, SHIFT_OFF);
    assert!(!kb.set_auto_shift(true));
}

#[test]
fn a_second_finger_types_the_first_letter_before_its_own() {
    let mut kb = keyboard();
    kb.shift_state = SHIFT_OFF;
    kb.pointer_down(0, key_x('a' as i32), 20.0, 0);
    let second = kb.pointer_down(1, key_x('b' as i32), 20.0, 50);
    assert!(has(second, FLAG_FLUSH_CHAR));
    assert_eq!(payload(second), 'a' as u32);
    assert_eq!(action(kb.pointer_up(0)), ACTION_NONE);
    assert_eq!(payload(kb.pointer_up(1)), 'b' as u32);
}

#[test]
fn space_dragged_sideways_moves_the_cursor_instead_of_typing() {
    let mut kb = keyboard();
    let x = key_x(' ' as i32);
    kb.pointer_down(0, x, 20.0, 0);
    let start = kb.pointer_move(0, x + 11.0, 20.0);
    assert!(has(start, FLAG_CANCEL_LONG_PRESS));
    let step = kb.pointer_move(0, x + 11.0 + 18.0, 20.0);
    assert_eq!((action(step), payload(step) as i32), (ACTION_MOVE_CURSOR, 2));
    let back = kb.pointer_move(0, x + 11.0 + 9.0, 20.0);
    assert_eq!((action(back), payload(back) as i32), (ACTION_MOVE_CURSOR, -1));
    assert_eq!(action(kb.pointer_up(0)), ACTION_NONE);
}

#[test]
fn backspace_swiped_left_deletes_words_only_when_enabled() {
    let mut kb = keyboard();
    let x = key_x(KEY_BACKSPACE);
    assert_eq!(action(kb.pointer_down(0, x, 20.0, 0)), ACTION_BACKSPACE);
    assert_eq!(action(kb.pointer_move(0, x - 13.0, 20.0)), ACTION_DELETE_WORD);
    assert_eq!(action(kb.pointer_move(0, x - 13.0 - 17.0, 20.0)), ACTION_DELETE_WORD);
    kb.pointer_up(0);

    kb.configure(true, 0, DENSITY);
    kb.pointer_down(0, x, 20.0, 1_000);
    assert_eq!(action(kb.pointer_move(0, x - 40.0, 20.0)), ACTION_NONE);
}

#[test]
fn backspace_swiped_marks_words_and_leaves_them_out_again() {
    let mut kb = keyboard();
    kb.configure(true, SWIPE_MARKS_WORDS, DENSITY);
    let x = key_x(KEY_BACKSPACE);
    kb.pointer_down(0, x, 20.0, 0);
    let mut marked = |to: f32| {
        let cmd = kb.pointer_move(0, to, 20.0);
        (action(cmd), payload(cmd) as i32)
    };
    assert_eq!(marked(x - 13.0), (ACTION_MARK_WORDS, 1));
    assert_eq!(marked(x - 13.0 - 33.0), (ACTION_MARK_WORDS, 2));
    assert_eq!(marked(x - 13.0 - 30.0), (ACTION_NONE, 0));
    assert_eq!(marked(x), (ACTION_MARK_WORDS, -2));
}

#[test]
fn space_in_symbols_goes_back_to_letters() {
    let mut kb = keyboard();
    let to_symbols = tap(&mut kb, KEY_TO_SYMBOLS, 0);
    assert!(has(to_symbols, FLAG_REFRESH_UI));
    assert_eq!(kb.layout_mode, LAYOUT_SYMBOLS);
    let space = tap(&mut kb, ' ' as i32, 100);
    assert!(has(space, FLAG_REFRESH_UI));
    assert_eq!(kb.layout_mode, LAYOUT_LETTERS);
}

#[test]
fn only_symbols_give_way_to_the_letters() {
    let mut kb = keyboard();
    assert!(!kb.leave_symbols());
    tap(&mut kb, KEY_TO_SYMBOLS, 0);
    assert!(kb.leave_symbols());
    assert_eq!(kb.layout_mode, LAYOUT_LETTERS);
    kb.start_editing("", 2, 0);
    assert!(!kb.leave_symbols());
    assert_eq!(kb.layout_mode, LAYOUT_NUMPAD);
}

#[test]
fn a_long_press_drops_the_letter_waiting_for_the_finger() {
    let mut kb = keyboard();
    kb.pointer_down(0, key_x('a' as i32), 20.0, 0);
    kb.long_press_activated(0);
    assert_eq!(action(kb.pointer_up(0)), ACTION_NONE);
}

#[test]
fn a_touch_just_outside_every_key_hits_the_nearest_one_within_reach() {
    let mut kb = keyboard();
    kb.shift_state = SHIFT_OFF;
    kb.pointer_down(0, key_x('b' as i32), 50.0, 0);
    assert_eq!(payload(kb.pointer_up(0)), 'b' as u32);
    kb.pointer_down(0, key_x('b' as i32), 63.0, 0);
    assert_eq!(payload(kb.pointer_up(0)), 'b' as u32);
    assert_eq!(kb.pointer_down(0, key_x('b' as i32), 65.0, 0) as u64 >> 48 & 0xFF, 0xFF);
}

#[test]
fn numeric_fields_open_the_numpad() {
    let mut kb = keyboard();
    kb.start_editing("", 2, 0);
    assert_eq!(kb.layout_mode, LAYOUT_NUMPAD);
    assert_eq!(kb.shift_state, SHIFT_OFF);
}

#[test]
fn enter_takes_the_field_action_unless_the_field_has_lines_or_keeps_enter() {
    let mut kb = keyboard();
    let mut action = |pkg, input_type, ime_options| {
        kb.start_editing(pkg, input_type, ime_options);
        kb.ime_action
    };
    assert_eq!(action("com.example", 1, 4), 4);
    assert_eq!(action("com.example", 1, 0x0200_0006), 6);
    assert_eq!(action("com.example", 1 | 0x00020000, 4), 0);
    assert_eq!(action("com.example", 1, 0x4000_0004), 0);
    // Asking for none, or for nothing in particular, is no action; browsers mean "go" in their address bar.
    assert_eq!(action("com.example", 1, 1), 0);
    assert_eq!(action("com.example", 1 | 0x10, 0), 0);
    assert_eq!(action("com.android.chrome", 1 | 0x10, 0), 2);
}

#[test]
fn direct_characters_keep_their_case() {
    let mut kb = keyboard();
    let typed = kb.direct_char('à' as i32);
    assert_eq!((action(typed), payload(typed)), (ACTION_COMMIT_CHAR, 'à' as u32));
}

#[test]
fn a_character_slid_to_brings_the_letters_back() {
    let mut kb = keyboard();
    kb.shift_state = SHIFT_CAPS;
    tap(&mut kb, KEY_TO_SYMBOLS, 0);
    let slid = kb.slid_char('#' as i32);
    assert_eq!((action(slid), payload(slid)), (ACTION_COMMIT_CHAR, '#' as u32));
    assert!(has(slid, FLAG_REFRESH_UI));
    assert_eq!((kb.layout_mode, kb.shift_state), (LAYOUT_LETTERS, SHIFT_CAPS));
}
