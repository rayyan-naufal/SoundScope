use soundscope::taxonomy::*;

#[test]
fn test_canonicalize_parent_genre() {
    assert_eq!(canonicalize_parent_genre(Some("rock")), Some("Rock".to_string()));
    assert_eq!(canonicalize_parent_genre(Some("metal")), Some("Metal".to_string()));
    assert_eq!(canonicalize_parent_genre(Some("hip-hop")), Some("Hip Hop".to_string()));
    assert_eq!(canonicalize_parent_genre(Some("hip hop")), Some("Hip Hop".to_string()));
    assert_eq!(canonicalize_parent_genre(Some("edm")), Some("EDM".to_string()));
    assert_eq!(canonicalize_parent_genre(Some("electronic dance music")), Some("EDM".to_string()));
    assert_eq!(canonicalize_parent_genre(Some("rnb")), Some("R&B".to_string()));
    assert_eq!(canonicalize_parent_genre(Some("r & b")), Some("R&B".to_string()));
    assert_eq!(canonicalize_parent_genre(Some("unknown genre xyz")), None);
    assert_eq!(canonicalize_parent_genre(None), None);
}

#[test]
fn test_infer_parent_from_genre() {
    assert_eq!(infer_parent_from_genre(Some("heavy metal")), Some("Metal".to_string()));
    assert_eq!(infer_parent_from_genre(Some("thrash metal")), Some("Metal".to_string()));
    assert_eq!(infer_parent_from_genre(Some("grunge")), Some("Rock".to_string()));
    assert_eq!(infer_parent_from_genre(Some("alternative rock")), Some("Rock".to_string()));
    assert_eq!(infer_parent_from_genre(Some("cloud rap")), Some("Hip Hop".to_string()));
    assert_eq!(infer_parent_from_genre(Some("trap")), Some("Hip Hop".to_string()));
    assert_eq!(infer_parent_from_genre(Some("deep house")), Some("EDM".to_string()));
    assert_eq!(infer_parent_from_genre(Some("synthwave")), Some("Electronic".to_string()));
    assert_eq!(infer_parent_from_genre(Some("bebop")), Some("Jazz".to_string()));
    assert_eq!(infer_parent_from_genre(Some("reggaeton")), Some("Latin".to_string()));
    assert_eq!(infer_parent_from_genre(Some("bluegrass")), Some("Country".to_string()));
    assert_eq!(infer_parent_from_genre(Some("symphony")), Some("Classical".to_string()));
    assert_eq!(infer_parent_from_genre(Some("delta blues")), Some("Blues".to_string()));
    assert_eq!(infer_parent_from_genre(Some("roots reggae")), Some("Reggae".to_string()));
    assert_eq!(infer_parent_from_genre(Some("singer-songwriter")), Some("Folk".to_string()));
    // Restored mappings
    assert_eq!(infer_parent_from_genre(Some("jungle")), Some("EDM".to_string()));
    assert_eq!(infer_parent_from_genre(Some("club")), Some("EDM".to_string()));
    assert_eq!(infer_parent_from_genre(Some("dance")), Some("EDM".to_string()));
    assert_eq!(infer_parent_from_genre(Some("euro-dance")), Some("EDM".to_string()));
    assert_eq!(infer_parent_from_genre(Some("hiphop")), Some("Hip Hop".to_string()));
    assert_eq!(infer_parent_from_genre(Some("jazz rap")), Some("Hip Hop".to_string()));
    assert_eq!(infer_parent_from_genre(Some("midwest hip hop")), Some("Hip Hop".to_string()));
    assert_eq!(infer_parent_from_genre(Some("detroit hip hop")), Some("Hip Hop".to_string()));
    assert_eq!(infer_parent_from_genre(Some("west coast hip hop")), Some("Hip Hop".to_string()));
    assert_eq!(infer_parent_from_genre(Some("neo-soul")), Some("R&B".to_string()));
}

#[test]
fn test_normalize_styles() {
    let raw = vec!["Hard Rock".to_string(), "Rock".to_string(), "Heavy Metal".to_string()];
    let res = normalize_styles(Some(&raw), None, None, Some("Rock"));
    assert!(!res.contains(&"Rock".to_string()));
    assert_eq!(res[0], "Hard Rock");
    assert_eq!(res[1], "Heavy Metal");

    // Max 4 styles
    let five = vec![
        "S1".to_string(),
        "S2".to_string(),
        "S3".to_string(),
        "S4".to_string(),
        "S5".to_string(),
    ];
    let res5 = normalize_styles(Some(&five), None, None, None);
    assert_eq!(res5.len(), 4);
}

