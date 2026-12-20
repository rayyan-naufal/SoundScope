use regex::Regex;
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};
use std::sync::LazyLock;

pub const PARENT_GENRES: &[&str] = &[
    "EDM",
    "Pop",
    "Rock",
    "Metal",
    "Hip Hop",
    "R&B",
    "Electronic",
    "Latin",
    "Country",
    "Jazz",
    "Classical",
    "Folk",
    "Reggae",
    "Blues",
];

pub const STANDARD_MOODS: &[&str] = &[
    "Chill",
    "Energetic",
    "Melancholic",
    "Dark",
    "Dreamy",
    "Uplifting",
    "Romantic",
    "Focus/Atmospheric",
    "Aggressive",
    "Party/Groovy",
];

static PARENT_GENRES_LOOKUP: LazyLock<HashMap<String, &'static str>> = LazyLock::new(|| {
    let mut m = HashMap::new();
    for &p in PARENT_GENRES {
        m.insert(p.to_lowercase(), p);
    }
    m.insert("hip-hop".to_string(), "Hip Hop");
    m.insert("hiphop".to_string(), "Hip Hop");
    m.insert("rap".to_string(), "Hip Hop");
    m.insert("rnb".to_string(), "R&B");
    m.insert("r & b".to_string(), "R&B");
    m.insert("r and b".to_string(), "R&B");
    m.insert("rhythm and blues".to_string(), "R&B");
    m.insert("electronic dance music".to_string(), "EDM");
    m.insert("dance".to_string(), "EDM");
    m.insert("techno".to_string(), "EDM");
    m.insert("house".to_string(), "EDM");
    m
});

