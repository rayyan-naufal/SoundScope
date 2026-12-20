use crate::config::Settings;
use crate::models::Track;
use crate::taxonomy::resolve_genre_hierarchy;
use lofty::config::WriteOptions;
use lofty::prelude::*;
use lofty::probe::Probe;
use lofty::tag::{ItemKey, ItemValue, Tag, TagItem};
use regex::Regex;
use std::path::Path;

pub fn build_combined_genre_string(
    parent_genre: Option<&str>,
    genre: Option<&str>,
    sub_genre: Option<&str>,
    separator: &str,
) -> String {
    let mut components = Vec::new();
    for g in [parent_genre, genre, sub_genre] {
        if let Some(val) = g {
            let clean = val.trim();
            if !clean.is_empty() && !components.contains(&clean.to_string()) {
                components.push(clean.to_string());
            }
        }
    }
    components.join(separator)
}

pub fn write_tags_to_file(
    file_path: &str,
    track: &Track,
    settings: &Settings,
) -> Result<bool, String> {
    let path = Path::new(file_path);
    if !path.exists() {
        return Err(format!("File not found: {}", file_path));
    }

    let (parent_genre, genre, sub_genre) = resolve_genre_hierarchy(
        track.parent_genre.as_deref(),
        track.genre.as_deref(),
        track.sub_genre.as_deref(),
        Some(&track.styles),
    );

    let separator = &settings.tag_separator;
    let combined_genre = build_combined_genre_string(
        parent_genre.as_deref(),
        genre.as_deref(),
        sub_genre.as_deref(),
        separator,
    );

    let year = track.release_year;
    let decade = track.decade.clone().or_else(|| year.map(|y| format!("{}s", (y / 10) * 10)));
    let tempo = track.tempo.clone().unwrap_or_default();

    let bpm_val = if !tempo.is_empty() {
        let re_bpm = Regex::new(r"\b(\d{2,3})\b").unwrap();
        re_bpm.captures(&tempo).and_then(|c| c.get(1)).map(|m| m.as_str().to_string())
    } else {
        None
    };

    let mut tagged_file = Probe::open(path)
        .map_err(|e| format!("Failed to open file: {}", e))?
        .read()
        .map_err(|e| format!("Failed to read tags: {}", e))?;

    let tag_type = tagged_file.primary_tag_type();
    let tag = match tagged_file.tag_mut(tag_type) {
        Some(t) => t,
        None => {
            tagged_file.insert_tag(Tag::new(tag_type));
            tagged_file.tag_mut(tag_type).unwrap()
        }
    };

    if let Some(ref t) = track.title {
        if !t.trim().is_empty() {
            tag.set_title(t.clone());
        }
    }

    if let Some(ref a) = track.artist {
        if !a.trim().is_empty() {
            tag.set_artist(a.clone());
        }
    }

    if let Some(ref alb) = track.album {
        if !alb.trim().is_empty() {
            tag.set_album(alb.clone());
        }
    }

    if let Some(yr) = year {
        tag.insert_text(ItemKey::RecordingDate, yr.to_string());
        tag.insert_text(ItemKey::Year, yr.to_string());
    }

    if settings.write_standard_genre && !combined_genre.is_empty() {
        tag.set_genre(combined_genre);
    }

    if let Some(bpm) = bpm_val {
        tag.insert_text(ItemKey::Bpm, bpm);
    }

    if settings.write_custom_frames {
        let custom_keys = ["PARENT_GENRE", "GENRE", "SUBGENRE", "DECADE", "TEMPO", "PACE", "AI_NOTES"];
        tag.retain(|item| {
            let desc = item.description();
            !custom_keys.iter().any(|k| k.eq_ignore_ascii_case(desc))
        });

        let mut add_custom_text = |desc: &str, val: &str| {
            let mut item = TagItem::new(ItemKey::Comment, ItemValue::Text(val.to_string()));
            item.set_description(desc.to_string());
            tag.push(item);
        };

        if let Some(ref p) = parent_genre {
            add_custom_text("PARENT_GENRE", p);
        }
        if let Some(ref g) = genre {
            add_custom_text("GENRE", g);
        }
        if let Some(ref s) = sub_genre {
            add_custom_text("SUBGENRE", s);
        }
        if let Some(ref d) = decade {
            add_custom_text("DECADE", d);
        }
        if !tempo.is_empty() {
            add_custom_text("TEMPO", &tempo);
            add_custom_text("PACE", &tempo);
        }
        if let Some(ref notes) = track.ai_notes {
            if !notes.trim().is_empty() {
                add_custom_text("AI_NOTES", notes.trim());
            }
        }
    }

    tag.save_to_path(path, WriteOptions::default())
        .map_err(|e| format!("Failed to write tags to {}: {}", path.display(), e))?;

    Ok(true)
}
