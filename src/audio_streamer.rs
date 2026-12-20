use axum::body::Body;
use axum::http::header::{
    ACCEPT_RANGES, CACHE_CONTROL, CONTENT_LENGTH, CONTENT_RANGE, CONTENT_TYPE, ETAG, LAST_MODIFIED,
};
use axum::http::{HeaderMap, StatusCode};
use axum::response::{IntoResponse, Response};
use chrono::{DateTime, Utc};
use std::io::SeekFrom;
use std::path::Path;
use std::time::UNIX_EPOCH;
use tokio::fs::File;
use tokio::io::{AsyncReadExt, AsyncSeekExt};
use tokio_util::io::ReaderStream;

pub fn get_content_type(file_path: &str) -> &'static str {
    let ext = Path::new(file_path)
        .extension()
        .and_then(|e| e.to_str())
        .map(|s| s.to_lowercase())
        .unwrap_or_default();

    match ext.as_str() {
        "mp3" => "audio/mpeg",
        "flac" => "audio/flac",
        "m4a" | "mp4" => "audio/mp4",
        "aac" => "audio/aac",
        "ogg" | "opus" => "audio/ogg",
        "wav" => "audio/wav",
        "webm" => "audio/webm",
        _ => "audio/mpeg",
    }
}

#[derive(Debug, PartialEq, Eq)]
pub enum RangeParseResult {
    Valid(u64, u64),
    Unsatisfiable,
    Malformed,
}

/// RFC 9110 §14.1.2 byte-range parser.
/// Supports `bytes=start-end`, `bytes=start-`, suffix `bytes=-N`, and takes the first span for multi-range.
pub fn parse_byte_range(range_header: &str, file_size: u64) -> RangeParseResult {
    let trimmed = range_header.trim();
    let bytes_part = match trimmed
        .strip_prefix("bytes=")
        .or_else(|| trimmed.strip_prefix("BYTES="))
    {
        Some(rest) => rest.trim(),
        None => return RangeParseResult::Malformed,
    };

    if bytes_part.is_empty() {
        return RangeParseResult::Malformed;
    }

    // Take first range spec if multi-range is requested
    let first_spec = bytes_part.split(',').next().unwrap_or("").trim();
    let (start_str, end_str) = match first_spec.split_once('-') {
        Some((a, b)) => (a.trim(), b.trim()),
        None => return RangeParseResult::Malformed,
    };

    if file_size == 0 {
        return RangeParseResult::Unsatisfiable;
    }

    // Suffix range: bytes=-N (last N bytes)
    if start_str.is_empty() {
        if end_str.is_empty() {
            return RangeParseResult::Malformed;
        }
        let suffix_len = match end_str.parse::<u64>() {
            Ok(n) => n,
            Err(_) => return RangeParseResult::Malformed,
        };
        if suffix_len == 0 {
            return RangeParseResult::Unsatisfiable;
        }
        let start = file_size.saturating_sub(suffix_len);
        let end = file_size - 1;
        return RangeParseResult::Valid(start, end);
    }

    let start = match start_str.parse::<u64>() {
        Ok(n) => n,
        Err(_) => return RangeParseResult::Malformed,
    };

    if start >= file_size {
        return RangeParseResult::Unsatisfiable;
    }

    let end = if end_str.is_empty() {
        file_size - 1
    } else {
        match end_str.parse::<u64>() {
            Ok(n) => n.min(file_size - 1),
            Err(_) => return RangeParseResult::Malformed,
        }
    };

    if start > end {
        return RangeParseResult::Unsatisfiable;
    }

    RangeParseResult::Valid(start, end)
}

fn format_http_date(mtime_secs: u64) -> Option<String> {
    let dt = DateTime::<Utc>::from_timestamp(mtime_secs as i64, 0)?;
    Some(dt.format("%a, %d %b %Y %H:%M:%S GMT").to_string())
}