static GENRE_TO_PARENT: LazyLock<HashMap<&'static str, &'static str>> = LazyLock::new(|| {
    let mut m = HashMap::new();
    // Rock & subgenres
    m.insert("rock", "Rock");
    m.insert("alternative rock", "Rock");
    m.insert("alt rock", "Rock");
    m.insert("indie rock", "Rock");
    m.insert("hard rock", "Rock");
    m.insert("classic rock", "Rock");
    m.insert("album rock", "Rock");
    m.insert("soft rock", "Rock");
    m.insert("pop rock", "Rock");
    m.insert("punk", "Rock");
    m.insert("punk rock", "Rock");
    m.insert("pop punk", "Rock");
    m.insert("post-punk", "Rock");
    m.insert("grunge", "Rock");
    m.insert("post-grunge", "Rock");
    m.insert("britpop", "Rock");
    m.insert("beatlesque", "Rock");
    m.insert("psychedelic rock", "Rock");
    m.insert("progressive rock", "Rock");
    m.insert("prog rock", "Rock");
    m.insert("garage rock", "Rock");
    m.insert("glam rock", "Rock");
    m.insert("new wave", "Rock");
    m.insert("surf rock", "Rock");
    m.insert("southern rock", "Rock");
    m.insert("folk rock", "Rock");
    m.insert("blues rock", "Rock");
    m.insert("roots rock", "Rock");
    m.insert("modern rock", "Rock");
    m.insert("emo", "Rock");
    m.insert("midwest emo", "Rock");
    m.insert("screamo", "Rock");
    m.insert("shoegaze", "Rock");
    m.insert("art rock", "Rock");
    m.insert("math rock", "Rock");
    m.insert("noise rock", "Rock");
    m.insert("gothic rock", "Rock");
    m.insert("goth rock", "Rock");
    m.insert("indie", "Rock");
    m.insert("rap rock", "Rock");
    m.insert("lilith", "Rock");
    m.insert("darkwave", "Rock");

    // Metal
    m.insert("metal", "Metal");
    m.insert("heavy metal", "Metal");
    m.insert("thrash metal", "Metal");
    m.insert("death metal", "Metal");
    m.insert("black metal", "Metal");
    m.insert("power metal", "Metal");
    m.insert("doom metal", "Metal");
    m.insert("nu metal", "Metal");
    m.insert("nu-metal", "Metal");
    m.insert("alternative metal", "Metal");
    m.insert("alt metal", "Metal");
    m.insert("groove metal", "Metal");
    m.insert("metalcore", "Metal");
    m.insert("deathcore", "Metal");
    m.insert("grindcore", "Metal");
    m.insert("glam metal", "Metal");
    m.insert("hair metal", "Metal");
    m.insert("symphonic metal", "Metal");
    m.insert("folk metal", "Metal");
    m.insert("progressive metal", "Metal");
    m.insert("industrial metal", "Metal");
    m.insert("sludge metal", "Metal");
    m.insert("speed metal", "Metal");
    m.insert("djent", "Metal");

    // Pop
    m.insert("pop", "Pop");
    m.insert("dance pop", "Pop");
    m.insert("dance-pop", "Pop");
    m.insert("synth-pop", "Pop");
    m.insert("synthpop", "Pop");
    m.insert("electropop", "Pop");
    m.insert("electro-pop", "Pop");
    m.insert("teen pop", "Pop");
    m.insert("boy band", "Pop");
    m.insert("k-pop", "Pop");
    m.insert("kpop", "Pop");
    m.insert("j-pop", "Pop");
    m.insert("jpop", "Pop");
    m.insert("indie pop", "Pop");
    m.insert("dream pop", "Pop");
    m.insert("chamber pop", "Pop");
    m.insert("art pop", "Pop");
    m.insert("bubblegum pop", "Pop");
    m.insert("sunshine pop", "Pop");
    m.insert("new wave pop", "Pop");
    m.insert("hyperpop", "Pop");
    m.insert("acoustic pop", "Pop");
    m.insert("bedroom pop", "Pop");
    m.insert("dark pop", "Pop");
    m.insert("alt-pop", "Pop");
    m.insert("alt z", "Pop");
    m.insert("sad lo-fi", "Pop");
    m.insert("sped up", "Pop");
    m.insert("slowed", "Pop");
    m.insert("slowed and reverb", "Pop");
    m.insert("ccm", "Pop");
    m.insert("girl group", "Pop");
    m.insert("ukulele pop", "Pop");

    // EDM / Dance
    m.insert("edm", "EDM");
    m.insert("dance", "EDM");
    m.insert("club", "EDM");
    m.insert("euro-dance", "EDM");
    m.insert("jungle", "EDM");
    m.insert("house", "EDM");
    m.insert("deep house", "EDM");
    m.insert("tech house", "EDM");
    m.insert("afro house", "EDM");
    m.insert("electro house", "EDM");
    m.insert("progressive house", "EDM");
    m.insert("future house", "EDM");
    m.insert("bass house", "EDM");
    m.insert("diva house", "EDM");
    m.insert("tropical house", "EDM");
    m.insert("acid house", "EDM");
    m.insert("slap house", "EDM");
    m.insert("big room", "EDM");
    m.insert("techno", "EDM");
    m.insert("acid techno", "EDM");
    m.insert("peak time techno", "EDM");
    m.insert("melodic techno", "EDM");
    m.insert("minimal techno", "EDM");
    m.insert("hard techno", "EDM");
    m.insert("industrial techno", "EDM");
    m.insert("trance", "EDM");
    m.insert("psytrance", "EDM");
    m.insert("progressive trance", "EDM");
    m.insert("uplifting trance", "EDM");
    m.insert("vocal trance", "EDM");
    m.insert("dubstep", "EDM");
    m.insert("brostep", "EDM");
    m.insert("melodic dubstep", "EDM");
    m.insert("drum and bass", "EDM");
    m.insert("drum & bass", "EDM");
    m.insert("dnb", "EDM");
    m.insert("liquid dnb", "EDM");
    m.insert("liquid funk", "EDM");
    m.insert("neurofunk", "EDM");
    m.insert("hardstyle", "EDM");
    m.insert("rawstyle", "EDM");
    m.insert("hardcore", "EDM");
    m.insert("happy hardcore", "EDM");
    m.insert("gabber", "EDM");
    m.insert("frenchcore", "EDM");
    m.insert("uptempo", "EDM");
    m.insert("eurodance", "EDM");
    m.insert("hands up", "EDM");
    m.insert("future bass", "EDM");
    m.insert("trap edm", "EDM");
    m.insert("bass music", "EDM");
    m.insert("garage", "EDM");
    m.insert("uk garage", "EDM");
    m.insert("uk garage-pop", "EDM");
    m.insert("speed garage", "EDM");
    m.insert("bassline", "EDM");
    m.insert("breakbeat", "EDM");
    m.insert("big beat", "EDM");
    m.insert("freestyle", "EDM");
    m.insert("amapiano", "EDM");

    // Hip Hop
    m.insert("hip hop", "Hip Hop");
    m.insert("hip-hop", "Hip Hop");
    m.insert("hiphop", "Hip Hop");
    m.insert("jazz rap", "Hip Hop");
    m.insert("midwest hip hop", "Hip Hop");
    m.insert("detroit hip hop", "Hip Hop");
    m.insert("west coast hip hop", "Hip Hop");
    m.insert("atl hip hop", "Hip Hop");
    m.insert("rap", "Hip Hop");
    m.insert("trap", "Hip Hop");
    m.insert("dark trap", "Hip Hop");
    m.insert("trap metal", "Hip Hop");
    m.insert("boom bap", "Hip Hop");
    m.insert("drill", "Hip Hop");
    m.insert("uk drill", "Hip Hop");
    m.insert("gangsta rap", "Hip Hop");
    m.insert("conscious hip hop", "Hip Hop");
    m.insert("cloud rap", "Hip Hop");
    m.insert("soundcloud rap", "Hip Hop");
    m.insert("horrorcore", "Hip Hop");
    m.insert("pop rap", "Hip Hop");
    m.insert("phonk", "Hip Hop");
    m.insert("drift phonk", "Hip Hop");
    m.insert("crunk", "Hip Hop");
    m.insert("east coast hip hop", "Hip Hop");
    m.insert("west coast rap", "Hip Hop");
    m.insert("southern hip hop", "Hip Hop");
    m.insert("g-funk", "Hip Hop");
    m.insert("grime", "Hip Hop");
    m.insert("emo rap", "Hip Hop");
    m.insert("melodic rap", "Hip Hop");
    m.insert("pluggnb", "Hip Hop");
    m.insert("rage", "Hip Hop");
    m.insert("lo-fi hip hop", "Hip Hop");
    m.insert("hardcore hip hop", "Hip Hop");
    m.insert("bboy", "Hip Hop");

    // R&B / Soul / Funk
    m.insert("r&b", "R&B");
    m.insert("pop r&b", "R&B");
    m.insert("r&b pop", "R&B");
    m.insert("trap soul", "R&B");
    m.insert("trap-soul", "R&B");
    m.insert("contemporary r&b", "R&B");
    m.insert("alternative r&b", "R&B");
    m.insert("alt r&b", "R&B");
    m.insert("bedroom r&b", "R&B");
    m.insert("neo soul", "R&B");
    m.insert("neo-soul", "R&B");
    m.insert("soul", "R&B");
    m.insert("classic soul", "R&B");
    m.insert("motown", "R&B");
    m.insert("funk", "R&B");
    m.insert("p-funk", "R&B");
    m.insert("disco", "R&B");
    m.insert("nu-disco", "R&B");
    m.insert("quiet storm", "R&B");
    m.insert("doo-wop", "R&B");
    m.insert("british soul", "R&B");
    m.insert("blue-eyed soul", "R&B");
    m.insert("afrobeats", "R&B");
    m.insert("afropop", "R&B");
    m.insert("afrofusion", "R&B");
    m.insert("afrofuturism", "R&B");

    // Electronic / Ambient
    m.insert("electronic", "Electronic");
    m.insert("electronica", "Electronic");
    m.insert("electroclash", "Electronic");
    m.insert("lo-fi", "Electronic");
    m.insert("ambient", "Electronic");
    m.insert("downtempo", "Electronic");
    m.insert("trip hop", "Electronic");
    m.insert("trip-hop", "Electronic");
    m.insert("chillout", "Electronic");
    m.insert("idm", "Electronic");
    m.insert("synthwave", "Electronic");
    m.insert("chillwave", "Electronic");
    m.insert("vaporwave", "Electronic");
    m.insert("glitch", "Electronic");
    m.insert("industrial", "Electronic");
    m.insert("ebm", "Electronic");
    m.insert("new age", "Electronic");

    // Latin
    m.insert("latin", "Latin");
    m.insert("reggaeton", "Latin");
    m.insert("salsa", "Latin");
    m.insert("bachata", "Latin");
    m.insert("merengue", "Latin");
    m.insert("merengue electronico", "Latin");
    m.insert("cumbia", "Latin");
    m.insert("latin pop", "Latin");
    m.insert("bossa nova", "Latin");
    m.insert("samba", "Latin");
    m.insert("tango", "Latin");
    m.insert("latin rock", "Latin");
    m.insert("mariachi", "Latin");
    m.insert("norteño", "Latin");
    m.insert("flamenco", "Latin");
    m.insert("urbano latino", "Latin");
    m.insert("corridos tumbados", "Latin");

    // Country
    m.insert("country", "Country");
    m.insert("contemporary country", "Country");
    m.insert("country pop", "Country");
    m.insert("country rock", "Country");
    m.insert("outlaw country", "Country");
    m.insert("bluegrass", "Country");
    m.insert("honky tonk", "Country");
    m.insert("americana", "Country");
    m.insert("traditional country", "Country");
    m.insert("alt-country", "Country");

    // Jazz
    m.insert("jazz", "Jazz");
    m.insert("smooth jazz", "Jazz");
    m.insert("vocal jazz", "Jazz");
    m.insert("bebop", "Jazz");
    m.insert("hard bop", "Jazz");
    m.insert("cool jazz", "Jazz");
    m.insert("fusion", "Jazz");
    m.insert("jazz fusion", "Jazz");
    m.insert("swing", "Jazz");
    m.insert("big band", "Jazz");
    m.insert("free jazz", "Jazz");
    m.insert("modal jazz", "Jazz");
    m.insert("acid jazz", "Jazz");
    m.insert("latin jazz", "Jazz");

    // Classical
    m.insert("classical", "Classical");
    m.insert("orchestral", "Classical");
    m.insert("symphony", "Classical");
    m.insert("baroque", "Classical");
    m.insert("romantic classical", "Classical");
    m.insert("opera", "Classical");
    m.insert("chamber music", "Classical");
    m.insert("film score", "Classical");
    m.insert("soundtrack", "Classical");
    m.insert("choral", "Classical");
    m.insert("minimalism", "Classical");

    // Folk
    m.insert("folk", "Folk");
    m.insert("folk-pop", "Folk");
    m.insert("traditional folk", "Folk");
    m.insert("contemporary folk", "Folk");
    m.insert("indie folk", "Folk");
    m.insert("singer-songwriter", "Folk");
    m.insert("singer/songwriter", "Folk");
    m.insert("celtic", "Folk");
    m.insert("acoustic", "Folk");
    m.insert("hawaiian", "Folk");

    // Reggae
    m.insert("reggae", "Reggae");
    m.insert("roots reggae", "Reggae");
    m.insert("dancehall", "Reggae");
    m.insert("dub", "Reggae");
    m.insert("ska", "Reggae");
    m.insert("rocksteady", "Reggae");
    m.insert("ragga", "Reggae");

    // Blues
    m.insert("blues", "Blues");
    m.insert("delta blues", "Blues");
    m.insert("chicago blues", "Blues");
    m.insert("electric blues", "Blues");
    m.insert("acoustic blues", "Blues");
    m.insert("contemporary blues", "Blues");

    m
});