#[test]
fn test_normalize_moods() {
    let input = vec!["chill".to_string(), "relaxed".to_string(), "energetic".to_string()];
    let res = normalize_moods(Some(&input));
    assert_eq!(res.len(), 2);
    assert_eq!(res[0], "Chill");
    assert_eq!(res[1], "Energetic");
}

#[test]
fn test_resolve_full_taxonomy() {
    let tax = resolve_full_taxonomy(
        None,
        Some("Groove Metal"),
        Some("Southern Groove Metal"),
        None,
        Some(&["Aggressive".to_string()]),
    );

    assert_eq!(tax.parent_genre, Some("Metal".to_string()));
    assert_eq!(tax.genre, Some("Groove Metal".to_string()));
    assert!(tax.sub_genre.is_some());
    assert_eq!(tax.mood, vec!["Aggressive".to_string()]);
}

#[test]
fn test_format_track_tags() {
    let tags = format_track_tags(
        Some("Metal"),
        Some("Groove Metal"),
        Some("Southern Groove Metal"),
        Some("1990s"),
        Some(&["workout".to_string(), "distorted-guitar".to_string()]),
        Some(&["Groove Metal".to_string()]),
        Some(&["Aggressive".to_string()]),
    );

    assert_eq!(tags[0], "1990s");
    assert_eq!(tags[1], "Metal");
    assert_eq!(tags[2], "Groove Metal");
    assert!(tags.contains(&"Southern Groove Metal".to_string()));
    assert!(tags.contains(&"Aggressive".to_string()));
    assert!(tags.contains(&"workout".to_string()));
}

#[test]
fn test_infer_mood_and_tempo() {
    let m1 = infer_mood_from_genre(Some("Dream Pop"), Some("Pop"));
    assert!(m1.contains(&"Dreamy".to_string()));

    let m2 = infer_mood_from_genre(Some("Unknown Subgenre"), Some("Metal"));
    assert!(m2.contains(&"Aggressive".to_string()));

    assert_eq!(infer_tempo(Some("Drum and Bass"), Some("EDM"), None, None), "Very Fast");
    assert_eq!(infer_tempo(Some("House"), Some("EDM"), None, None), "Fast");
    assert_eq!(infer_tempo(Some("Ambient"), Some("Electronic"), None, None), "Slow");
    assert_eq!(infer_tempo(Some("Pop"), Some("Pop"), Some(128.0), None), "Fast (~128 BPM)");
    assert_eq!(infer_tempo(None, None, None, Some("Slow (~72 BPM)")), "Slow (~72 BPM)");
}

#[test]
fn test_phase1_plain_pop_and_multi_style_moods() {
    // Plain "Pop" must NOT collide via reversed key.contains("pop") -> "bedroom pop"
    let pop_mood = infer_mood_from_genre(Some("Pop"), Some("Pop"));
    assert_eq!(pop_mood, vec!["Uplifting".to_string(), "Energetic".to_string()]);
    assert!(!pop_mood.contains(&"Dreamy".to_string()));

    // Deterministic plain parent entries
    assert_eq!(infer_mood_from_genre(Some("Rock"), Some("Rock")), vec!["Energetic", "Melancholic"]);
    assert_eq!(infer_mood_from_genre(Some("Metal"), Some("Metal")), vec!["Aggressive", "Energetic"]);
    assert_eq!(infer_mood_from_genre(Some("EDM"), Some("EDM")), vec!["Energetic", "Party/Groovy"]);
    assert_eq!(infer_mood_from_genre(Some("Electronic"), Some("Electronic")), vec!["Chill", "Focus/Atmospheric"]);
    assert_eq!(infer_mood_from_genre(Some("Latin"), Some("Latin")), vec!["Party/Groovy", "Energetic"]);

    // Multi-style blending: ["Cloud Rap", "Horrorcore"] preserves dark signal
    let sui_styles = vec!["Cloud Rap".to_string(), "Horrorcore".to_string()];
    let sui_mood = infer_mood_from_styles(&sui_styles, Some("Hip Hop"));
    assert!(
        sui_mood.contains(&"Dark".to_string()) || sui_mood.contains(&"Aggressive".to_string()),
        "Expected Dark or Aggressive in {:?}",
        sui_mood
    );
    assert!(sui_mood.contains(&"Dreamy".to_string()));

    // Generic plain "Pop" skipped when specific sub-genre exists
    let latin_pop = vec!["Pop".to_string(), "Latin Pop".to_string()];
    assert_eq!(infer_mood_from_styles(&latin_pop, Some("Pop")), vec!["Party/Groovy", "Uplifting"]);

    let electropop = vec!["Pop".to_string(), "Electropop".to_string()];
    assert_eq!(infer_mood_from_styles(&electropop, Some("Pop")), vec!["Energetic", "Party/Groovy"]);

    // Casing canonicalization
    assert_eq!(canonicalize_style_casing("Edm"), "EDM");
    assert_eq!(canonicalize_style_casing("edm"), "EDM");
    assert_eq!(canonicalize_style_casing("rnb"), "R&B");
    assert_eq!(canonicalize_style_casing("Cloud Rap"), "Cloud Rap");
}