pub async fn stream_audio(
    file_path: &str,
    range_header: Option<&str>,
    if_range_header: Option<&str>,
    is_head: bool,
) -> Response {
    let mut file = match File::open(file_path).await {
        Ok(f) => f,
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => {
            return (StatusCode::NOT_FOUND, "Audio file not found").into_response();
        }
        Err(_) => {
            return (StatusCode::INTERNAL_SERVER_ERROR, "Cannot open audio file").into_response();
        }
    };

    let metadata = match file.metadata().await {
        Ok(m) if m.is_file() => m,
        Ok(_) => return (StatusCode::NOT_FOUND, "Audio file not found").into_response(),
        Err(_) => {
            return (StatusCode::INTERNAL_SERVER_ERROR, "Cannot read metadata").into_response();
        }
    };

    let file_size = metadata.len();
    let mtime_secs = metadata
        .modified()
        .ok()
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map(|d| d.as_secs())
        .unwrap_or(0);

    let etag = format!("\"{:x}-{:x}\"", file_size, mtime_secs);
    let last_modified = format_http_date(mtime_secs);
    let content_type = get_content_type(file_path);

    let insert_common_headers = |headers: &mut HeaderMap| {
        headers.insert(ACCEPT_RANGES, "bytes".parse().unwrap());
        headers.insert(CONTENT_TYPE, content_type.parse().unwrap());
        if let Ok(v) = etag.parse() {
            headers.insert(ETAG, v);
        }
        if let Some(ref lm) = last_modified {
            if let Ok(v) = lm.parse() {
                headers.insert(LAST_MODIFIED, v);
            }
        }
        headers.insert(CACHE_CONTROL, "private, max-age=3600".parse().unwrap());
    };

    // RFC 9110 §13.1.5: Evaluate If-Range before honoring Range
    let allow_range = match if_range_header {
        Some(ir) => {
            let ir_t = ir.trim();
            ir_t == etag || last_modified.as_deref() == Some(ir_t)
        }
        None => true,
    };

    if allow_range {
        if let Some(range_val) = range_header {
            match parse_byte_range(range_val, file_size) {
                RangeParseResult::Valid(start, end) => {
                    let chunk_size = end - start + 1;
                    let mut headers = HeaderMap::new();
                    insert_common_headers(&mut headers);
                    headers.insert(
                        CONTENT_RANGE,
                        format!("bytes {}-{}/{}", start, end, file_size)
                            .parse()
                            .unwrap(),
                    );
                    headers.insert(CONTENT_LENGTH, chunk_size.to_string().parse().unwrap());

                    if is_head {
                        return (StatusCode::PARTIAL_CONTENT, headers, Body::empty())
                            .into_response();
                    }

                    if file.seek(SeekFrom::Start(start)).await.is_ok() {
                        let stream = ReaderStream::with_capacity(file.take(chunk_size), 64 * 1024);
                        let body = Body::from_stream(stream);
                        return (StatusCode::PARTIAL_CONTENT, headers, body).into_response();
                    }
                    return (StatusCode::INTERNAL_SERVER_ERROR, "Seek failed").into_response();
                }
                RangeParseResult::Unsatisfiable => {
                    let mut headers = HeaderMap::new();
                    headers.insert(
                        CONTENT_RANGE,
                        format!("bytes */{}", file_size).parse().unwrap(),
                    );
                    return (StatusCode::RANGE_NOT_SATISFIABLE, headers, Body::empty())
                        .into_response();
                }
                RangeParseResult::Malformed => {
                    // RFC 9110 §14.2: Ignore malformed Range and return 200 full entity
                }
            }
        }
    }

    let mut headers = HeaderMap::new();
    insert_common_headers(&mut headers);
    headers.insert(CONTENT_LENGTH, file_size.to_string().parse().unwrap());

    if is_head {
        return (StatusCode::OK, headers, Body::empty()).into_response();
    }

    let stream = ReaderStream::with_capacity(file, 64 * 1024);
    let body = Body::from_stream(stream);
    (StatusCode::OK, headers, body).into_response()
}