static KEYWORD_PATTERNS: LazyLock<Vec<(Regex, &'static str)>> = LazyLock::new(|| {
    vec![
        (Regex::new(r"(?i)\bmetal\b|metalcore|deathcore|grindcore|djent").unwrap(), "Metal"),
        (Regex::new(r"(?i)\brock\b|punk|grunge|beatlesque|emo\b|shoegaze|darkwave").unwrap(), "Rock"),
        (Regex::new(r"(?i)\bhouse\b|\btechno\b|\btrance\b|\bedm\b|eurodance|hardstyle|dubstep|\bdnb\b|drum and bass|drum & bass|amapiano").unwrap(), "EDM"),
        (Regex::new(r"(?i)\bhip[\s\-]hop\b|\brap\b|\btrap\b|\bdrill\b|boom bap|crunk|grime|phonk").unwrap(), "Hip Hop"),
        (Regex::new(r"(?i)\br&b\b|\brnb\b|\bsoul\b|\bfunk\b|afrobeats|motown").unwrap(), "R&B"),
        (Regex::new(r"(?i)\bpop\b|boy band|k-pop|j-pop").unwrap(), "Pop"),
        (Regex::new(r"(?i)\bjazz\b|bebop|swing\b").unwrap(), "Jazz"),
        (Regex::new(r"(?i)\bcountry\b|bluegrass|honky tonk|americana").unwrap(), "Country"),
        (Regex::new(r"(?i)\bblues\b").unwrap(), "Blues"),
        (Regex::new(r"(?i)\bclassical\b|orchestral|symphon|baroque|opera").unwrap(), "Classical"),
        (Regex::new(r"(?i)\breggae\b|dancehall|\bdub\b|\bska\b").unwrap(), "Reggae"),
        (Regex::new(r"(?i)\bfolk\b|acoustic|singer[\-\s]songwriter|celtic").unwrap(), "Folk"),
        (Regex::new(r"(?i)\blatin\b|reggaeton|salsa|bachata|merengue|cumbia|bossa nova|urbano").unwrap(), "Latin"),
        (Regex::new(r"(?i)\belectronic\b|ambient|synthwave|downtempo|vaporwave|industrial|lo-fi").unwrap(), "Electronic"),
    ]
});

static MOOD_SYNONYMS: LazyLock<HashMap<&'static str, &'static str>> = LazyLock::new(|| {
    let mut m = HashMap::new();
    m.insert("chill", "Chill");
    m.insert("relaxed", "Chill");
    m.insert("calm", "Chill");
    m.insert("laid-back", "Chill");
    m.insert("lo-fi", "Chill");
    m.insert("energetic", "Energetic");
    m.insert("upbeat", "Energetic");
    m.insert("hype", "Energetic");
    m.insert("high energy", "Energetic");
    m.insert("driving", "Energetic");
    m.insert("melancholic", "Melancholic");
    m.insert("sad", "Melancholic");
    m.insert("emotional", "Melancholic");
    m.insert("nostalgic", "Melancholic");
    m.insert("bittersweet", "Melancholic");
    m.insert("dark", "Dark");
    m.insert("moody", "Dark");
    m.insert("brooding", "Dark");
    m.insert("intense", "Dark");
    m.insert("dreamy", "Dreamy");
    m.insert("ethereal", "Dreamy");
    m.insert("hypnotic", "Dreamy");
    m.insert("floating", "Dreamy");
    m.insert("uplifting", "Uplifting");
    m.insert("happy", "Uplifting");
    m.insert("euphoric", "Uplifting");
    m.insert("feel-good", "Uplifting");
    m.insert("inspiring", "Uplifting");
    m.insert("romantic", "Romantic");
    m.insert("sensual", "Romantic");
    m.insert("intimate", "Romantic");
    m.insert("warm", "Romantic");
    m.insert("focus/atmospheric", "Focus/Atmospheric");
    m.insert("focus", "Focus/Atmospheric");
    m.insert("atmospheric", "Focus/Atmospheric");
    m.insert("ambient", "Focus/Atmospheric");
    m.insert("cinematic", "Focus/Atmospheric");
    m.insert("instrumental", "Focus/Atmospheric");
    m.insert("aggressive", "Aggressive");
    m.insert("heavy", "Aggressive");
    m.insert("angry", "Aggressive");
    m.insert("raw", "Aggressive");
    m.insert("cathartic", "Aggressive");
    m.insert("party/groovy", "Party/Groovy");
    m.insert("party", "Party/Groovy");
    m.insert("groovy", "Party/Groovy");
    m.insert("funky", "Party/Groovy");
    m.insert("danceable", "Party/Groovy");
    m.insert("club", "Party/Groovy");
    m
});