#[test]
fn test_phase1_bpm_re_derivation_and_doom_metal() {
    // Re-derive mismatched labels from BPM, preserving '+' suffix
    assert_eq!(infer_tempo(None, None, None, Some("Mid-tempo (~174 BPM)")), "Very Fast (~174 BPM)");
    assert_eq!(infer_tempo(None, None, None, Some("Fast (~150+ BPM)")), "Very Fast (~150+ BPM)");
    assert_eq!(infer_tempo(None, None, None, Some("Mid-tempo (~84 BPM)")), "Slow (~84 BPM)");
    assert_eq!(infer_tempo(None, None, None, Some("Slow (~103 BPM)")), "Mid-tempo (~103 BPM)");
    assert_eq!(infer_tempo(None, None, None, Some("Mid-tempo (~128 BPM)")), "Fast (~128 BPM)");
    assert_eq!(infer_tempo(None, None, None, Some("Fast (~145 BPM)")), "Fast (~145 BPM)");
    assert_eq!(infer_tempo(None, None, None, Some("Mid-tempo (~118 BPM)")), "Mid-tempo (~118 BPM)");

    // Doom Metal must resolve to Slow even though parent_genre is Metal
    assert_eq!(infer_tempo(Some("Doom Metal"), Some("Metal"), None, None), "Slow");
    assert_eq!(
        infer_tempo_from_styles(
            &["Heavy Metal".to_string(), "Doom Metal".to_string()],
            Some("Heavy Metal"),
            Some("Doom Metal"),
            Some("Metal"),
            None,
            None,
        ),
        "Slow"
    );
    assert_eq!(
        infer_tempo_from_styles(
            &["Heavy Metal".to_string(), "Psychedelic Doom".to_string()],
            Some("Heavy Metal"),
            Some("Psychedelic Doom"),
            Some("Metal"),
            None,
            None,
        ),
        "Slow"
    );
    assert_eq!(
        infer_tempo_from_styles(
            &["Heavy Metal".to_string(), "Proto-Doom Metal".to_string()],
            Some("Heavy Metal"),
            Some("Proto-Doom Metal"),
            Some("Metal"),
            None,
            None,
        ),
        "Slow"
    );
    // Heavy Metal without doom remains Fast
    assert_eq!(infer_tempo(Some("Heavy Metal"), Some("Metal"), None, None), "Fast");
}

#[test]
fn test_phase3_affinity_matrix_and_era_decay() {
    let families = PARENT_GENRES;
    for &a in families {
        assert!((genre_family_affinity(Some(a), Some(a)) - 1.0).abs() < 1e-9);
        for &b in families {
            let ab = genre_family_affinity(Some(a), Some(b));
            let ba = genre_family_affinity(Some(b), Some(a));
            assert!((ab - ba).abs() < 1e-9, "Affinity not symmetric for {} <-> {}", a, b);
            assert!((0.0..=1.0).contains(&ab));
        }
    }
    assert!(genre_family_affinity(Some("EDM"), Some("Electronic")) >= 0.80);
    assert!(genre_family_affinity(Some("Rock"), Some("Metal")) >= 0.65);
    assert!(genre_family_affinity(Some("Hip Hop"), Some("R&B")) >= 0.60);
    assert!(genre_family_affinity(Some("Hip Hop"), Some("Pop")) < 0.40);
    assert!(genre_family_affinity(Some("Metal"), Some("Jazz")) <= 0.15);

    // Era decay: Rock (sensitive, τ=11) decays much faster than Electronic (tolerant, τ=28)
    let rock_gap = compute_era_score(Some(1975), Some("1970s"), Some(2020), Some("2020s"), Some("Rock"), "auto");
    let elec_gap = compute_era_score(Some(1975), Some("1970s"), Some(2020), Some("2020s"), Some("Electronic"), "auto");
    assert!(elec_gap > rock_gap * 5.0, "elec={} rock={}", elec_gap, rock_gap);

    let rock_strict = compute_era_score(Some(1975), Some("1970s"), Some(1995), Some("1990s"), Some("Rock"), "strict");
    let rock_auto = compute_era_score(Some(1975), Some("1970s"), Some(1995), Some("1990s"), Some("Rock"), "auto");
    assert!(rock_strict < rock_auto);

    let rock_all = compute_era_score(Some(1975), Some("1970s"), Some(2020), Some("2020s"), Some("Rock"), "all");
    assert!((rock_all - 1.0).abs() < 1e-9);

    assert_eq!(normalize_radio_mode(Some("CROSS_GENRE")), "cross-genre");
    assert_eq!(normalize_radio_mode(Some("balanced")), "balanced");
    assert_eq!(normalize_radio_mode(Some("invalid")), "cohesive");
    assert_eq!(normalize_era_mode(Some("strict")), "strict");
    assert_eq!(normalize_era_mode(Some("all")), "all");
    assert_eq!(normalize_era_mode(None), "auto");
}