static GENRE_MOOD_MAP: LazyLock<HashMap<&'static str, &'static [&'static str]>> =
    LazyLock::new(|| {
        let mut m: HashMap<&'static str, &'static [&'static str]> = HashMap::new();
        // Metal
        m.insert("groove metal", &["Aggressive", "Energetic"]);
        m.insert("thrash metal", &["Aggressive", "Energetic"]);
        m.insert("death metal", &["Aggressive", "Dark"]);
        m.insert("black metal", &["Dark", "Aggressive"]);
        m.insert("nu metal", &["Aggressive", "Dark"]);
        m.insert("metalcore", &["Aggressive", "Energetic"]);
        m.insert("heavy metal", &["Aggressive", "Energetic"]);
        m.insert("doom metal", &["Dark", "Melancholic"]);
        m.insert("gothic metal", &["Dark", "Melancholic"]);
        m.insert("symphonic metal", &["Focus/Atmospheric", "Energetic"]);
        m.insert("power metal", &["Energetic", "Uplifting"]);
        m.insert("alternative metal", &["Aggressive", "Dark"]);
        m.insert("deathcore", &["Aggressive", "Dark"]);
        m.insert("grindcore", &["Aggressive", "Dark"]);
        m.insert("industrial metal", &["Aggressive", "Dark"]);
        m.insert("speed metal", &["Aggressive", "Energetic"]);

        // Rock
        m.insert("grunge", &["Dark", "Melancholic"]);
        m.insert("post-grunge", &["Energetic", "Melancholic"]);
        m.insert("alternative rock", &["Energetic", "Melancholic"]);
        m.insert("hard rock", &["Energetic", "Aggressive"]);
        m.insert("classic rock", &["Energetic", "Party/Groovy"]);
        m.insert("album rock", &["Energetic", "Focus/Atmospheric"]);
        m.insert("punk rock", &["Aggressive", "Energetic"]);
        m.insert("punk", &["Aggressive", "Energetic"]);
        m.insert("pop punk", &["Energetic", "Uplifting"]);
        m.insert("indie rock", &["Chill", "Melancholic"]);
        m.insert("post-punk", &["Dark", "Focus/Atmospheric"]);
        m.insert("darkwave", &["Dark", "Dreamy"]);
        m.insert("psychedelic rock", &["Dreamy", "Focus/Atmospheric"]);
        m.insert("progressive rock", &["Focus/Atmospheric", "Energetic"]);
        m.insert("shoegaze", &["Dreamy", "Focus/Atmospheric"]);
        m.insert("emo", &["Melancholic", "Aggressive"]);
        m.insert("screamo", &["Aggressive", "Melancholic"]);
        m.insert("soft rock", &["Chill", "Romantic"]);
        m.insert("blues rock", &["Party/Groovy", "Energetic"]);
        m.insert("southern rock", &["Energetic", "Party/Groovy"]);
        m.insert("folk rock", &["Chill", "Melancholic"]);
        m.insert("garage rock", &["Energetic", "Aggressive"]);
        m.insert("glam rock", &["Party/Groovy", "Energetic"]);
        m.insert("new wave", &["Energetic", "Dreamy"]);
        m.insert("surf rock", &["Uplifting", "Party/Groovy"]);
        m.insert("arena rock", &["Energetic", "Uplifting"]);
        m.insert("dance rock", &["Party/Groovy", "Energetic"]);

        // Pop
        m.insert("dance-pop", &["Energetic", "Party/Groovy"]);
        m.insert("dance pop", &["Energetic", "Party/Groovy"]);
        m.insert("synth-pop", &["Energetic", "Uplifting"]);
        m.insert("synthpop", &["Energetic", "Uplifting"]);
        m.insert("electropop", &["Energetic", "Party/Groovy"]);
        m.insert("hyperpop", &["Energetic", "Party/Groovy"]);
        m.insert("teen pop", &["Uplifting", "Energetic"]);
        m.insert("indie pop", &["Dreamy", "Chill"]);
        m.insert("dream pop", &["Dreamy", "Melancholic"]);
        m.insert("bedroom pop", &["Chill", "Dreamy"]);
        m.insert("dark pop", &["Dark", "Melancholic"]);
        m.insert("alt-pop", &["Melancholic", "Dreamy"]);
        m.insert("bubblegum pop", &["Uplifting", "Energetic"]);
        m.insert("art pop", &["Dreamy", "Focus/Atmospheric"]);
        m.insert("k-pop", &["Energetic", "Party/Groovy"]);
        m.insert("j-pop", &["Energetic", "Uplifting"]);
        m.insert("ballad", &["Melancholic", "Romantic"]);
        m.insert("adult contemporary", &["Chill", "Romantic"]);
        m.insert("pop rock", &["Energetic", "Uplifting"]);
        m.insert("baroque pop", &["Dreamy", "Melancholic"]);
        m.insert("europop", &["Party/Groovy", "Energetic"]);

        // Hip Hop
        m.insert("trap", &["Energetic", "Dark"]);
        m.insert("dark trap", &["Dark", "Aggressive"]);
        m.insert("trap metal", &["Aggressive", "Dark"]);
        m.insert("drill", &["Dark", "Aggressive"]);
        m.insert("uk drill", &["Dark", "Aggressive"]);
        m.insert("gangsta rap", &["Aggressive", "Dark"]);
        m.insert("boom bap", &["Chill", "Focus/Atmospheric"]);
        m.insert("conscious hip hop", &["Focus/Atmospheric", "Chill"]);
        m.insert("cloud rap", &["Dreamy", "Chill"]);
        m.insert("ethereal rap", &["Dreamy", "Chill"]);
        m.insert("emo rap", &["Melancholic", "Dark"]);
        m.insert("melodic rap", &["Melancholic", "Chill"]);
        m.insert("horrorcore", &["Dark", "Aggressive"]);
        m.insert("pluggnb", &["Dreamy", "Chill"]);
        m.insert("rage", &["Aggressive", "Energetic"]);
        m.insert("crunk", &["Energetic", "Party/Groovy"]);
        m.insert("hardcore hip hop", &["Aggressive", "Energetic"]);
        m.insert("east coast hip hop", &["Focus/Atmospheric", "Energetic"]);
        m.insert("west coast hip hop", &["Chill", "Party/Groovy"]);
        m.insert("southern hip hop", &["Energetic", "Party/Groovy"]);
        m.insert("hip hop", &["Energetic", "Party/Groovy"]);
        m.insert("rap", &["Energetic", "Dark"]);
        m.insert("phonk", &["Dark", "Energetic"]);

        // R&B
        m.insert("contemporary r&b", &["Romantic", "Chill"]);
        m.insert("alternative r&b", &["Dreamy", "Romantic"]);
        m.insert("r&b", &["Romantic", "Chill"]);
        m.insert("neo-soul", &["Chill", "Romantic"]);
        m.insert("soul", &["Romantic", "Uplifting"]);
        m.insert("funk", &["Party/Groovy", "Energetic"]);
        m.insert("disco", &["Party/Groovy", "Energetic"]);
        m.insert("nu-disco", &["Party/Groovy", "Energetic"]);
        m.insert("afrobeats", &["Party/Groovy", "Uplifting"]);
        m.insert("afropop", &["Party/Groovy", "Uplifting"]);
        m.insert("motown", &["Party/Groovy", "Uplifting"]);
        m.insert("quiet storm", &["Romantic", "Chill"]);
        m.insert("doo-wop", &["Romantic", "Uplifting"]);

        // EDM
        m.insert("house", &["Party/Groovy", "Energetic"]);
        m.insert("afro house", &["Party/Groovy", "Chill"]);
        m.insert("electro house", &["Energetic", "Party/Groovy"]);
        m.insert("deep house", &["Chill", "Focus/Atmospheric"]);
        m.insert("tech house", &["Party/Groovy", "Focus/Atmospheric"]);
        m.insert("slap house", &["Energetic", "Party/Groovy"]);
        m.insert("progressive house", &["Uplifting", "Energetic"]);
        m.insert("techno", &["Dark", "Energetic"]);
        m.insert("trance", &["Uplifting", "Energetic"]);
        m.insert("psytrance", &["Energetic", "Focus/Atmospheric"]);
        m.insert("eurodance", &["Energetic", "Party/Groovy"]);
        m.insert("dubstep", &["Aggressive", "Energetic"]);
        m.insert("drum and bass", &["Energetic", "Focus/Atmospheric"]);
        m.insert("drum & bass", &["Energetic", "Focus/Atmospheric"]);
        m.insert("dnb", &["Energetic", "Focus/Atmospheric"]);
        m.insert("future bass", &["Uplifting", "Energetic"]);
        m.insert("hardstyle", &["Aggressive", "Energetic"]);
        m.insert("big room", &["Energetic", "Party/Groovy"]);
        m.insert("tropical house", &["Chill", "Uplifting"]);
        m.insert("amapiano", &["Party/Groovy", "Chill"]);

        // Electronic
        m.insert("ambient", &["Focus/Atmospheric", "Chill"]);
        m.insert("downtempo", &["Chill", "Focus/Atmospheric"]);
        m.insert("trip hop", &["Dark", "Chill"]);
        m.insert("synthwave", &["Dreamy", "Focus/Atmospheric"]);
        m.insert("chillwave", &["Chill", "Dreamy"]);
        m.insert("vaporwave", &["Dreamy", "Chill"]);
        m.insert("industrial", &["Dark", "Aggressive"]);
        m.insert("idm", &["Focus/Atmospheric", "Chill"]);

        // Latin
        m.insert("reggaeton", &["Party/Groovy", "Energetic"]);
        m.insert("salsa", &["Party/Groovy", "Energetic"]);
        m.insert("bachata", &["Romantic", "Party/Groovy"]);
        m.insert("cumbia", &["Party/Groovy", "Energetic"]);
        m.insert("bossa nova", &["Chill", "Romantic"]);
        m.insert("latin pop", &["Party/Groovy", "Uplifting"]);
        m.insert("latin rock", &["Energetic", "Party/Groovy"]);

        // Country
        m.insert("country", &["Chill", "Uplifting"]);
        m.insert("country pop", &["Uplifting", "Romantic"]);
        m.insert("country rock", &["Energetic", "Party/Groovy"]);
        m.insert("bluegrass", &["Energetic", "Uplifting"]);
        m.insert("americana", &["Chill", "Melancholic"]);

        // Jazz
        m.insert("jazz", &["Chill", "Focus/Atmospheric"]);
        m.insert("smooth jazz", &["Chill", "Romantic"]);
        m.insert("vocal jazz", &["Romantic", "Chill"]);
        m.insert("bebop", &["Focus/Atmospheric", "Energetic"]);
        m.insert("swing", &["Party/Groovy", "Energetic"]);
        m.insert("jazz fusion", &["Focus/Atmospheric", "Energetic"]);

        // Classical
        m.insert("classical", &["Focus/Atmospheric", "Dreamy"]);
        m.insert("baroque", &["Focus/Atmospheric", "Uplifting"]);
        m.insert("romantic classical", &["Melancholic", "Romantic"]);
        m.insert("film score", &["Focus/Atmospheric", "Dreamy"]);
        m.insert("soundtrack", &["Focus/Atmospheric", "Dreamy"]);
        m.insert("orchestral", &["Focus/Atmospheric", "Dreamy"]);

        // Folk
        m.insert("folk", &["Chill", "Melancholic"]);
        m.insert("indie folk", &["Melancholic", "Chill"]);
        m.insert("singer-songwriter", &["Melancholic", "Romantic"]);
        m.insert("acoustic", &["Chill", "Romantic"]);
        m.insert("celtic", &["Chill", "Dreamy"]);

        // Reggae
        m.insert("reggae", &["Chill", "Uplifting"]);
        m.insert("roots reggae", &["Chill", "Uplifting"]);
        m.insert("dancehall", &["Party/Groovy", "Energetic"]);
        m.insert("dub", &["Chill", "Focus/Atmospheric"]);
        m.insert("ska", &["Energetic", "Party/Groovy"]);

        // Blues
        m.insert("blues", &["Melancholic", "Chill"]);
        m.insert("delta blues", &["Melancholic", "Dark"]);
        m.insert("chicago blues", &["Party/Groovy", "Melancholic"]);
        m.insert("electric blues", &["Party/Groovy", "Energetic"]);

        // Plain parent fallbacks (prevent reversed substring collisions like "pop" -> "bedroom pop")
        m.insert("pop", &["Uplifting", "Energetic"]);
        m.insert("rock", &["Energetic", "Melancholic"]);
        m.insert("metal", &["Aggressive", "Energetic"]);
        m.insert("edm", &["Energetic", "Party/Groovy"]);
        m.insert("electronic", &["Chill", "Focus/Atmospheric"]);
        m.insert("latin", &["Party/Groovy", "Energetic"]);
        m.insert("psychedelic doom", &["Dark", "Melancholic"]);
        m.insert("proto-doom metal", &["Dark", "Aggressive"]);
        m.insert("funk-pop", &["Party/Groovy", "Uplifting"]);
        m.insert("soul-pop", &["Romantic", "Uplifting"]);
        m.insert("piano pop", &["Melancholic", "Romantic"]);

        // Compound / sub-genre entries preventing substring or generic-parent collisions
        m.insert("uk garage", &["Party/Groovy", "Energetic"]);
        m.insert("uk garage-pop", &["Party/Groovy", "Energetic"]);
        m.insert("merengue", &["Party/Groovy", "Energetic"]);
        m.insert("merengue electronico", &["Party/Groovy", "Energetic"]);
        m.insert("soundcloud rap", &["Dark", "Energetic"]);
        m.insert("folk-pop", &["Chill", "Uplifting"]);
        m.insert("liquid funk", &["Focus/Atmospheric", "Energetic"]);
        m.insert("trap-soul", &["Dark", "Romantic"]);
        m.insert("trap soul", &["Dark", "Romantic"]);
        m.insert("pop rap", &["Energetic", "Party/Groovy"]);
        m.insert("pop r&b", &["Romantic", "Uplifting"]);
        m.insert("r&b pop", &["Romantic", "Uplifting"]);
        m.insert("ukulele pop", &["Chill", "Uplifting"]);
        m.insert("rocksteady", &["Chill", "Party/Groovy"]);
        m.insert("alternative pop", &["Melancholic", "Dreamy"]);
        m.insert("chamber pop", &["Dreamy", "Melancholic"]);
        m.insert("experimental pop", &["Focus/Atmospheric", "Dreamy"]);
        m.insert("psychedelic pop", &["Dreamy", "Uplifting"]);
        m.insert("jangle pop", &["Uplifting", "Chill"]);
        m.insert("noise pop", &["Energetic", "Dreamy"]);
        m.insert("hip-pop", &["Party/Groovy", "Energetic"]);
        m.insert("pop-edm", &["Energetic", "Party/Groovy"]);
        m.insert("pop-house", &["Party/Groovy", "Uplifting"]);
        m.insert("pbr&b", &["Dreamy", "Dark"]);
        m.insert("scandipop", &["Energetic", "Uplifting"]);
        m.insert("britpop", &["Energetic", "Melancholic"]);
        m.insert("rockabilly", &["Energetic", "Party/Groovy"]);
        m.insert("g-funk", &["Chill", "Party/Groovy"]);
        m.insert("power ballad", &["Melancholic", "Romantic"]);
        m.insert("piano rock", &["Energetic", "Melancholic"]);
        m.insert("garage rock revival", &["Energetic", "Aggressive"]);
        m.insert("indie electronic", &["Chill", "Focus/Atmospheric"]);
        m.insert("melodic house", &["Uplifting", "Focus/Atmospheric"]);
        m.insert("ambient hip hop", &["Focus/Atmospheric", "Chill"]);
        m.insert("experimental hip hop", &["Focus/Atmospheric", "Dark"]);
        m.insert("soulful hip hop", &["Chill", "Focus/Atmospheric"]);
        m.insert("rage rap", &["Aggressive", "Energetic"]);
        m.insert("chicago rap", &["Dark", "Energetic"]);
        m.insert("trap rap", &["Dark", "Energetic"]);
        m.insert("dance-rap", &["Party/Groovy", "Energetic"]);
        m.insert("bubblegum rap", &["Party/Groovy", "Uplifting"]);
        m.insert("industrial pop", &["Dark", "Energetic"]);
        m.insert("emo pop", &["Melancholic", "Energetic"]);
        m.insert("afrobeats fusion", &["Party/Groovy", "Uplifting"]);
        m.insert("island pop", &["Chill", "Uplifting"]);
        m.insert("bossa nova pop", &["Chill", "Romantic"]);
        m.insert("acoustic pop", &["Chill", "Romantic"]);
        m.insert("new wave revival", &["Energetic", "Dreamy"]);
        m.insert("trap-pop", &["Dark", "Energetic"]);
        m.insert("disco-pop", &["Party/Groovy", "Uplifting"]);
        m.insert("soulful r&b", &["Romantic", "Chill"]);
        m.insert("retropop", &["Uplifting", "Party/Groovy"]);
        m.insert("nederpop", &["Uplifting", "Energetic"]);
        m.insert("countrypolitan", &["Chill", "Romantic"]);
        m.insert("ectofolk", &["Melancholic", "Chill"]);
        m.insert("hypertechno", &["Energetic", "Dark"]);
        m.insert("reggaefied rock", &["Party/Groovy", "Chill"]);

        m
    });

static GENRE_MOOD_SORTED_KEYS: LazyLock<Vec<(&'static str, &'static [&'static str])>> =
    LazyLock::new(|| {
        let mut entries: Vec<(&'static str, &'static [&'static str])> =
            GENRE_MOOD_MAP.iter().map(|(&k, &v)| (k, v)).collect();
        entries.sort_by(|a, b| b.0.len().cmp(&a.0.len()).then_with(|| a.0.cmp(b.0)));
        entries
    });

static PARENT_DEFAULT_MOODS: LazyLock<HashMap<&'static str, &'static [&'static str]>> =
    LazyLock::new(|| {
        [
            ("EDM", &["Energetic", "Party/Groovy"][..]),
            ("Pop", &["Uplifting", "Energetic"]),
            ("Rock", &["Energetic", "Melancholic"]),
            ("Metal", &["Aggressive", "Energetic"]),
            ("Hip Hop", &["Energetic", "Dark"]),
            ("R&B", &["Romantic", "Chill"]),
            ("Electronic", &["Chill", "Focus/Atmospheric"]),
            ("Latin", &["Party/Groovy", "Energetic"]),
            ("Country", &["Chill", "Uplifting"]),
            ("Jazz", &["Chill", "Focus/Atmospheric"]),
            ("Classical", &["Focus/Atmospheric", "Dreamy"]),
            ("Folk", &["Chill", "Melancholic"]),
            ("Reggae", &["Chill", "Uplifting"]),
            ("Blues", &["Melancholic", "Chill"]),
        ]
        .into_iter()
        .collect()
    });

static RE_BPM_EXTRACT: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?i)(\d+(?:\.\d+)?)(\+?)\s*bpm").unwrap());
static RE_BPM_PAREN_TILDE: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?:~\s*|\(\s*~?\s*)(\d+(?:\.\d+)?)(\+?)(?:\s*\)|\s*$)").unwrap());
static RE_BPM_RANGE: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?i)\d+(?:\.\d+)?\s*[-–]\s*\d+(?:\.\d+)?\s*bpm").unwrap());
static RE_TEMPO_VERY_FAST: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)\b(thrash|deathcore|grindcore|breakcore|speed metal|hardstyle|drum and bass|dnb|fast punk|hyperpop|jungle)\b")
        .unwrap()
});
static RE_TEMPO_FAST: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)\b(house|techno|trance|eurodance|punk|hard rock|dance-pop|dance pop|synth-pop|synthpop|electropop|power metal|dubstep|club|drill|rage|phonk|trap metal)\b")
        .unwrap()
});
static RE_TEMPO_SLOW: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)\b(ballad|ambient|downtempo|lo-fi|chillout|neo-soul|doom metal|proto-doom|psychedelic doom|doom|slow blues|acoustic|adagio|lullaby|bedroom pop|dream pop|bossa nova|vocal jazz|slowed|cloud rap|shoegaze)\b")
        .unwrap()
});

pub fn canonicalize_parent_genre(val: Option<&str>) -> Option<String> {
    let v = val?.trim();
    if v.is_empty() {
        return None;
    }
    PARENT_GENRES_LOOKUP.get(&v.to_lowercase()).map(|&s| s.to_string())
}

pub fn infer_parent_from_genre(genre_str: Option<&str>) -> Option<String> {
    let g = genre_str?.trim().to_lowercase();
    if g.is_empty() {
        return None;
    }

    if let Some(&p) = PARENT_GENRES_LOOKUP.get(&g) {
        return Some(p.to_string());
    }

    if let Some(&p) = GENRE_TO_PARENT.get(g.as_str()) {
        return Some(p.to_string());
    }

    for (re, parent) in KEYWORD_PATTERNS.iter() {
        if re.is_match(&g) {
            return Some((*parent).to_string());
        }
    }

    None
}

pub fn canonicalize_style_casing(val: &str) -> String {
    let trimmed = val.trim();
    if trimmed.eq_ignore_ascii_case("edm") {
        "EDM".to_string()
    } else if trimmed.eq_ignore_ascii_case("r&b") || trimmed.eq_ignore_ascii_case("rnb") {
        "R&B".to_string()
    } else {
        trimmed.to_string()
    }
}

fn contains_word_boundary(haystack: &str, needle: &str) -> bool {
    if needle.is_empty() || haystack.len() < needle.len() {
        return false;
    }
    let is_word_byte = |b: u8| b.is_ascii_alphanumeric() || b == b'&';
    let hb = haystack.as_bytes();
    let mut start = 0;
    while let Some(rel) = haystack[start..].find(needle) {
        let idx = start + rel;
        let end = idx + needle.len();
        let left_ok = idx == 0 || !is_word_byte(hb[idx - 1]);
        let right_ok = end == hb.len() || !is_word_byte(hb[end]);
        if left_ok && right_ok {
            return true;
        }
        // Advance safely by one UTF-8 char
        let step = haystack[idx..].chars().next().map(|c| c.len_utf8()).unwrap_or(1);
        start = idx + step;
    }
    false
}