#[test]
fn test_word_boundary_mood_lookup_no_collisions() {
    // Previously matched "rage" inside "garage" -> Aggressive
    let ukg = infer_mood_from_genre(Some("UK Garage"), Some("EDM"));
    assert!(!ukg.contains(&"Aggressive".to_string()), "UK Garage got {:?}", ukg);
    let ukgp = infer_mood_from_genre(Some("UK Garage-Pop"), Some("Pop"));
    assert!(!ukgp.contains(&"Aggressive".to_string()), "UK Garage-Pop got {:?}", ukgp);

    // Previously matched "electronic" inside "electronico" -> Chill/Focus
    let merengue = infer_mood_from_styles(
        &["Merengue".to_string(), "Merengue Electronico".to_string()],
        Some("Latin"),
    );
    assert!(
        merengue.contains(&"Party/Groovy".to_string()) && !merengue.contains(&"Focus/Atmospheric".to_string()),
        "Merengue Electronico got {:?}",
        merengue
    );

    // Previously matched "k-pop" inside "folk-pop"
    let folk_pop = infer_mood_from_genre(Some("Folk-Pop"), Some("Folk"));
    assert!(folk_pop.contains(&"Chill".to_string()), "Folk-Pop got {:?}", folk_pop);
    assert!(!folk_pop.contains(&"Party/Groovy".to_string()), "Folk-Pop got {:?}", folk_pop);

    // Previously matched "cloud rap" inside "soundcloud rap" -> Dreamy/Chill
    let sc_emo = infer_mood_from_styles(
        &["Emo Rap".to_string(), "SoundCloud Rap".to_string()],
        Some("Hip Hop"),
    );
    assert!(sc_emo.contains(&"Dark".to_string()), "Emo Rap + SoundCloud Rap got {:?}", sc_emo);

    // Rocksteady must not match "rock"
    let rs = infer_mood_from_genre(Some("Rocksteady"), Some("Reggae"));
    assert!(rs.contains(&"Chill".to_string()), "Rocksteady got {:?}", rs);

    // Liquid Funk DnB must not match "funk" -> Party/Groovy
    let lf = infer_mood_from_styles(
        &["Drum and Bass".to_string(), "Liquid Funk".to_string()],
        Some("EDM"),
    );
    assert!(lf.contains(&"Focus/Atmospheric".to_string()), "Liquid Funk got {:?}", lf);

    // Unknown compound style with "rage"-like word must not falsely trigger "rage"
    let mirage = infer_mood_from_genre(Some("Mirage Pop"), Some("Pop"));
    assert!(!mirage.contains(&"Aggressive".to_string()), "Mirage Pop got {:?}", mirage);

    // normalize_styles must canonicalize casing ("Edm" -> "EDM", "rnb" -> "R&B")
    let norm = normalize_styles(Some(&["Edm".to_string(), "rnb".to_string()]), None, None, None);
    assert_eq!(norm, vec!["EDM".to_string(), "R&B".to_string()]);
}

#[test]
fn test_bpm_fallback_no_false_numbers_and_preserves_ranges() {
    assert_eq!(infer_tempo(None, None, None, Some("Mid-tempo 2-step")), "Mid-tempo 2-step");
    assert_eq!(infer_tempo(None, None, None, Some("Mid-tempo 90s groove")), "Mid-tempo 90s groove");
    assert_eq!(infer_tempo(None, None, None, Some("Fast (~150-160 BPM)")), "Fast (~150-160 BPM)");
    assert_eq!(infer_tempo(None, None, None, Some("Fast (~150+)")), "Very Fast (~150+ BPM)");
    assert_eq!(infer_tempo(None, None, None, Some("Fast (~150+ BPM)")), "Very Fast (~150+ BPM)");
}