fn lookup_genre_moods(raw: &str) -> Option<&'static [&'static str]> {
    let g = raw.trim().to_lowercase();
    if g.is_empty() {
        return None;
    }
    if let Some(&moods) = GENRE_MOOD_MAP.get(g.as_str()) {
        return Some(moods);
    }
    let g_norm = g.replace('-', " ");
    if g_norm != g {
        if let Some(&moods) = GENRE_MOOD_MAP.get(g_norm.as_str()) {
            return Some(moods);
        }
    }
    // Deterministic longest-first WORD-BOUNDARY match (NO reversed key.contains(g),
    // and NO mid-word collisions like "rage" inside "garage" or "k-pop" inside "folk-pop"!).
    // Pass 1: specific sub-genre keys (exclude plain parent tokens so e.g. "pop" doesn't override "rap").
    for &(key, moods) in GENRE_MOOD_SORTED_KEYS.iter() {
        if is_plain_parent_token(key) {
            continue;
        }
        let key_norm = key.replace('-', " ");
        if contains_word_boundary(&g, key) || contains_word_boundary(&g_norm, &key_norm) {
            return Some(moods);
        }
    }
    // Pass 2: plain parent tokens with word boundary (e.g. "90s R&B", "Acid Rock").
    for &(key, moods) in GENRE_MOOD_SORTED_KEYS.iter() {
        if !is_plain_parent_token(key) {
            continue;
        }
        if contains_word_boundary(&g, key) || contains_word_boundary(&g_norm, key) {
            return Some(moods);
        }
    }
    None
}

fn is_plain_parent_token(raw: &str) -> bool {
    let low = raw.trim().to_lowercase();
    PARENT_GENRES.iter().any(|p| p.to_lowercase() == low)
}

pub fn infer_mood_from_genre(
    genre_str: Option<&str>,
    parent_genre_str: Option<&str>,
) -> Vec<String> {
    if let Some(gs) = genre_str {
        if let Some(moods) = lookup_genre_moods(gs) {
            return moods.iter().map(|s| s.to_string()).collect();
        }
    }

    let parent_canon = canonicalize_parent_genre(parent_genre_str)
        .or_else(|| infer_parent_from_genre(genre_str))
        .unwrap_or_else(|| "Pop".to_string());

    if let Some(&moods) = PARENT_DEFAULT_MOODS.get(parent_canon.as_str()) {
        moods.iter().map(|s| s.to_string()).collect()
    } else {
        vec!["Chill".to_string()]
    }
}

/// Combines and ranks mood signals across ALL styles/sub-genres of a track.
/// Generic plain parent tokens (e.g. "Pop") are ignored whenever a more specific style matches.
pub fn infer_mood_from_styles(
    styles: &[String],
    parent_genre_str: Option<&str>,
) -> Vec<String> {
    let mut seen_styles = HashSet::new();
    let mut specific_matches: Vec<&'static [&'static str]> = Vec::new();
    let mut generic_matches: Vec<&'static [&'static str]> = Vec::new();

    for raw in styles {
        let trimmed = raw.trim();
        if trimmed.is_empty() {
            continue;
        }
        let low = trimmed.to_lowercase();
        if !seen_styles.insert(low) {
            continue;
        }
        if let Some(moods) = lookup_genre_moods(trimmed) {
            if is_plain_parent_token(trimmed) {
                generic_matches.push(moods);
            } else {
                specific_matches.push(moods);
            }
        }
    }

    let chosen_matches = if !specific_matches.is_empty() {
        specific_matches
    } else {
        generic_matches
    };

    if chosen_matches.is_empty() {
        let inferred_parent = canonicalize_parent_genre(parent_genre_str).or_else(|| {
            styles
                .iter()
                .find_map(|s| infer_parent_from_genre(Some(s.as_str())))
        });
        let parent_canon = inferred_parent.unwrap_or_else(|| "Pop".to_string());
        return PARENT_DEFAULT_MOODS
            .get(parent_canon.as_str())
            .map(|ms| ms.iter().map(|s| s.to_string()).collect())
            .unwrap_or_else(|| vec!["Chill".to_string()]);
    }

    if chosen_matches.len() == 1 {
        return chosen_matches[0].iter().map(|s| s.to_string()).collect();
    }

    // Score moods across all matched styles: primary mood = +2, secondary mood = +1.
    // Tie-break deterministically by mood name (keeps ["Cloud Rap", "Horrorcore"] -> ["Dark", "Dreamy"]).
    let mut scores: HashMap<&'static str, i32> = HashMap::new();
    for moods in chosen_matches {
        for (idx, &m) in moods.iter().enumerate() {
            let w = if idx == 0 { 2 } else { 1 };
            *scores.entry(m).or_insert(0) += w;
        }
    }

    let mut ranked: Vec<(&'static str, i32)> = scores.into_iter().collect();
    ranked.sort_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(b.0)));
    ranked
        .into_iter()
        .take(2)
        .map(|(m, _)| m.to_string())
        .collect()
}

fn bpm_to_tempo_label(bpm: f64, has_plus: bool) -> String {
    let round_bpm = bpm.round() as i64;
    let bucket = if round_bpm < 85 {
        "Slow"
    } else if round_bpm <= 118 {
        "Mid-tempo"
    } else if round_bpm <= 145 {
        "Fast"
    } else {
        "Very Fast"
    };
    let plus = if has_plus { "+" } else { "" };
    format!("{} (~{}{} BPM)", bucket, round_bpm, plus)
}

fn extract_bpm_and_plus(raw: &str) -> Option<(f64, bool)> {
    // Preserve range strings like "Fast (~150-160 BPM)" rather than collapsing to the low end.
    if RE_BPM_RANGE.is_match(raw) {
        return None;
    }
    let caps = RE_BPM_EXTRACT
        .captures(raw)
        .or_else(|| RE_BPM_PAREN_TILDE.captures(raw))?;
    let val = caps.get(1)?.as_str().parse::<f64>().ok()?;
    if val.is_finite() && val > 0.0 && val < 300.0 {
        let has_plus = caps.get(2).map(|m| m.as_str() == "+").unwrap_or(false);
        Some((val, has_plus))
    } else {
        None
    }
}

pub fn infer_tempo(
    genre_str: Option<&str>,
    parent_genre_str: Option<&str>,
    bpm: Option<f64>,
    existing_tempo: Option<&str>,
) -> String {
    let valid_prefixes = ["Slow", "Mid-tempo", "Fast", "Very Fast"];

    if let Some(ex) = existing_tempo {
        let trimmed = ex.trim();
        if !trimmed.is_empty() {
            // Always re-derive tempo label whenever a BPM number is present
            if let Some((parsed_bpm, has_plus)) = extract_bpm_and_plus(trimmed) {
                return bpm_to_tempo_label(parsed_bpm, has_plus);
            }
            if valid_prefixes.iter().any(|p| trimmed.starts_with(p)) {
                return trimmed.to_string();
            }
        }
    }

    if let Some(b) = bpm {
        if b.is_finite() && b > 0.0 && b < 300.0 {
            return bpm_to_tempo_label(b, false);
        }
    }

    let g = genre_str.unwrap_or("").to_lowercase();
    let p = parent_genre_str.unwrap_or("").to_lowercase();

    if RE_TEMPO_VERY_FAST.is_match(&g) {
        return "Very Fast".to_string();
    }

    // Check slow sub-genres (e.g. Doom Metal, Cloud Rap, Ambient, Ballad) BEFORE broad metal/edm rule!
    if RE_TEMPO_SLOW.is_match(&g) {
        return "Slow".to_string();
    }

    if p == "metal" || p == "edm" || RE_TEMPO_FAST.is_match(&g) {
        return "Fast".to_string();
    }

    "Mid-tempo".to_string()
}

pub fn infer_tempo_from_styles(
    styles: &[String],
    genre_str: Option<&str>,
    sub_genre_str: Option<&str>,
    parent_genre_str: Option<&str>,
    bpm: Option<f64>,
    existing_tempo: Option<&str>,
) -> String {
    let mut parts: Vec<&str> = Vec::new();
    for s in styles {
        let t = s.trim();
        if !t.is_empty() {
            parts.push(t);
        }
    }
    if let Some(g) = genre_str.map(str::trim).filter(|s| !s.is_empty()) {
        parts.push(g);
    }
    if let Some(sg) = sub_genre_str.map(str::trim).filter(|s| !s.is_empty()) {
        parts.push(sg);
    }
    let combined = parts.join(" ");
    infer_tempo(
        if combined.is_empty() {
            None
        } else {
            Some(combined.as_str())
        },
        parent_genre_str,
        bpm,
        existing_tempo,
    )
}

// --- Phase 3: Genre Affinity Matrix & Continuous Era Decay ---

pub fn normalize_radio_mode(mode: Option<&str>) -> &'static str {
    match mode
        .map(|s| s.trim().to_lowercase().replace('_', "-"))
        .as_deref()
    {
        Some("balanced") => "balanced",
        Some("cross-genre") | Some("crossgenre") => "cross-genre",
        _ => "cohesive",
    }
}

pub fn normalize_era_mode(era: Option<&str>) -> &'static str {
    match era.map(|s| s.trim().to_lowercase()).as_deref() {
        Some("strict") => "strict",
        Some("all") | Some("all-eras") | Some("all_eras") => "all",
        _ => "auto",
    }
}

/// Symmetric parent-genre affinity in [0.0, 1.0]. Same family = 1.0.
pub fn genre_family_affinity(a: Option<&str>, b: Option<&str>) -> f64 {
    let norm = |s: Option<&str>| -> String {
        let raw = s.unwrap_or("").trim();
        if raw.is_empty() {
            return String::new();
        }
        canonicalize_parent_genre(Some(raw)).unwrap_or_else(|| raw.to_string())
    };
    let fa = norm(a);
    let fb = norm(b);
    if fa.is_empty() || fb.is_empty() {
        return 0.0;
    }
    if fa.eq_ignore_ascii_case(&fb) {
        return 1.0;
    }

    let (x, y) = if fa.to_lowercase() <= fb.to_lowercase() {
        (fa.to_lowercase(), fb.to_lowercase())
    } else {
        (fb.to_lowercase(), fa.to_lowercase())
    };

    match (x.as_str(), y.as_str()) {
        ("edm", "electronic") => 0.85,
        ("country", "folk") => 0.70,
        ("metal", "rock") => 0.70,
        ("hip hop", "r&b") => 0.65,
        ("pop", "r&b") => 0.65,
        ("blues", "rock") => 0.65,
        ("blues", "jazz") => 0.65,
        ("edm", "pop") => 0.60,
        ("electronic", "pop") => 0.55,
        ("pop", "rock") => 0.55,
        ("latin", "pop") => 0.55,
        ("latin", "reggae") => 0.55,
        ("jazz", "r&b") => 0.55,
        ("blues", "r&b") => 0.55,
        ("blues", "country") => 0.50,
        ("blues", "folk") => 0.50,
        ("country", "rock") => 0.50,
        ("folk", "rock") => 0.50,
        ("country", "pop") => 0.45,
        ("folk", "pop") => 0.45,
        ("electronic", "hip hop") => 0.45,
        ("edm", "hip hop") => 0.45,
        ("hip hop", "latin") => 0.45,
        ("hip hop", "reggae") => 0.45,
        ("r&b", "reggae") => 0.45,
        ("latin", "r&b") => 0.45,
        ("edm", "latin") => 0.40,
        ("pop", "reggae") => 0.40,
        ("classical", "jazz") => 0.40,
        ("classical", "electronic") => 0.35,
        ("classical", "folk") => 0.35,
        ("jazz", "pop") => 0.35,
        ("hip hop", "rock") => 0.35,
        ("electronic", "rock") => 0.35,
        ("latin", "rock") => 0.35,
        ("reggae", "rock") => 0.35,
        ("hip hop", "pop") => 0.30,
        ("electronic", "metal") => 0.25,
        ("hip hop", "metal") => 0.25,
        ("country", "hip hop") => 0.20,
        ("country", "edm") => 0.15,
        ("country", "metal") => 0.15,
        ("classical", "edm") => 0.15,
        ("classical", "metal") => 0.15,
        ("metal", "pop") => 0.15,
        ("classical", "hip hop") => 0.10,
        ("jazz", "metal") => 0.10,
        _ => 0.20,
    }
}

/// Era decay constant τ (in years) per genre family.
/// Lower τ = era-sensitive (e.g., Rock, Country, R&B).
/// Higher τ = era-tolerant (e.g., Electronic, EDM, Classical, Jazz).
pub fn era_half_life(parent_genre: Option<&str>) -> f64 {
    let canon = canonicalize_parent_genre(parent_genre).unwrap_or_default();
    match canon.as_str() {
        "Rock" | "Country" | "R&B" | "Blues" | "Folk" => 11.0,
        "Hip Hop" | "Pop" | "Metal" | "Latin" | "Reggae" => 14.0,
        "Electronic" | "EDM" | "Classical" | "Jazz" => 28.0,
        _ => 14.0,
    }
}

pub fn decade_midpoint(decade: Option<&str>) -> Option<f64> {
    let s = decade?.trim().to_lowercase();
    let trimmed = s.strip_suffix('s').unwrap_or(s.as_str());
    let year: i32 = trimmed.parse().ok()?;
    if (1900..=2090).contains(&year) {
        Some(year as f64 + 5.0)
    } else {
        None
    }
}

/// Continuous era similarity score in (0.0, 1.0].
pub fn compute_era_score(
    year_a: Option<i32>,
    decade_a: Option<&str>,
    year_b: Option<i32>,
    decade_b: Option<&str>,
    family: Option<&str>,
    era_mode: &str,
) -> f64 {
    let mode = normalize_era_mode(Some(era_mode));
    if mode == "all" {
        return 1.0;
    }
    let tau = if mode == "strict" {
        7.0
    } else {
        era_half_life(family)
    };

    let ya = year_a
        .filter(|&y| (1900..=2100).contains(&y))
        .map(|y| y as f64)
        .or_else(|| decade_midpoint(decade_a));
    let yb = year_b
        .filter(|&y| (1900..=2100).contains(&y))
        .map(|y| y as f64)
        .or_else(|| decade_midpoint(decade_b));

    match (ya, yb) {
        (Some(a), Some(b)) => (-((a - b).abs()) / tau).exp(),
        _ => 0.5,
    }
}

pub fn normalize_styles(
    styles_input: Option<&[String]>,
    fallback_genre: Option<&str>,
    fallback_sub_genre: Option<&str>,
    parent_genre: Option<&str>,
) -> Vec<String> {
    let mut raw_list = Vec::new();
    if let Some(list) = styles_input {
        for s in list {
            if !s.trim().is_empty() {
                raw_list.push(s.trim().to_string());
            }
        }
    }

    if let Some(g) = fallback_genre {
        for part in g.split(&[',', ';', '/'][..]) {
            let clean = part.trim();
            if !clean.is_empty() {
                raw_list.push(clean.to_string());
            }
        }
    }

    if let Some(sg) = fallback_sub_genre {
        for part in sg.split(&[',', ';', '/'][..]) {
            let clean = part.trim();
            if !clean.is_empty() {
                raw_list.push(clean.to_string());
            }
        }
    }

    let parent_lower = parent_genre.map(|p| p.trim().to_lowercase()).unwrap_or_default();
    let mut seen = HashSet::new();
    let mut cleaned = Vec::new();

    for item in raw_list {
        let canon = canonicalize_style_casing(&item);
        let low = canon.to_lowercase();
        if !low.is_empty() && !seen.contains(&low) {
            seen.insert(low);
            cleaned.push(canon);
        }
    }

    let filtered: Vec<String> = if cleaned.len() > 1 && !parent_lower.is_empty() {
        cleaned.into_iter().filter(|s| s.to_lowercase() != parent_lower).collect()
    } else {
        cleaned
    };

    filtered.into_iter().take(4).collect()
}

pub fn normalize_moods(mood_input: Option<&[String]>) -> Vec<String> {
    let mut result = Vec::new();
    let mut seen = HashSet::new();

    if let Some(list) = mood_input {
        for item in list {
            for part in item.split(&[',', ';'][..]) {
                let clean = part.trim();
                if clean.is_empty() {
                    continue;
                }
                let low = clean.to_lowercase();
                let mapped = if let Some(&m) = MOOD_SYNONYMS.get(low.as_str()) {
                    m.to_string()
                } else if let Some(&std) = STANDARD_MOODS.iter().find(|s| s.to_lowercase() == low) {
                    std.to_string()
                } else {
                    clean.to_string()
                };

                let mapped_low = mapped.to_lowercase();
                if !seen.contains(&mapped_low) {
                    seen.insert(mapped_low);
                    result.push(mapped);
                }
                if result.len() >= 2 {
                    break;
                }
            }
            if result.len() >= 2 {
                break;
            }
        }
    }

    result
}

pub fn resolve_genre_hierarchy(
    parent_genre: Option<&str>,
    genre: Option<&str>,
    sub_genre: Option<&str>,
    styles_input: Option<&[String]>,
) -> (Option<String>, Option<String>, Option<String>) {
    let clean_parent = parent_genre.and_then(|s| {
        let t = s.trim();
        if t.is_empty() { None } else { Some(t.to_string()) }
    });
    let mut clean_genre = genre.and_then(|s| {
        let t = s.trim();
        if t.is_empty() { None } else { Some(t.to_string()) }
    });
    let mut clean_sub = sub_genre.and_then(|s| {
        let t = s.trim();
        if t.is_empty() { None } else { Some(t.to_string()) }
    });

    let styles = normalize_styles(
        styles_input,
        clean_genre.as_deref(),
        clean_sub.as_deref(),
        clean_parent.as_deref(),
    );

    if clean_genre.is_none() && !styles.is_empty() {
        clean_genre = Some(styles[0].clone());
    }
    if clean_sub.is_none() && styles.len() > 1 {
        clean_sub = Some(styles[1..].join(", "));
    }

    let final_parent = if let Some(cp) = &clean_parent {
        canonicalize_parent_genre(Some(cp)).or(Some(cp.clone()))
    } else {
        let mut candidate_parent = None;
        for c in styles.iter().chain(clean_genre.iter()).chain(clean_sub.iter()) {
            if let Some(p) = infer_parent_from_genre(Some(c.as_str())) {
                candidate_parent = Some(p);
                break;
            }
        }
        candidate_parent
    };

    if clean_genre.is_none() && clean_sub.is_some() {
        let sub = clean_sub.take().unwrap();
        let parts: Vec<&str> = sub.split(',').map(|p| p.trim()).filter(|p| !p.is_empty()).collect();
        if !parts.is_empty() {
            clean_genre = Some(parts[0].to_string());
            if parts.len() > 1 {
                clean_sub = Some(parts[1..].join(", "));
            }
        }
    }

    if let (Some(g), Some(s)) = (&clean_genre, &clean_sub) {
        if g.to_lowercase() == s.to_lowercase() {
            clean_sub = None;
        }
    }

    (final_parent, clean_genre, clean_sub)
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FullTaxonomy {
    pub parent_genre: Option<String>,
    pub genre: Option<String>,
    pub sub_genre: Option<String>,
    pub styles: Vec<String>,
    pub mood: Vec<String>,
}

pub fn resolve_full_taxonomy(
    parent_genre: Option<&str>,
    genre: Option<&str>,
    sub_genre: Option<&str>,
    styles: Option<&[String]>,
    mood: Option<&[String]>,
) -> FullTaxonomy {
    let (final_parent, clean_genre, clean_sub) =
        resolve_genre_hierarchy(parent_genre, genre, sub_genre, styles);
    let final_styles = normalize_styles(
        styles,
        clean_genre.as_deref(),
        clean_sub.as_deref(),
        final_parent.as_deref(),
    );
    let final_mood = normalize_moods(mood);

    let derived_genre = if !final_styles.is_empty() {
        Some(final_styles[0].clone())
    } else {
        clean_genre
    };

    let derived_sub = if final_styles.len() > 1 {
        Some(final_styles[1..].join(", "))
    } else if let Some(sub) = clean_sub {
        if derived_genre.as_ref().map(|g| g.to_lowercase()) != Some(sub.to_lowercase()) {
            Some(sub)
        } else {
            None
        }
    } else {
        None
    };

    FullTaxonomy {
        parent_genre: final_parent,
        genre: derived_genre,
        sub_genre: derived_sub,
        styles: final_styles,
        mood: final_mood,
    }
}

pub fn format_track_tags(
    parent_genre: Option<&str>,
    genre: Option<&str>,
    sub_genre: Option<&str>,
    decade: Option<&str>,
    extra_tags: Option<&[String]>,
    styles: Option<&[String]>,
    mood: Option<&[String]>,
) -> Vec<String> {
    let mut tags = Vec::new();
    let mut seen_lower = HashSet::new();

    let mut add_tag = |val: Option<&str>| {
        if let Some(v) = val {
            let cleaned = v.trim();
            if !cleaned.is_empty() {
                let low = cleaned.to_lowercase();
                if !seen_lower.contains(&low) {
                    seen_lower.insert(low);
                    tags.push(cleaned.to_string());
                }
            }
        }
    };

    add_tag(decade);
    add_tag(parent_genre);
    add_tag(genre);

    if let Some(st) = styles {
        for s in st {
            add_tag(Some(s));
        }
    }

    if let Some(sg) = sub_genre {
        for part in sg.split(',') {
            add_tag(Some(part.trim()));
        }
    }

    if let Some(md) = mood {
        for m in md {
            add_tag(Some(m));
        }
    }

    if let Some(extra) = extra_tags {
        for t in extra {
            add_tag(Some(t));
        }
    }

    tags
}
